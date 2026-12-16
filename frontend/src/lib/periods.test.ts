import { test } from "node:test";
import assert from "node:assert/strict";
import { flexPeriodOf, payPeriodOf, previousPayPeriod } from "./periods";

test("monthly pay period is the calendar month", () => {
  assert.deepEqual(payPeriodOf("MONTH", null, "2026-02-14"), { from: "2026-02-01", to: "2026-02-28", label: "helmikuu 2026" });
});

test("two-week pay periods run on from the anchor, also before it", () => {
  assert.equal(payPeriodOf("TWO_WEEKS", "2026-01-05", "2026-01-18").from, "2026-01-05");
  assert.equal(payPeriodOf("TWO_WEEKS", "2026-01-05", "2026-01-19").from, "2026-01-19");
  assert.equal(payPeriodOf("TWO_WEEKS", "2026-01-05", "2026-01-19").to, "2026-02-01");
  assert.equal(payPeriodOf("TWO_WEEKS", "2026-01-05", "2026-01-04").from, "2025-12-22");
  assert.equal(previousPayPeriod("TWO_WEEKS", "2026-01-05", "2026-01-20").from, "2026-01-05");
  assert.equal(previousPayPeriod("MONTH", null, "2026-03-10").from, "2026-02-01");
});

test("flex periods: week from Monday, quarter and year", () => {
  assert.deepEqual([flexPeriodOf("WEEK", "2026-12-16").from, flexPeriodOf("WEEK", "2026-12-16").to], ["2026-12-14", "2026-12-20"]);
  assert.deepEqual([flexPeriodOf("QUARTER", "2026-12-16").from, flexPeriodOf("QUARTER", "2026-12-16").to], ["2026-10-01", "2026-12-31"]);
  assert.equal(flexPeriodOf("YEAR", "2026-05-01").from, "2026-01-01");
  assert.equal(flexPeriodOf("MONTH", "2026-12-16").to, "2026-12-31");
});
