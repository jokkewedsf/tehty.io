import { TECHNICIANS } from "./schedule";
import type { DemoDb, Project } from "./types";

/**
 * The map in the browser-only demo. Demo addresses have no coordinates, so each site gets a stable
 * spot around Tampere from its address; routes and nearest technicians use the same estimate as
 * the server (straight line × 1.3 at 55 km/h).
 */

type Fail = (message: string, status?: number) => never;

const CENTER = { lat: 61.4978, lng: 23.761 };

function spot(seed: string) {
  let hash = 0;
  for (const char of seed) hash = (hash * 31 + char.charCodeAt(0)) >>> 0;
  const angle = (hash % 360) * (Math.PI / 180);
  const distance = 0.02 + ((hash >>> 9) % 100) / 100 * 0.12;
  return { lat: CENTER.lat + Math.sin(angle) * distance * 0.5, lng: CENTER.lng + Math.cos(angle) * distance };
}

function where(db: DemoDb, project: Project) {
  const moved = ((db as DemoDb & { mapPins?: Record<string, { lat: number; lng: number }> }).mapPins ?? {})[`JOB-${project.id}`];
  return moved ?? (project.siteAddress ? spot(project.siteAddress) : null);
}

function km(a: { lat: number; lng: number }, b: { lat: number; lng: number }) {
  const r = (d: number) => (d * Math.PI) / 180;
  const h = Math.sin(r(b.lat - a.lat) / 2) ** 2 + Math.cos(r(a.lat)) * Math.cos(r(b.lat)) * Math.sin(r(b.lng - a.lng) / 2) ** 2;
  return 6371 * 2 * Math.atan2(Math.sqrt(h), Math.sqrt(1 - h)) * 1.3;
}

const round = (value: number) => Math.round(value * 10) / 10;
const minutes = (distance: number) => Math.round(distance / 55 * 60 + (distance > 0.5 ? 5 : 0));
const name = (id: number | null) => TECHNICIANS.find((t) => t.id === id)?.name ?? null;

export function mapRequest(db: DemoDb, method: string, path: string, query: URLSearchParams, body: unknown, fail: Fail): { handled: boolean; result?: unknown } {
  if (!path.startsWith("/map/")) return { handled: false };
  const open = db.projects.filter((p) => p.status !== "COMPLETED" && p.status !== "CANCELLED");
  if (path === "/map/config") return { handled: true, result: { tileUrl: "https://tile.openstreetmap.org/{z}/{x}/{y}.png", attribution: "© OpenStreetMap -tekijät", geocoding: true } };
  if (path === "/map/pins") {
    const day = query.get("day");
    const tech = query.get("technicianId") ? Number(query.get("technicianId")) : null;
    const status = query.get("status");
    const pins = [];
    const missing = [];
    for (const p of open) {
      if (day && p.scheduledStart?.slice(0, 10) !== day) continue;
      if (tech && p.technicianId !== tech) continue;
      if (status && p.status !== status) continue;
      const point = where(db, p);
      if (!point) { missing.push({ id: p.id, kind: "JOB", title: `${p.code} ${p.name}`, address: null, reason: "Osoite puuttuu" }); continue; }
      pins.push({ kind: "JOB", id: p.id, code: p.code, title: p.name, subtitle: p.clientName, address: p.siteAddress, latitude: point.lat, longitude: point.lng,
        status: p.status, visitStatus: p.visitStatus ?? null, technicianId: p.technicianId, technicianName: name(p.technicianId), scheduledStart: p.scheduledStart, manual: false });
    }
    if (query.get("customers") === "true") {
      for (const c of db.customers) {
        if (!c.address) continue;
        const point = spot(c.address);
        pins.push({ kind: "CUSTOMER", id: c.id, code: null, title: c.name, subtitle: c.type, address: c.address, latitude: point.lat, longitude: point.lng,
          status: null, visitStatus: null, technicianId: null, technicianName: null, scheduledStart: null, manual: false });
      }
    }
    return { handled: true, result: { pins, missing } };
  }
  const moved = path.match(/^\/map\/(job|customer)\/(\d+)\/location$/);
  if (method === "PUT" && moved) {
    const input = body as { latitude: number; longitude: number };
    const store = ((db as DemoDb & { mapPins?: Record<string, { lat: number; lng: number }> }).mapPins ??= {});
    store[`${moved[1].toUpperCase()}-${moved[2]}`] = { lat: input.latitude, lng: input.longitude };
    return { handled: true, result: undefined };
  }
  if (path === "/map/route") {
    const tech = Number(query.get("technicianId"));
    const day = query.get("day") ?? "";
    const visits = db.projects.filter((p) => p.technicianId === tech && p.scheduledStart?.slice(0, 10) === day)
      .sort((a, b) => (a.scheduledStart ?? "").localeCompare(b.scheduledStart ?? ""));
    let previous: { lat: number; lng: number } | null = null;
    let total = 0;
    let drive = 0;
    const stops = visits.map((p, index) => {
      const point = where(db, p);
      let leg: number | null = null;
      if (previous && point) { leg = round(km(previous, point)); total += leg; drive += minutes(leg); }
      if (point) previous = point;
      return { order: index + 1, projectId: p.id, code: p.code, title: p.name, address: p.siteAddress, latitude: point?.lat ?? null, longitude: point?.lng ?? null,
        scheduledStart: p.scheduledStart, scheduledEnd: p.scheduledEnd, kmFromPrevious: leg, minutesFromPrevious: leg == null ? null : minutes(leg) };
    });
    return { handled: true, result: { technicianId: tech, technicianName: name(tech) ?? "", date: day, stops, totalKm: round(total), totalDriveMinutes: drive, suggestedOrder: [], suggestedKm: null } };
  }
  if (path === "/map/nearest") {
    const job = db.projects.find((p) => p.id === Number(query.get("projectId"))) ?? fail("Työtä ei löydy.", 404);
    const day = query.get("day") ?? "";
    const target = where(db, job);
    const result = TECHNICIANS.map((t) => {
      const visits = db.projects.filter((p) => p.technicianId === t.id && p.scheduledStart?.slice(0, 10) === day && p.id !== job.id);
      let best: number | null = null;
      let bestName: string | null = null;
      for (const v of visits) {
        const point = where(db, v);
        if (!point || !target) continue;
        const d = km(point, target);
        if (best == null || d < best) { best = d; bestName = `${v.code} ${v.name}`; }
      }
      const hours = visits.reduce((sum, v) => sum + (v.scheduledEnd && v.scheduledStart ? (Date.parse(v.scheduledEnd) - Date.parse(v.scheduledStart)) / 3600000 : 0), 0);
      return { technicianId: t.id, name: t.name, visitsThatDay: visits.length, scheduledHours: round(hours), kmToNearestVisit: best == null ? null : round(best), nearestVisit: bestName };
    }).sort((a, b) => (a.kmToNearestVisit ?? 1e9) - (b.kmToNearestVisit ?? 1e9) || a.scheduledHours - b.scheduledHours);
    return { handled: true, result };
  }
  return { handled: false };
}
