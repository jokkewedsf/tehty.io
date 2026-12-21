import { invoiceTexts } from "./invoice-language";
import { jsPDF } from "jspdf";
import { code128Modules } from "./code128";
import { DEMO_IBAN_NOTE, isDemoIban, type InvoiceSheet, type QuoteSheet, type Seller } from "./payments";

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

/** Downloads with the given file name (jsPDF's own save does not always keep it). */
function save(pdf: jsPDF, fileName: string) {
  const url = URL.createObjectURL(pdf.output("blob"));
  const link = window.document.createElement("a");
  link.href = url;
  // Plain ASCII: some browsers drop a download name with ä or ö and fall back to "download".
  link.download = fileName.replace(/[äå]/g, "a").replace(/[ÄÅ]/g, "A").replace(/ö/g, "o").replace(/Ö/g, "O").replace(/[^A-Za-z0-9._-]+/g, "-");
  window.document.body.appendChild(link);
  link.click();
  link.remove();
  setTimeout(() => URL.revokeObjectURL(url), 10_000);
}

function euro(value: number) {
  return `${value.toLocaleString("fi-FI", { minimumFractionDigits: 2, maximumFractionDigits: 2 })} €`;
}

function header(pdf: jsPDF, seller: Seller, kicker: string, title: string) {
  pdf.setFillColor(31, 77, 58);
  pdf.rect(0, 0, 210, 28, "F");
  pdf.setTextColor(255, 255, 255);
  pdf.setFont("Kentta", "bold");
  pdf.setFontSize(16);
  pdf.text("Kenttä", 16, 12);
  pdf.setFont("Kentta", "normal");
  pdf.setFontSize(9);
  pdf.text(seller.name, 16, 18);
  pdf.text(kicker, 194, 12, { align: "right" });
  pdf.setFont("Kentta", "bold");
  pdf.setFontSize(13);
  pdf.text(title, 194, 19, { align: "right" });
  pdf.setTextColor(31, 45, 42);
}

function party(pdf: jsPDF, seller: Seller, y: number) {
  pdf.setFont("Kentta", "bold");
  pdf.setFontSize(11);
  pdf.text(seller.name, 16, y);
  pdf.setFont("Kentta", "normal");
  pdf.setFontSize(9);
  const lines = [seller.address, `Y-tunnus ${seller.businessId}`, [seller.email, seller.phone].filter(Boolean).join(" · ")]
    .filter((line) => line && line.trim().length > 0);
  lines.forEach((line, index) => pdf.text(line, 16, y + 5 * (index + 1)));
}

function rows(pdf: jsPDF, y: number, lines: { label: string; amount: number; comment?: boolean }[], vat: number, total: number, vatLabel = "ALV 25,5 %", totalLabel = "Yhteensä") {
  pdf.setDrawColor(225, 231, 228);
  lines.forEach((line) => {
    pdf.setFont("Kentta", "normal");
    // Long descriptions wrap within the text column so they never run into the amount.
    const label: string[] = pdf.splitTextToSize(line.label, 140);
    pdf.text(label, 16, y);
    if (!line.comment) pdf.text(euro(line.amount), 194, y, { align: "right" });
    const height = (label.length - 1) * 4.5;
    pdf.line(16, y + height + 2, 194, y + height + 2);
    y += 8 + height;
  });
  pdf.text(pdf.splitTextToSize(vatLabel, 150), 16, y);
  pdf.text(euro(vat), 194, y, { align: "right" });
  y += 8;
  pdf.setFont("Kentta", "bold");
  pdf.setFontSize(12);
  pdf.text(totalLabel, 16, y);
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
  header(pdf, sheet.seller, "Tarjous", sheet.number);
  party(pdf, sheet.seller, 40);
  pdf.setFont("Kentta", "bold");
  pdf.setFontSize(12);
  pdf.text(sheet.customerName, 120, 40);
  pdf.setFont("Kentta", "normal");
  pdf.setFontSize(9);
  pdf.text(sheet.title, 120, 46);
  pdf.text(`Voimassa ${sheet.validityDate}`, 120, 52);
  pdf.text(sheet.paymentTerms, 120, 57);
  let y = rows(pdf, 78, sheet.rows, sheet.vat, sheet.total);
  if (sheet.options && sheet.options.length > 0) {
    // Lisävalinnat: not in the total above; the customer may add them.
    pdf.setFont("Kentta", "bold");
    pdf.setFontSize(10);
    pdf.text("Lisävalinnat (valittavissa, eivät sisälly yllä olevaan summaan)", 16, y + 6);
    pdf.setFont("Kentta", "normal");
    pdf.setFontSize(9);
    y += 12;
    for (const option of sheet.options) {
      pdf.text(`${option.selected ? "[x] " : ""}${option.title}${option.description ? ` – ${option.description}` : ""}`.slice(0, 110), 16, y);
      pdf.text(`${option.amountWithVat.toLocaleString("fi-FI", { minimumFractionDigits: 2, maximumFractionDigits: 2 })} € sis. alv`, 194, y, { align: "right" });
      y += 6;
    }
  }
  pdf.setFont("Kentta", "normal");
  pdf.setFontSize(8);
  const note = pdf.splitTextToSize(sheet.householdNote, 178);
  pdf.text(note, 16, y + 4);
  save(pdf, `${sheet.number}.pdf`);
}

export async function downloadInvoicePdf(sheet: InvoiceSheet) {
  const pdf = await document();
  const t = invoiceTexts(sheet.language);
  header(pdf, sheet.seller, t.invoice, sheet.number);
  party(pdf, sheet.seller, 40);
  pdf.setFont("Kentta", "bold");
  pdf.setFontSize(12);
  pdf.text(sheet.customerName, 120, 40);
  pdf.setFont("Kentta", "normal");
  pdf.setFontSize(9);
  pdf.text(sheet.projectName, 120, 46);
  pdf.text(`${t.issueDate} ${sheet.issueDate}`, 120, 52);
  pdf.text(`${t.dueDate} ${sheet.dueDate} · ${sheet.paymentTerms}`, 120, 57);
  if (sheet.buyerReference) pdf.text(`${t.yourRef} ${sheet.buyerReference}`, 120, 62);
  const y = rows(pdf, 78, sheet.rows, sheet.vat, sheet.total, sheet.vatLabel, t.total);
  pdf.setFontSize(9);
  pdf.setFont("Kentta", "normal");
  pdf.text(sheet.reference ? `${t.reference} ${sheet.reference}` : t.draft, 16, y + 2);
  const account = [sheet.seller.iban ? `IBAN ${sheet.seller.iban}` : t.noAccount, sheet.seller.bic ? `BIC ${sheet.seller.bic}` : ""]
    .filter(Boolean).join(" · ");
  pdf.text(account, 16, y + 8);
  const more = [sheet.secondAccount, sheet.lateInterest != null ? `${t.lateInterest} ${String(sheet.lateInterest).replace(".", ",")} %` : null, sheet.website]
    .filter(Boolean).join(" · ");
  if (more) pdf.text(more, 120, y + 2);
  pdf.setFontSize(8);
  if (isDemoIban(sheet.seller.iban)) pdf.text(DEMO_IBAN_NOTE, 16, y + 13);
  if (sheet.barcode) barcode(pdf, y + 18, sheet.barcode);
  pdf.setFontSize(8);
  const note = pdf.splitTextToSize([sheet.extraText, sheet.householdNote].filter(Boolean).join("\n\n"), 178);
  pdf.text(note, 16, y + 46);
  save(pdf, `${sheet.number}.pdf`);
}

/** A filled form as a PDF report: answers in order, photos and signatures as images. */
export type FormSheet = {
  seller: Seller;
  formName: string;
  jobCode: string;
  jobName: string;
  siteAddress: string | null;
  status: string;
  filledBy: string | null;
  date: string;
  rows: { type: string; label: string; text: string; images: string[] }[];
};

export async function downloadFormPdf(sheet: FormSheet) {
  const pdf = await document();
  header(pdf, sheet.seller, sheet.formName, sheet.jobCode);
  let y = 38;
  pdf.setFont("Kentta", "bold");
  pdf.setFontSize(13);
  pdf.text(sheet.jobName, 16, y);
  pdf.setFont("Kentta", "normal");
  pdf.setFontSize(9);
  y += 6;
  pdf.text([sheet.siteAddress, `${sheet.status} · ${sheet.date}${sheet.filledBy ? ` · ${sheet.filledBy}` : ""}`].filter(Boolean) as string[], 16, y);
  y += 14;
  const page = () => { if (y > 270) { pdf.addPage(); y = 20; } };
  pdf.setDrawColor(225, 231, 228);
  for (const row of sheet.rows) {
    page();
    if (row.type === "heading") {
      y += 3;
      pdf.setFont("Kentta", "bold");
      pdf.setFontSize(11);
      pdf.text(row.label, 16, y);
      y += 7;
      continue;
    }
    pdf.setFont("Kentta", "normal");
    pdf.setFontSize(9);
    pdf.setTextColor(95, 107, 119);
    const label: string[] = pdf.splitTextToSize(row.label, 62);
    pdf.text(label, 16, y);
    pdf.setTextColor(31, 45, 42);
    pdf.setFontSize(10);
    const value: string[] = pdf.splitTextToSize(row.text || "–", 112);
    pdf.text(value, 82, y);
    y += Math.max(label.length * 4.2, value.length * 4.6) + 2;
    if (row.images.length > 0) {
      let x = 82;
      const size = row.type === "signature" ? { w: 60, h: 20 } : { w: 50, h: 38 };
      for (const image of row.images) {
        if (x + size.w > 196) { x = 82; y += size.h + 3; }
        if (y + size.h > 285) { pdf.addPage(); y = 20; x = 82; }
        try {
          pdf.addImage(image, image.startsWith("data:image/png") ? "PNG" : "JPEG", x, y, size.w, size.h, undefined, "FAST");
        } catch {
          pdf.text("(kuvaa ei voitu liittää)", x, y + 5);
        }
        x += size.w + 4;
      }
      y += size.h + 3;
    }
    pdf.line(16, y - 1, 194, y - 1);
    y += 4;
  }
  pdf.setFontSize(8);
  pdf.setTextColor(95, 107, 119);
  pdf.text(`${sheet.seller.name} · Y-tunnus ${sheet.seller.businessId}`, 16, 290);
  save(pdf, `${sheet.jobCode}-${sheet.formName.replace(/[^\p{L}\p{N}]+/gu, "-")}.pdf`);
}

export type OrderSheet = {
  seller: Seller;
  number: string;
  supplierName: string;
  supplierEmail: string | null;
  jobCode: string;
  jobName: string;
  deliveryAddress: string | null;
  deliveryDate: string | null;
  notes: string | null;
  orderedBy: string | null;
  rows: { description: string; quantity: string; unitPrice: number | null; total: number | null }[];
  total: number;
};

/** A purchase order for the supplier: rows, delivery address and the order number to quote on the invoice. */
export async function downloadPurchaseOrderPdf(sheet: OrderSheet) {
  const pdf = await document();
  header(pdf, sheet.seller, "Tilaus", sheet.number);
  party(pdf, sheet.seller, 40);
  pdf.setFont("Kentta", "bold");
  pdf.setFontSize(11);
  pdf.text(sheet.supplierName, 120, 40);
  pdf.setFont("Kentta", "normal");
  pdf.setFontSize(9);
  const right = [sheet.supplierEmail, `Työmaa: ${sheet.jobCode} ${sheet.jobName}`, sheet.deliveryAddress ? `Toimitus: ${sheet.deliveryAddress}` : null,
    sheet.deliveryDate ? `Toivottu toimitus: ${sheet.deliveryDate}` : null].filter(Boolean) as string[];
  right.forEach((line, index) => pdf.text(pdf.splitTextToSize(line, 74), 120, 45 + index * 5));
  let y = 78;
  pdf.setFontSize(8);
  pdf.setTextColor(95, 107, 119);
  pdf.text("Tuote", 16, y);
  pdf.text("Määrä", 130, y, { align: "right" });
  pdf.text("á-hinta", 160, y, { align: "right" });
  pdf.text("Yhteensä", 194, y, { align: "right" });
  pdf.setTextColor(31, 45, 42);
  pdf.setDrawColor(225, 231, 228);
  y += 6;
  pdf.setFontSize(9);
  for (const row of sheet.rows) {
    if (y > 270) { pdf.addPage(); y = 20; }
    const text: string[] = pdf.splitTextToSize(row.description, 100);
    pdf.text(text, 16, y);
    pdf.text(row.quantity, 130, y, { align: "right" });
    pdf.text(row.unitPrice === null ? "–" : euro(row.unitPrice), 160, y, { align: "right" });
    pdf.text(row.total === null ? "–" : euro(row.total), 194, y, { align: "right" });
    const height = (text.length - 1) * 4.5;
    pdf.line(16, y + height + 2, 194, y + height + 2);
    y += 8 + height;
  }
  pdf.setFont("Kentta", "bold");
  pdf.text("Yhteensä alv 0 %", 16, y + 2);
  pdf.text(euro(sheet.total), 194, y + 2, { align: "right" });
  pdf.setFont("Kentta", "normal");
  y += 12;
  if (sheet.notes) { pdf.text(pdf.splitTextToSize(sheet.notes, 178), 16, y); y += 10; }
  pdf.setFontSize(9);
  pdf.text(`Merkitkää laskuun tilausnumero ${sheet.number}.${sheet.orderedBy ? ` Tilaaja: ${sheet.orderedBy}.` : ""}`, 16, y);
  save(pdf, `${sheet.number}.pdf`);
}

/** A job report (Projektiraportti): sections of rows with chosen columns, totals and sign-offs. */
export type JobReportSheet = {
  seller: Seller;
  showCompany: boolean;
  title: string;
  subtitle: string;
  period: string;
  sections: { heading: string; columns: { label: string; align?: "right"; width: number }[]; rows: string[][]; total?: string[] }[];
  signoffs: string[];
};

export async function downloadJobReportPdf(sheet: JobReportSheet, fileName: string) {
  const pdf = await document();
  header(pdf, sheet.seller, "Projektiraportti", sheet.title);
  let y = 38;
  if (sheet.showCompany) {
    party(pdf, sheet.seller, y);
    y += 22;
  }
  pdf.setFont("Kentta", "bold");
  pdf.setFontSize(11);
  pdf.text(sheet.subtitle, 16, y);
  pdf.setFont("Kentta", "normal");
  pdf.setFontSize(9);
  pdf.text(sheet.period, 16, y + 5);
  y += 14;
  const page = (needed = 8) => { if (y + needed > 282) { pdf.addPage(); y = 20; } };
  for (const section of sheet.sections) {
    page(18);
    pdf.setFont("Kentta", "bold");
    pdf.setFontSize(10);
    pdf.text(section.heading, 16, y);
    y += 6;
    pdf.setFontSize(8);
    const xs: number[] = [];
    let x = 16;
    section.columns.forEach((c) => { xs.push(x); x += c.width; });
    const cell = (text: string, i: number, bold = false) => {
      const c = section.columns[i];
      pdf.setFont("Kentta", bold ? "bold" : "normal");
      const lines: string[] = pdf.splitTextToSize(text ?? "", c.width - 2);
      if (c.align === "right") pdf.text(lines, xs[i] + c.width - 2, y, { align: "right" });
      else pdf.text(lines, xs[i], y);
      return lines.length;
    };
    section.columns.forEach((c, i) => cell(c.label, i, true));
    pdf.setDrawColor(200, 208, 204);
    pdf.line(16, y + 1.5, 194, y + 1.5);
    y += 5;
    for (const row of section.rows) {
      page();
      const height = Math.max(...row.map((value, i) => cell(value, i)));
      y += 4 * height + 1;
    }
    if (section.total) {
      page();
      pdf.line(16, y - 2.5, 194, y - 2.5);
      section.total.forEach((value, i) => cell(value, i, true));
      y += 5;
    }
    y += 5;
  }
  if (sheet.signoffs.length) {
    page(16);
    pdf.setFont("Kentta", "bold");
    pdf.setFontSize(10);
    pdf.text("Tilaajan kuittaukset", 16, y);
    y += 6;
    pdf.setFont("Kentta", "normal");
    pdf.setFontSize(9);
    for (const line of sheet.signoffs) {
      page();
      pdf.text(pdf.splitTextToSize(line, 178), 16, y);
      y += 5;
    }
  }
  save(pdf, fileName);
}
