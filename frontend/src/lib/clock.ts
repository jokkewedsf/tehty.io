/** The work clock's state on the phone: how long it has run and what an action does to it. */

/** The running clock as the server sends it (/api/clock). */
export type ClockView = {
  running: boolean;
  projectId: number | null;
  projectCode: string | null;
  projectName: string | null;
  workTypeId: number | null;
  workTypeName: string | null;
  startedAt: string | null;
  pausedMinutes: number;
  pausedSince: string | null;
};

/** Minutes worked so far: from the start, less pauses (also a pause going on). */
export function workedMinutes(clock: ClockView, now = Date.now()): number {
  if (!clock.running || !clock.startedAt) return 0;
  const total = (now - new Date(clock.startedAt).getTime()) / 60000;
  const pausing = clock.pausedSince ? (now - new Date(clock.pausedSince).getTime()) / 60000 : 0;
  return Math.max(0, Math.floor(total - clock.pausedMinutes - pausing));
}

export const IDLE: ClockView = { running: false, projectId: null, projectCode: null, projectName: null, workTypeId: null, workTypeName: null, startedAt: null, pausedMinutes: 0, pausedSince: null };

/** What the clock looks like after an action, worked out on the phone (for when it was queued offline). */
export function nextView(view: ClockView, action: { kind: "start" | "switch"; at: string; job: { id: number; code: string; name: string }; type: { id: number; name: string } }
  | { kind: "pause" | "resume" | "stop"; at: string }): ClockView {
  if (action.kind === "stop") return IDLE;
  if (action.kind === "start" || action.kind === "switch") {
    return { running: true, projectId: action.job.id, projectCode: action.job.code, projectName: action.job.name, workTypeId: action.type.id,
      workTypeName: action.type.name, startedAt: action.at, pausedMinutes: 0, pausedSince: null };
  }
  if (action.kind === "pause") return view.pausedSince ? view : { ...view, pausedSince: action.at };
  if (!view.pausedSince) return view;
  return { ...view, pausedMinutes: view.pausedMinutes + Math.floor((new Date(action.at).getTime() - new Date(view.pausedSince).getTime()) / 60000), pausedSince: null };
}

