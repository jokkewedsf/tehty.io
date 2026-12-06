import { jsPDF } from "jspdf";
import { code128Modules } from "./code128";
import { COMPANY } from "./money";
import { DEMO_IBAN, DEMO_IBAN_NOTE, type InvoiceSheet, type QuoteSheet } from "./payments";

function assetPrefix() {
  if (typeof window === "undefined") return "";
  return window.location.pathname.startsWith("/tehty.io") ? "/tehty.io" : "";
}

async function loadFont(file: string): Promise<string> {
  const response = await fetch(`${assetPrefix()}/fonts/${file}`);
  if (!response.ok) throw new Error("Fonttia ei voitu ladata");
  const bytes = new Uint8Array(await response.arrayBuffer());
  let binary = "";
  const size = 0x8000;
  for (let index = 0; index < bytes.length; index += size) {
    binary += String.fromCharCode(...bytes.subarray(index, index + size));
  }
  return binary;
}

async function document() {
  const pdf = new jsPDF({ unit: "mm", format: "a4" });
  pdf.addFileToVFS("LiberationSans-Regular.ttf", await loadFont("LiberationSans-Regular.ttf"));
  pdf.addFileToVFS("LiberationSans-Bold.ttf", await loadFont("LiberationSans-Bold.ttf"));
  pdf.addFont("LiberationSans-Regular.ttf", "Kentta", "normal");
  pdf.addFont("LiberationSans-Bold.ttf", "Kentta", "bold");
  pdf.setFont("Kentta", "normal");
  return pdf;
}

function euro(value: number) {
  return `${value.toLocaleString("fi-FI", { minimumFractionDigits: 2, maximumFractionDigits: 2 })} €`;
}

function header(pdf: jsPDF, kicker: string, title: string) {
  pdf.setFillColor(22, 131, 95);
  pdf.rect(0, 0, 210, 28, "F");
  pdf.setTextColor(255, 255, 255);
  pdf.setFont("Kentta", "bold");
  pdf.setFontSize(16);
  pdf.text("Kenttä", 16, 12);
  pdf.setFont("Kentta", "normal");
  pdf.setFontSize(9);
  pdf.text("Nordic Service Oy", 16, 18);
  pdf.text(kicker, 194, 12, { align: "right" });
  pdf.setFont("Kentta", "bold");
  pdf.setFontSize(13);
  pdf.text(title, 194, 19, { align: "right" });
  pdf.setTextColor(31, 45, 42);
}

function party(pdf: jsPDF, y: number) {
  pdf.setFont("Kentta", "bold");
  pdf.setFontSize(11);
  pdf.text(COMPANY.name, 16, y);
  pdf.setFont("Kentta", "normal");
  pdf.setFontSize(9);
  pdf.text(`${COMPANY.address}`, 16, y + 5);
  pdf.text(`Y-tunnus ${COMPANY.businessId}`, 16, y + 10);
  pdf.text(`${COMPANY.email} · ${COMPANY.phone}`, 16, y + 15);
}

function rows(pdf: jsPDF, y: number, lines: { label: string; amount: number }[], vat: number, total: number) {
  pdf.setDrawColor(225, 231, 228);
  lines.forEach((line) => {
    pdf.setFont("Kentta", "normal");
    pdf.text(line.label, 16, y);
    pdf.text(euro(line.amount), 194, y, { align: "right" });
    pdf.line(16, y + 2, 194, y + 2);
    y += 8;
  });
  pdf.text("ALV 25,5 %", 16, y);
  pdf.text(euro(vat), 194, y, { align: "right" });
  y += 8;
  pdf.setFont("Kentta", "bold");
  pdf.setFontSize(12);
  pdf.text("Yhteensä", 16, y);
  pdf.text(euro(total), 194, y, { align: "right" });
  return y + 8;
}

function barcode(pdf: jsPDF, y: number, digits: string) {
  const modules = code128Modules(digits);
  const width = 178;
  const moduleWidth = width / modules.length;
  pdf.setFillColor(20, 24, 22);
  let x = 16;
  for (const bit of modules) {
    if (bit === "1") pdf.rect(x, y, moduleWidth, 16, "F");
    x += moduleWidth;
  }
  pdf.setFont("Kentta", "normal");
  pdf.setFontSize(7);
  pdf.setTextColor(70, 80, 76);
  pdf.text(digits, 16, y + 21);
  pdf.setTextColor(31, 45, 42);
}

export async function downloadQuotePdf(sheet: QuoteSheet) {
  const pdf = await document();
  header(pdf, "Tarjous", sheet.number);
  party(pdf, 40);
  pdf.setFont("Kentta", "bold");
  pdf.setFontSize(12);
  pdf.text(sheet.customerName, 120, 40);
  pdf.setFont("Kentta", "normal");
  pdf.setFontSize(9);
  pdf.text(sheet.title, 120, 46);
  pdf.text(`Voimassa ${sheet.validityDate}`, 120, 52);
  pdf.text(sheet.paymentTerms, 120, 57);
  const y = rows(pdf, 78, sheet.rows, sheet.vat, sheet.total);
  pdf.setFont("Kentta", "normal");
  pdf.setFontSize(8);
  const note = pdf.splitTextToSize(sheet.householdNote, 178);
  pdf.text(note, 16, y + 4);
  pdf.save(`${sheet.number}.pdf`);
}

export async function downloadInvoicePdf(sheet: InvoiceSheet) {
  const pdf = await document();
  header(pdf, "Lasku", sheet.number);
  party(pdf, 40);
  pdf.setFont("Kentta", "bold");
  pdf.setFontSize(12);
  pdf.text(sheet.customerName, 120, 40);
  pdf.setFont("Kentta", "normal");
  pdf.setFontSize(9);
  pdf.text(sheet.projectName, 120, 46);
  pdf.text(`Laskupäivä ${sheet.issueDate}`, 120, 52);
  pdf.text(`Eräpäivä ${sheet.dueDate} · ${sheet.paymentTerms}`, 120, 57);
  const y = rows(pdf, 78, sheet.rows, sheet.vat, sheet.total);
  pdf.setFontSize(9);
  pdf.setFont("Kentta", "normal");
  pdf.text(`Viitenumero ${sheet.reference}`, 16, y + 2);
  pdf.text(`IBAN ${DEMO_IBAN}`, 16, y + 8);
  pdf.setFontSize(8);
  pdf.text(DEMO_IBAN_NOTE, 16, y + 13);
  barcode(pdf, y + 18, sheet.barcode);
  pdf.setFontSize(8);
  const note = pdf.splitTextToSize(sheet.householdNote, 178);
  pdf.text(note, 16, y + 46);
  pdf.save(`${sheet.number}.pdf`);
}
