import assert from "node:assert/strict";
import test from "node:test";
import {
  conflicts,
  durationMinutes,
  easterSunday,
  elapsedHours,
  holidayName,
  hoursFromClock,
  isoWeek,
  moveVisit,
  placeVisit,
  resizeVisit,
  weekStartMonday,
} from "./schedule";

const visit = (id: number, technicianId: number | null, start: string | null, end: string | null) => ({
  id,
  technicianId,
  scheduledStart: start,
  scheduledEnd: end,
});

test("touching visits do not conflict, overlapping ones do", () => {
  const morning = visit(1, 2, "2026-12-07T08:00", "2026-12-07T10:00");
  const next = visit(2, 2, "2026-12-07T10:00", "2026-12-07T12:00");
  const overlap = visit(3, 2, "2026-12-07T09:30", "2026-12-07T11:00");
  const otherTech = visit(4, 3, "2026-12-07T09:00", "2026-12-07T11:00");
  assert.equal(conflicts([morning, next], morning).length, 0);
  assert.deepEqual(conflicts([morning, overlap, otherTech], morning).map((item) => item.id), [3]);
  assert.equal(conflicts([morning], otherTech).length, 0);
  assert.equal(conflicts([morning], visit(9, null, null, null)).length, 0);
});

test("move keeps duration and clamps inside the workday", () => {
  const moved = moveVisit("2026-12-07T08:00", "2026-12-07T10:00", { technicianId: 4, date: "2026-12-08", startMinutes: 15 * 60 });
  assert.equal(moved.technicianId, 4);
  assert.equal(moved.scheduledStart, "2026-12-08T15:00");
  assert.equal(moved.scheduledEnd, "2026-12-08T17:00");
  assert.equal(durationMinutes(moved.scheduledStart, moved.scheduledEnd), 120);

  const late = moveVisit("2026-12-07T08:00", "2026-12-07T11:00", { technicianId: 2, date: "2026-12-07", startMinutes: 17 * 60 });
  assert.equal(late.scheduledStart, "2026-12-07T15:00");
  assert.equal(late.scheduledEnd, "2026-12-07T18:00");
});

test("unscheduled drop gets two hours and resize stays on a 30-minute grid", () => {
  const placed = placeVisit(visit(8, null, null, null), { technicianId: 5, date: "2026-12-09", startMinutes: 7 * 60 + 15 });
  assert.equal(placed.scheduledStart, "2026-12-09T07:30");
  assert.equal(placed.scheduledEnd, "2026-12-09T09:30");
  assert.equal(resizeVisit("2026-12-09T07:30", 7 * 60 + 40), "2026-12-09T08:00");
  assert.equal(resizeVisit("2026-12-09T07:30", 6 * 60), "2026-12-09T08:00");
  assert.equal(resizeVisit("2026-12-09T16:00", 20 * 60), "2026-12-09T18:00");
});

test("timer hours use the elapsed minutes", () => {
  assert.equal(hoursFromClock("08:00", "10:15"), 2.25);
  const logged = elapsedHours("2026-12-06T08:00:00.000Z", "2026-12-06T09:30:00.000Z");
  assert.equal(logged.totalHours, 1.5);
  assert.equal(logged.workDate, "2026-12-06");
  assert.throws(() => elapsedHours("2026-12-06T10:00:00.000Z", "2026-12-06T10:00:00.000Z"), /Lopetusajan/);
});

test("finnish week starts on monday and marks public holidays", () => {
  assert.equal(weekStartMonday("2026-12-06"), "2026-11-30");
  assert.equal(isoWeek("2026-12-06").week, 49);
  assert.equal(easterSunday(2026), "2026-04-05");
  assert.equal(holidayName("2026-04-03"), "Pitkäperjantai");
  assert.equal(holidayName("2026-05-14"), "Helatorstai");
  assert.equal(holidayName("2026-06-19"), "Juhannusaatto");
  assert.equal(holidayName("2026-12-06"), "Itsenäisyyspäivä");
  assert.equal(holidayName("2026-12-07"), null);
});
