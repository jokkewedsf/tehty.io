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
  // 8 × 28.50 € purchase price, against 400 €.
  assert.equal(material.actual, 228);
  assert.equal(material.usedPercent, 57);
  assert.equal(report.budgetTotal, 1420);
  assert.equal(report.actualTotal, 408);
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
  assert.equal(report.actualTotal, 408);
});
