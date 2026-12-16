import { test } from "node:test";
import assert from "node:assert/strict";
import { cleanIban, cleanReference, pain001 } from "./sepa";

test("IBAN and reference checks match the server", () => {
  assert.equal(cleanIban("FI21 1234 5600 0007 85"), "FI2112345600000785");
  assert.throws(() => cleanIban("FI21 1234 5600 0007 86"));
  assert.equal(cleanIban("DE89 3704 0044 0532 0130 00"), "DE89370400440532013000");
  assert.equal(cleanReference("1232"), "1232");
  assert.equal(cleanReference("0000 1232"), "1232");
  assert.throws(() => cleanReference("1233"));
  assert.equal(cleanReference("RF18 5390 0754 7034"), "RF18539007547034");
  assert.equal(cleanIban(""), null);
});

test("payment file sums and escapes", () => {
  const xml = pain001("M1", { name: "Oy", iban: "FI2112345600000785", bic: null }, "2026-12-17",
    [{ invoiceNumber: "T-1", supplierName: "A & B", iban: "FI2112345600000785", bic: null, reference: "1232", amount: 125.5 },
     { invoiceNumber: "T-2", supplierName: "C", iban: "FI2112345600000785", bic: "NDEAFIHH", reference: null, amount: 10.1 }], "2026-12-16T10:00:00");
  assert.match(xml, /<CtrlSum>135\.60<\/CtrlSum>/);
  assert.match(xml, /<Nm>A &amp; B<\/Nm>/);
  assert.match(xml, /<Ref>1232<\/Ref>/);
  assert.match(xml, /<Ustrd>Lasku T-2<\/Ustrd>/);
  assert.match(xml, /NOTPROVIDED/);
});
