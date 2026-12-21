import assert from "node:assert/strict";
import test from "node:test";
import { code128Modules } from "./code128";
import { DEMO_IBAN, DEMO_SELLER, ibanIsValid, invoiceSheet, quoteSheet, sellerFromInvoice, viitenumero, virtuaaliviivakoodi, type Seller } from "./payments";
import { COMPANY } from "./money";

test("demo IBAN passes the checksum and is obviously not a real account", () => {
  assert.equal(ibanIsValid(DEMO_IBAN), true);
  assert.match(ibanCompact(DEMO_IBAN), /^FI06/);
});

test("viitenumero uses weights 7, 3 and 1", () => {
  assert.equal(viitenumero("123456"), "1234561");
  assert.equal(viitenumero("1046"), "10469");
});

test("version 4 bank barcode lays out amount, reference and due date", () => {
  const code = virtuaaliviivakoodi({
    iban: DEMO_IBAN,
    amount: 2609.4,
    reference: "10469",
    dueDate: "2026-12-19",
  });
  assert.equal(code.length, 54);
  assert.equal(code.slice(0, 1), "4");
  assert.equal(code.slice(1, 17), "0600000000000000");
  assert.equal(code.slice(17, 25), "00260940");
  assert.equal(code.slice(25, 28), "000");
  assert.equal(code.slice(28, 48), "00000000000000010469");
  assert.equal(code.slice(48), "261219");
  assert.equal(code128Modules(code).startsWith("11010011100"), true);
});

test("quote sheet totals include VAT and the household-credit note", () => {
  const sheet = quoteSheet({
    quoteNumber: "TAR-2397",
    title: "Terassin vesieristys",
    customerName: "Mira Salonen",
    customerType: "PRIVATE",
    validityDate: "2026-12-20",
    paymentTerms: "14 päivää netto",
    labourAmount: 1680,
    materialAmount: 510,
    marginPercent: 0,
    vat: 558.45,
    totalAmount: 2748.45,
  });
  const net = sheet.rows.reduce((sum, row) => sum + row.amount, 0);
  assert.equal(Math.round((net + sheet.vat) * 100) / 100, sheet.total);
  assert.equal(sheet.total, 2748.45);
  assert.match(sheet.householdNote, /693[,.]36/);
});

test("invoice sheet barcode uses the payable total", () => {
  const sheet = invoiceSheet({
    number: "L-1046",
    customerName: "Mira Salonen",
    customerType: "PRIVATE",
    projectName: "Terassin vesieristys",
    issueDate: "2026-12-01",
    dueDate: "2026-12-15",
    paymentTerms: "14 päivää netto",
    reference: "10469",
    labourNet: 1680,
    materialNet: 399.2,
    vat: 530.2,
    total: 2609.4,
  });
  assert.equal(Math.round((sheet.rows[0].amount + sheet.rows[1].amount + sheet.vat) * 100) / 100, sheet.total);
  assert.equal(sheet.barcode.slice(17, 25), "00260940");
  assert.equal(sheet.reference, "10469");
});

const INVOICE = {
  number: "L-1046",
  customerName: "Mira Salonen",
  customerType: "PRIVATE",
  projectName: "Terassin vesieristys",
  issueDate: "2026-12-01",
  dueDate: "2026-12-15",
  paymentTerms: "14 päivää netto",
  reference: "10469",
  labourNet: 1680,
  materialNet: 399.2,
  vat: 530.2,
  total: 2609.4,
};

test("invoice barcode carries the seller's own IBAN", () => {
  const seller: Seller = { ...DEMO_SELLER, name: "Virta Oy", iban: "FI21 1234 5600 0007 85" };
  const sheet = invoiceSheet(INVOICE, seller);
  assert.equal(sheet.seller.name, "Virta Oy");
  assert.equal(sheet.barcode.slice(1, 17), "2112345600000785");
});

test("invoice without a valid seller IBAN has no barcode", () => {
  assert.equal(invoiceSheet(INVOICE, { ...DEMO_SELLER, iban: null }).barcode, "");
  assert.equal(invoiceSheet(INVOICE, { ...DEMO_SELLER, iban: "FI21 1234 5600 0007 86" }).barcode, "");
});

test("an issued invoice keeps its stored seller details", () => {
  const stored = sellerFromInvoice({
    sellerName: "Vanha Nimi Oy", sellerBusinessId: "0112038-9", sellerAddress: "Vanhatie 1, 00100 Helsinki",
    sellerEmail: null, sellerPhone: null, sellerIban: "FI21 1234 5600 0007 85", sellerBic: null,
  }, { ...COMPANY, name: "Uusi Nimi Oy" });
  assert.equal(stored.name, "Vanha Nimi Oy");
  assert.equal(stored.address, "Vanhatie 1, 00100 Helsinki");

  const legacy = sellerFromInvoice({ sellerName: "Nordic Service Oy", sellerBusinessId: "2481563-4" }, COMPANY);
  assert.equal(legacy.iban, COMPANY.iban);
});

function ibanCompact(value: string) {
  return value.replace(/\s/g, "");
}

test("quote sheet carries the optional lines for the PDF", () => {
  const sheet = quoteSheet({ quoteNumber: "TAR-1", title: "Lämpöpumppu", customerName: "Asiakas", validityDate: "2026-12-31", paymentTerms: "14 pv netto",
    labourAmount: 100, materialAmount: 200, marginAmount: 0, vat: 75.3, totalAmount: 375.3,
    options: [{ title: "Seinäteline", description: null, amountWithVat: 225.9, selected: true }] } as Parameters<typeof quoteSheet>[0]);
  assert.equal(sheet.options?.length, 1);
  assert.equal(sheet.options?.[0].title, "Seinäteline");
});
