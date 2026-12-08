import assert from "node:assert/strict";
import test from "node:test";
import { costReport } from "./demo-store";
import { buildSeed } from "./seed";

test("demo cost report prices labour at cost rate and materials at purchase price", () => {
  const db = buildSeed();
  const report = costReport(db, 3);
  const labour = report.lines.find((line) => line.code === "1610")!;
  const material = report.lines.find((line) => line.code === "1620")!;
  // 5 h × 36 €/h cost rate, against a 900 € budget.
  assert.equal(labour.actual, 180);
  assert.equal(labour.actualHours, 5);
  assert.equal(labour.remaining, 720);
  assert.equal(labour.usedPercent, 20);
  // 8 × 28.50 € purchase price plus a 142.40 € supplier invoice, against 400 €.
  assert.equal(material.actual, 370.4);
  assert.equal(material.usedPercent, 93);
  assert.equal(report.budgetTotal, 1420);
  assert.equal(report.actualTotal, 550.4);
  assert.equal(report.unbookedActual, 0);
});

test("costs that are not booked to a line show up as unbooked", () => {
  const db = buildSeed();
  const entry = db.timesheets.find((item) => item.projectId === 3)!;
  entry.budgetLineId = null;
  const report = costReport(db, 3);
  assert.equal(report.unbookedActual, 180);
  assert.equal(report.unbookedHours, 5);
  assert.equal(report.lines.find((line) => line.code === "1610")!.actual, 0);
  assert.equal(report.actualTotal, 550.4);
});

test("purchase invoice amounts count on their line, or as unbooked without one", () => {
  const db = buildSeed();
  const subcontract = db.purchaseInvoices!.find((item) => item.invoiceNumber === "PL-2026-118")!;
  subcontract.allocations.push({ id: 900, projectId: 3, budgetLineId: null, amount: 480, description: null,
    projectCode: "", projectName: "", budgetLineCode: null, budgetLineName: null });
  const report = costReport(db, 3);
  assert.equal(report.unbookedActual, 480);
  assert.equal(report.actualTotal, 1030.4);
  // Another job is not affected.
  assert.equal(costReport(db, 1).actualTotal, costReport(buildSeed(), 1).actualTotal);
});
