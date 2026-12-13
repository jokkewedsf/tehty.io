import assert from "node:assert/strict";
import test from "node:test";
import {
  conflicts,
  displayStamp,
  durationMinutes,
  easterSunday,
  formatElapsed,
  holidayName,
  hoursFromClock,
  isoWeek,
  localStamp,
  moveVisit,
  placeVisit,
  resizeVisit,
  timerEntries,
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
  const [logged] = timerEntries("2026-12-06T08:00:00.000Z", "2026-12-06T09:30:00.000Z");
  assert.equal(logged.totalHours, 1.5);
  assert.equal(logged.workDate, "2026-12-06");
  assert.throws(() => timerEntries("2026-12-06T10:00:00.000Z", "2026-12-06T09:59:00.000Z"), /Lopetusajan/);
});

test("a timer stopped within its first minute logs one minute, not a zero-length entry", () => {
  const [sameMinute] = timerEntries("2026-12-06T10:00:05.000Z", "2026-12-06T10:00:40.000Z");
  assert.notEqual(sameMinute.startTime, sameMinute.endTime);
  assert.equal(hoursFromClock(sameMinute.startTime, sameMinute.endTime), 0.02);
  assert.equal(sameMinute.totalHours, 0.02);
  const [instant] = timerEntries("2026-12-06T10:00:00.000Z", "2026-12-06T10:00:00.000Z");
  assert.equal(instant.totalHours, 0.02);
  // Hours match the clock times that are sent, so the server computes the same total.
  const [long] = timerEntries("2026-12-06T08:51:50.000Z", "2026-12-06T11:05:10.000Z");
  assert.equal(long.totalHours, hoursFromClock(long.startTime, long.endTime));
  assert.equal(long.totalHours, 2.23);
});

test("a timer running past midnight is logged as one entry per day", () => {
  // Local times, so the split happens at the viewer's midnight whatever TZ the test runs in.
  const at = (day: number, h: number, m: number, sec = 0) => new Date(2026, 11, day, h, m, sec).toISOString();
  assert.equal(hoursFromClock("22:00", "00:00"), 2);
  const night = timerEntries(at(12, 22, 30, 15), at(13, 1, 45, 30));
  assert.deepEqual(night.map(({ workDate, startTime, endTime, totalHours }) => ({ workDate, startTime, endTime, totalHours })), [
    { workDate: "2026-12-12", startTime: "22:30", endTime: "00:00", totalHours: 1.5 },
    { workDate: "2026-12-13", startTime: "00:00", endTime: "01:45", totalHours: 1.75 },
  ]);
  assert.equal(night[0].endsAt, at(13, 0, 0));
  // Stopped in the last minute before midnight, or right at it: one entry ending at 00:00.
  const lastMinute = timerEntries(at(12, 23, 59, 30), at(13, 0, 0, 10));
  assert.deepEqual(lastMinute.map((entry) => [entry.workDate, entry.startTime, entry.endTime, entry.totalHours]), [["2026-12-12", "23:59", "00:00", 0.02]]);
  // Retrying from the saved midnight start logs only the rest.
  const rest = timerEntries(night[0].endsAt, at(13, 1, 45, 30));
  assert.deepEqual(rest.map((entry) => [entry.workDate, entry.startTime, entry.endTime]), [["2026-12-13", "00:00", "01:45"]]);
});

test("the timer readout shows hours once past an hour", () => {
  assert.equal(formatElapsed(0), "00:00");
  assert.equal(formatElapsed(-5000), "00:00");
  assert.equal(formatElapsed(59 * 60_000 + 59_000), "59:59");
  assert.equal(formatElapsed(60 * 60_000), "1:00:00");
  assert.equal(formatElapsed((2 * 3600 + 14 * 60 + 3) * 1000), "2:14:03");
  assert.equal(formatElapsed(11 * 3600_000 + 5 * 60_000 + 7_000), "11:05:07");
});

test("sign-off stamps are local wall time and display in local time", () => {
  const moment = new Date(2026, 11, 13, 8, 51, 7);
  assert.equal(localStamp(moment), "2026-12-13T08:51:07");
  assert.equal(displayStamp(localStamp(moment)), "2026-12-13 08:51");
  // Older stamps saved as UTC are shown in the viewer's time zone.
  assert.equal(displayStamp(moment.toISOString()), "2026-12-13 08:51");
  assert.equal(displayStamp(null), "");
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
