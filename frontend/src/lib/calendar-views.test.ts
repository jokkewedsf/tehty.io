import { test } from "node:test";
import assert from "node:assert/strict";
import { addMonthsIso, monthWeeks, onDate, packBars, stepCursor, visibleRange } from "./calendar-views";

test("month weeks start on Monday and cover the whole month", () => {
  const weeks = monthWeeks("2026-12-17");
  assert.equal(weeks[0][0], "2026-11-30");
  assert.equal(weeks[weeks.length - 1][6], "2027-01-03");
  assert.equal(weeks.length, 5);
  assert.equal(monthWeeks("2026-02-10").length, 5);
  assert.equal(monthWeeks("2027-02-10").length, 4);
});

test("month steps keep the day where the month has it", () => {
  assert.equal(addMonthsIso("2026-01-31", 1), "2026-02-28");
  assert.equal(addMonthsIso("2026-01-15", -1), "2025-12-15");
  assert.equal(stepCursor("month", "2026-03-31", -1), "2026-02-28");
  assert.equal(stepCursor("day", "2026-03-31", 1), "2026-04-01");
  assert.equal(stepCursor("timeline", "2026-03-31", 1), "2026-04-07");
});

test("timeline shows four weeks from Monday", () => {
  assert.deepEqual(visibleRange("timeline", "2026-12-17"), ["2026-12-14", "2027-01-11"]);
  assert.deepEqual(visibleRange("day", "2026-12-17"), ["2026-12-17", "2026-12-18"]);
});

test("a visit over several days is on each of them", () => {
  const visit = { scheduledStart: "2026-12-14T08:00:00", scheduledEnd: "2026-12-16T15:00:00" };
  assert.equal(onDate(visit, "2026-12-15"), true);
  assert.equal(onDate(visit, "2026-12-17"), false);
});

test("overlapping visits go on separate lanes, clipped to the days on screen", () => {
  const days = ["2026-12-14", "2026-12-15", "2026-12-16", "2026-12-17"];
  const { bars, lanes } = packBars([
    { id: 1, scheduledStart: "2026-12-10T08:00:00", scheduledEnd: "2026-12-15T16:00:00" },
    { id: 2, scheduledStart: "2026-12-15T08:00:00", scheduledEnd: "2026-12-15T12:00:00" },
    { id: 3, scheduledStart: "2026-12-16T08:00:00", scheduledEnd: "2026-12-20T12:00:00" },
    { id: 4, scheduledStart: "2026-12-30T08:00:00", scheduledEnd: "2026-12-30T12:00:00" },
  ], days);
  assert.equal(lanes, 2);
  assert.deepEqual(bars.map((bar) => [bar.item.id, bar.from, bar.to, bar.lane]), [[1, 0, 1, 0], [2, 1, 1, 1], [3, 2, 3, 0]]);
});
