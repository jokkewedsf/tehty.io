import { test } from "node:test";
import assert from "node:assert/strict";
import { accrual, creditYearStart, defaultAgreement, holidayDaysTaken, isChurchHoliday, tesDays, tesTotal } from "./tes";

const law = { ...defaultAgreement(), template: "LAW" as const };

test("daily overtime: first two hours, then the rest", () => {
  const [day] = tesDays(law, [{ date: "2026-12-15", hours: 7 }, { date: "2026-12-15", hours: 5 }]);
  assert.deepEqual([day.normal, day.ot1, day.ot2], [8, 2, 2]);
});

test("normal hours over 40 a week are weekly overtime; Saturday is marked", () => {
  const entries = [14, 15, 16, 17, 18].map((d) => ({ date: `2026-12-${d}`, hours: 8 }));
  const days = tesDays(law, [...entries, { date: "2026-12-19", hours: 6 }]);
  assert.equal(days[5].weeklyOt, 6);
  assert.equal(days[5].saturday, 6);
  assert.equal(tesTotal(days).normal, 40);
});

test("evening and night hours from the clock", () => {
  const [late] = tesDays(law, [{ date: "2026-12-14", start: "20:00", end: "02:00", hours: 6 }]);
  assert.deepEqual([late.evening, late.night], [2, 4]);
  const [early] = tesDays(law, [{ date: "2026-12-14", start: "05:00", end: "13:00", hours: 8 }]);
  assert.equal(early.night, 1);
});

test("Sundays and church holidays, not Christmas Eve", () => {
  assert.equal(tesDays(law, [{ date: "2026-12-25", hours: 4 }])[0].sunday, 4);
  assert.equal(tesDays(law, [{ date: "2026-12-24", hours: 4 }])[0].sunday, 0);
  assert.equal(isChurchHoliday("2027-03-26"), true);
  assert.equal(isChurchHoliday("2027-06-26"), true);
});

test("holiday months by 14 days or 35 hours, longer rate after a year", () => {
  const worked = new Map<string, number>();
  for (let d = 1; d <= 14; d++) worked.set(`2026-04-${String(d).padStart(2, "0")}`, 4);
  for (let d = 4; d <= 13; d++) worked.set(`2026-05-${String(d).padStart(2, "0")}`, 4);
  for (let d = 1; d <= 10; d++) worked.set(`2026-06-${String(d).padStart(2, "0")}`, 3);
  const newcomer = accrual(law, "2026-04-01", "2026-06-30", worked, new Set(), 8, "2026-04-15");
  assert.deepEqual([newcomer.fullMonths, newcomer.perMonth, newcomer.earnedDays], [2, 2, 4]);
  const longer = accrual(law, "2026-04-01", "2026-06-30", worked, new Set(), 8, "2025-01-10");
  assert.deepEqual([longer.perMonth, longer.earnedDays], [2.5, 5]);
  assert.equal(creditYearStart("2027-03-31"), "2026-04-01");
});

test("holiday days taken count Monday to Saturday", () => {
  assert.equal(holidayDaysTaken("2026-12-21", "2026-12-27"), 3);
  assert.equal(holidayDaysTaken("2026-07-06", "2026-07-12"), 6);
});
