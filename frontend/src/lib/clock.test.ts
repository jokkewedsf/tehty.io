import { test } from "node:test";
import assert from "node:assert/strict";
import { IDLE, nextView, workedMinutes } from "./clock";

const job = { id: 7, code: "TY-7", name: "Katto" };
const type = { id: 2, name: "Asennus" };

test("start, pause, resume and stop on the phone", () => {
  const started = nextView(IDLE, { kind: "start", at: "2026-12-21T06:00:00Z", job, type });
  assert.equal(started.running, true);
  assert.equal(started.projectCode, "TY-7");
  const paused = nextView(started, { kind: "pause", at: "2026-12-21T08:00:00Z" });
  assert.equal(paused.pausedSince, "2026-12-21T08:00:00Z");
  const resumed = nextView(paused, { kind: "resume", at: "2026-12-21T08:25:00Z" });
  assert.equal(resumed.pausedMinutes, 25);
  assert.equal(resumed.pausedSince, null);
  assert.equal(workedMinutes(resumed, new Date("2026-12-21T10:00:00Z").getTime()), 4 * 60 - 25);
  assert.equal(nextView(resumed, { kind: "stop", at: "2026-12-21T10:00:00Z" }).running, false);
});

test("a pause going on does not count as work; switching starts again", () => {
  const started = nextView(IDLE, { kind: "start", at: "2026-12-21T06:00:00Z", job, type });
  const paused = nextView(started, { kind: "pause", at: "2026-12-21T07:00:00Z" });
  assert.equal(workedMinutes(paused, new Date("2026-12-21T07:30:00Z").getTime()), 60);
  const switched = nextView(paused, { kind: "switch", at: "2026-12-21T07:30:00Z", job: { ...job, id: 8 }, type });
  assert.equal(switched.projectId, 8);
  assert.equal(switched.pausedMinutes, 0);
  assert.equal(workedMinutes(switched, new Date("2026-12-21T07:40:00Z").getTime()), 10);
});
