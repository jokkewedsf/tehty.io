import { test } from "node:test";
import assert from "node:assert/strict";
import { invoiceTexts, paymentTermsIn } from "./invoice-language";
import { invoiceSheet } from "./payments";

test("invoice texts follow the customer's language", () => {
  assert.equal(invoiceTexts("sv").invoice, "Faktura");
  assert.equal(invoiceTexts("en").dueDate, "Due date");
  assert.equal(invoiceTexts(null).total, "Yhteensä");
  assert.equal(paymentTermsIn("sv", "14 pv netto"), "14 dagar netto");
  assert.equal(paymentTermsIn("en", "Heti"), "Heti");
});

test("the invoice sheet carries the language into its rows and notes", () => {
  const base = { number: "L-1", customerName: "Kund Ab", customerType: "COMPANY", projectName: "", issueDate: "2027-01-01", dueDate: "2027-01-15",
    paymentTerms: "14 pv netto", reference: "1232", labourNet: 100, materialNet: 20, vat: 30.6, total: 150.6, status: "SENT" };
  const sv = invoiceSheet({ ...base, language: "sv" });
  assert.equal(sv.language, "sv");
  assert.equal(sv.paymentTerms, "14 dagar netto");
  assert.equal(sv.rows[0].label, "Arbete, exkl. moms");
  assert.equal(sv.vatLabel, "Moms 25,5 %");
  assert.equal(sv.householdNote, "");
  const fi = invoiceSheet(base);
  assert.equal(fi.rows[0].label, "Työ, veroton");
  assert.equal(fi.vatLabel, undefined);
});
