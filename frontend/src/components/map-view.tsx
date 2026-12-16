"use client";

import "leaflet/dist/leaflet.css";
import { useEffect, useMemo, useRef, useState } from "react";
import type * as Leaflet from "leaflet";
import { Crosshair, Download, MapPin, Route as RouteIcon, SquareDashed, Users } from "lucide-react";
import { request } from "@/lib/api";
import { usePlan } from "@/lib/plan";
import type { Technician } from "@/lib/schedule";
import { useData } from "@/lib/use-data";
import { PlanNotice } from "./plan-notice";
import { StateMessage } from "./ui";

/**
 * Työt > Kartta: open jobs (and customers) as pins coloured by status, a technician's day as a
 * route with estimated drive times, the nearest technicians for a job, area selection with a CSV,
 * and moving a pin whose address was found in the wrong place. Next to the map, every pin is also
 * in a list, so everything works without the map too.
 */

type Config = { tileUrl: string; attribution: string; geocoding: boolean };
type Pin = { kind: "JOB" | "CUSTOMER"; id: number; code: string | null; title: string; subtitle: string | null; address: string | null; latitude: number;
  longitude: number; status: string | null; visitStatus: string | null; technicianId: number | null; technicianName: string | null; scheduledStart: string | null; manual: boolean };
type Missing = { id: number; kind: string; title: string; address: string | null; reason: string };
type Pins = { pins: Pin[]; missing: Missing[] };
type Stop = { order: number; projectId: number; code: string; title: string; address: string | null; latitude: number | null; longitude: number | null;
  scheduledStart: string; scheduledEnd: string | null; kmFromPrevious: number | null; minutesFromPrevious: number | null };
type Route = { technicianId: number; technicianName: string; date: string; stops: Stop[]; totalKm: number; totalDriveMinutes: number; suggestedOrder: number[]; suggestedKm: number | null };
type Candidate = { technicianId: number; name: string; visitsThatDay: number; scheduledHours: number; kmToNearestVisit: number | null; nearestVisit: string | null };

const STATUS_COLOR: Record<string, string> = { LEAD: "#7a8794", PLANNING: "#2f6fb3", ACTIVE: "#127a52", ON_HOLD: "#9a5b00" };
const STATUS_LABEL: Record<string, string> = { LEAD: "Liidi", PLANNING: "Suunnittelu", ACTIVE: "Aktiivinen", ON_HOLD: "Odottaa" };

function time(iso: string | null) {
  return iso ? new Date(iso).toLocaleTimeString("fi-FI", { hour: "2-digit", minute: "2-digit" }) : "";
}

export function MapView({ onOpenJob }: { onOpenJob: (id: number) => void }) {
  const { has } = usePlan();
  const allowed = has("MAP");
  const today = new Date().toISOString().slice(0, 10);
  const [day, setDay] = useState(today);
  const [onlyDay, setOnlyDay] = useState(false);
  const [technicianId, setTechnicianId] = useState<number | null>(null);
  const [status, setStatus] = useState("");
  const [showCustomers, setShowCustomers] = useState(false);
  const [selected, setSelected] = useState<Pin | null>(null);
  const [mode, setMode] = useState<"view" | "area" | "move">("view");
  const [corner, setCorner] = useState<[number, number] | null>(null);
  const [area, setArea] = useState<[[number, number], [number, number]] | null>(null);
  const [nearest, setNearest] = useState<Candidate[] | null>(null);
  const [message, setMessage] = useState("");
  const [ready, setReady] = useState(false);
  const config = useData<Config>(allowed ? "/map/config" : null);
  const technicians = useData<Technician[]>(allowed ? "/technicians" : null);
  const query = new URLSearchParams();
  if (onlyDay) query.set("day", day);
  if (technicianId) query.set("technicianId", String(technicianId));
  if (status) query.set("status", status);
  if (showCustomers) query.set("customers", "true");
  const pins = useData<Pins>(allowed ? `/map/pins?${query}` : null);
  const route = useData<Route>(allowed && technicianId ? `/map/route?technicianId=${technicianId}&day=${day}` : null);

  const container = useRef<HTMLDivElement | null>(null);
  const map = useRef<Leaflet.Map | null>(null);
  const layer = useRef<Leaflet.LayerGroup | null>(null);
  const leaflet = useRef<typeof Leaflet | null>(null);
  const modeRef = useRef(mode);
  modeRef.current = mode;

  // Create the map once the tile settings are known.
  useEffect(() => {
    if (!config.data || !container.current || map.current) return;
    let cancelled = false;
    void import("leaflet").then((L) => {
      if (cancelled || !container.current) return;
      leaflet.current = L;
      const m = L.map(container.current, { zoomControl: true }).setView([62.5, 25.5], 6);
      L.tileLayer(config.data!.tileUrl, { attribution: config.data!.attribution, maxZoom: 19 }).addTo(m);
      layer.current = L.layerGroup().addTo(m);
      m.on("click", (event: Leaflet.LeafletMouseEvent) => mapClick.current(event.latlng.lat, event.latlng.lng));
      map.current = m;
      setReady(true);
      setTimeout(() => m.invalidateSize(), 50);
    });
    return () => { cancelled = true; };
  }, [config.data]);

  useEffect(() => () => { map.current?.remove(); map.current = null; }, []);

  const mapClick = useRef<(lat: number, lng: number) => void>(() => {});
  mapClick.current = (lat, lng) => {
    if (modeRef.current === "area") {
      if (!corner) { setCorner([lat, lng]); setMessage("Valitse alueen toinen kulma."); return; }
      setArea([corner, [lat, lng]]);
      setCorner(null);
      setMode("view");
      setMessage("");
    } else if (modeRef.current === "move" && selected) {
      void request("PUT", `/map/${selected.kind.toLowerCase()}/${selected.id}/location`, { latitude: lat, longitude: lng })
        .then(() => { setMessage(`${selected.title}: sijainti tallennettu.`); setMode("view"); void pins.reload(); void route.reload(); },
          (failure) => setMessage(failure instanceof Error ? failure.message : "Sijaintia ei voitu tallentaa"));
    }
  };

  const inArea = useMemo(() => {
    if (!area || !pins.data) return [];
    const [a, b] = area;
    const [south, north] = [Math.min(a[0], b[0]), Math.max(a[0], b[0])];
    const [west, east] = [Math.min(a[1], b[1]), Math.max(a[1], b[1])];
    return pins.data.pins.filter((p) => p.latitude >= south && p.latitude <= north && p.longitude >= west && p.longitude <= east);
  }, [area, pins.data]);

  // Draw pins, the route and the selected area.
  useEffect(() => {
    const L = leaflet.current;
    const group = layer.current;
    if (!L || !group || !map.current) return;
    group.clearLayers();
    const bounds: [number, number][] = [];
    for (const pin of pins.data?.pins ?? []) {
      const color = pin.kind === "CUSTOMER" ? "#5f6b77" : STATUS_COLOR[pin.status ?? ""] ?? "#2f6fb3";
      const marker = L.circleMarker([pin.latitude, pin.longitude], {
        radius: pin.kind === "CUSTOMER" ? 6 : 9, color: "#ffffff", weight: 2, fillColor: color, fillOpacity: selected?.id === pin.id && selected.kind === pin.kind ? 1 : 0.85,
      });
      marker.bindTooltip(`${pin.code ? `${pin.code} ` : ""}${pin.title}`);
      marker.on("click", () => { setSelected(pin); setNearest(null); });
      marker.addTo(group);
      bounds.push([pin.latitude, pin.longitude]);
    }
    const stops = (route.data?.stops ?? []).filter((s) => s.latitude != null && s.longitude != null);
    if (stops.length > 1) L.polyline(stops.map((s) => [s.latitude!, s.longitude!] as [number, number]), { color: "#000053", weight: 4, opacity: 0.8 }).addTo(group);
    for (const stop of stops) {
      L.marker([stop.latitude!, stop.longitude!], { icon: L.divIcon({ className: "route-number", html: `<span>${stop.order}</span>`, iconSize: [26, 26] }), keyboard: false })
        .addTo(group);
    }
    if (area) L.rectangle(area, { color: "#2f6fb3", weight: 2, fillOpacity: 0.08 }).addTo(group);
    if (bounds.length > 0 && !selected) map.current.fitBounds(bounds, { padding: [30, 30], maxZoom: 13 });
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [pins.data, route.data, area, selected?.id, ready]);

  async function findNearest(pin: Pin) {
    setMessage("");
    try {
      setNearest(await request<Candidate[]>("GET", `/map/nearest?projectId=${pin.id}&day=${day}`));
    } catch (failure) {
      setMessage(failure instanceof Error ? failure.message : "Haku epäonnistui");
    }
  }

  function downloadArea() {
    const rows = [["Tyyppi", "Koodi", "Nimi", "Asiakas", "Osoite", "Tila", "Asentaja"],
      ...inArea.map((p) => [p.kind === "JOB" ? "Työ" : "Asiakas", p.code ?? "", p.title, p.subtitle ?? "", p.address ?? "", STATUS_LABEL[p.status ?? ""] ?? "", p.technicianName ?? ""])];
    const safe = (cell: string) => `"${(/^[=+\-@]/.test(cell) ? `'${cell}` : cell).replace(/"/g, '""')}"`;
    const blob = new Blob(["﻿" + rows.map((r) => r.map(safe).join(";")).join("\r\n")], { type: "text/csv;charset=utf-8" });
    const link = document.createElement("a");
    link.href = URL.createObjectURL(blob);
    link.download = "kartan-alue.csv";
    link.click();
  }

  if (!allowed) {
    return (
      <div className="page-content"><div className="module-heading"><div><p className="eyebrow">Työt</p><h1>Kartta</h1></div></div><PlanNotice feature="MAP" /></div>
    );
  }

  const list = pins.data?.pins ?? [];
  return (
    <div className="page-content map-page">
      <div className="module-heading">
        <div>
          <p className="eyebrow">Työt</p>
          <h1>Kartta</h1>
          <p className="subheading">Avoimet työt kartalla. Valitse asentaja nähdäksesi päivän reitin, tai valitse työ ja katso, kuka on lähimpänä.</p>
        </div>
      </div>
      <div className="map-toolbar" role="group" aria-label="Kartan valinnat">
        <div className="map-field"><label htmlFor="map-day">Päivä</label><input id="map-day" type="date" value={day} onChange={(event) => setDay(event.target.value)} /></div>
        <label className="check-label"><input type="checkbox" checked={onlyDay} onChange={(event) => setOnlyDay(event.target.checked)} /> Vain päivän käynnit</label>
        <div className="map-field"><label htmlFor="map-tech">Asentaja</label>
          <select id="map-tech" value={technicianId ?? ""} onChange={(event) => setTechnicianId(event.target.value ? Number(event.target.value) : null)}>
            <option value="">Kaikki</option>
            {(technicians.data ?? []).map((t) => <option key={t.id} value={t.id}>{t.name}</option>)}
          </select>
        </div>
        <div className="map-field"><label htmlFor="map-status">Tila</label>
          <select id="map-status" value={status} onChange={(event) => setStatus(event.target.value)}>
            <option value="">Kaikki avoimet</option>
            {Object.entries(STATUS_LABEL).map(([key, label]) => <option key={key} value={key}>{label}</option>)}
          </select>
        </div>
        <label className="check-label"><input type="checkbox" checked={showCustomers} onChange={(event) => setShowCustomers(event.target.checked)} /> Asiakkaat</label>
        <button type="button" className={mode === "area" ? "ghost-button active" : "ghost-button"} aria-pressed={mode === "area"}
          onClick={() => { setMode(mode === "area" ? "view" : "area"); setCorner(null); setMessage(mode === "area" ? "" : "Napauta kartalta alueen ensimmäinen kulma."); }}>
          <SquareDashed size={16} aria-hidden="true" /> Valitse alue
        </button>
      </div>
      {message && <p className="hint" role="status">{message}</p>}
      <StateMessage loading={(pins.loading && !pins.data) || (config.loading && !config.data)} error={pins.error || config.error} onRetry={() => void pins.reload()} />
      <div className="map-layout">
        <div ref={container} className="map-canvas" role="application" aria-label="Kartta. Samat kohteet ovat myös luettelossa kartan vieressä." />
        <aside className="map-side">
          {selected && (
            <section className="panel map-selected" aria-labelledby="map-selected">
              <h2 id="map-selected"><MapPin size={16} aria-hidden="true" /> {selected.code ? `${selected.code} ` : ""}{selected.title}</h2>
              <p>{selected.subtitle}{selected.address ? ` · ${selected.address}` : ""}</p>
              {selected.kind === "JOB" && <p className="hint">{STATUS_LABEL[selected.status ?? ""] ?? ""}{selected.technicianName ? ` · ${selected.technicianName}` : ""}{selected.scheduledStart ? ` · ${new Date(selected.scheduledStart).toLocaleString("fi-FI", { day: "numeric", month: "numeric", hour: "2-digit", minute: "2-digit" })}` : ""}</p>}
              <div className="hub-actions">
                {selected.kind === "JOB" && <button type="button" className="primary-button" onClick={() => onOpenJob(selected.id)}>Avaa työ</button>}
                {selected.kind === "JOB" && <button type="button" className="ghost-button" onClick={() => void findNearest(selected)}><Users size={15} aria-hidden="true" /> Lähin asentaja</button>}
                <a className="ghost-button" href={`https://www.google.com/maps/dir/?api=1&destination=${selected.latitude},${selected.longitude}`} target="_blank" rel="noreferrer">Navigoi</a>
                <button type="button" className={mode === "move" ? "ghost-button active" : "ghost-button"} aria-pressed={mode === "move"}
                  onClick={() => { setMode(mode === "move" ? "view" : "move"); setMessage(mode === "move" ? "" : "Napauta kartalta oikea paikka."); }}>
                  <Crosshair size={15} aria-hidden="true" /> Korjaa sijainti
                </button>
              </div>
              {nearest && (
                <ol className="map-list">
                  {nearest.length === 0 && <li>Ei asentajia.</li>}
                  {nearest.map((c) => (
                    <li key={c.technicianId}><b>{c.name}</b>
                      <small>{c.kmToNearestVisit != null ? `${c.kmToNearestVisit} km lähimmästä käynnistä (${c.nearestVisit})` : "ei käyntejä lähellä"} · {c.visitsThatDay} käyntiä, {c.scheduledHours} h</small>
                    </li>
                  ))}
                </ol>
              )}
            </section>
          )}
          {route.data && (
            <section className="panel" aria-labelledby="map-route">
              <h2 id="map-route"><RouteIcon size={16} aria-hidden="true" /> {route.data.technicianName}, {new Date(`${route.data.date}T12:00:00`).toLocaleDateString("fi-FI")}</h2>
              {route.data.stops.length === 0 ? <p className="hint">Ei käyntejä tänä päivänä.</p> : (
                <>
                  <p>{route.data.stops.length} käyntiä · ajoa noin {route.data.totalKm} km, {route.data.totalDriveMinutes} min</p>
                  <ol className="map-list">
                    {route.data.stops.map((stop) => (
                      <li key={stop.projectId}>
                        <button type="button" className="link-button" onClick={() => onOpenJob(stop.projectId)}>{time(stop.scheduledStart)} {stop.code} {stop.title}</button>
                        <small>{stop.address ?? "Ei osoitetta"}{stop.kmFromPrevious != null ? ` · ${stop.kmFromPrevious} km, noin ${stop.minutesFromPrevious} min edellisestä` : ""}</small>
                      </li>
                    ))}
                  </ol>
                  {route.data.suggestedOrder.length > 0 && (
                    <p className="ai-notice" role="note">Lyhyempi järjestys: {route.data.suggestedOrder.map((id) => route.data!.stops.find((s) => s.projectId === id)?.code).join(" → ")} (noin {route.data.suggestedKm} km). Vaihda ajat Aikataulussa.</p>
                  )}
                  <p className="hint">Ajoajat ovat arvioita linnuntien ja keskinopeuden perusteella.</p>
                </>
              )}
            </section>
          )}
          {area && (
            <section className="panel" aria-labelledby="map-area">
              <h2 id="map-area">Valittu alue: {inArea.length} kohdetta</h2>
              <ul className="map-list">{inArea.slice(0, 50).map((p) => <li key={`${p.kind}-${p.id}`}>{p.code ? `${p.code} ` : ""}{p.title}<small>{p.address}</small></li>)}</ul>
              <div className="hub-actions">
                <button type="button" className="ghost-button" disabled={inArea.length === 0} onClick={downloadArea}><Download size={15} aria-hidden="true" /> Lataa CSV</button>
                <button type="button" className="ghost-button" onClick={() => setArea(null)}>Tyhjennä</button>
              </div>
            </section>
          )}
          <section className="panel" aria-labelledby="map-all">
            <h2 id="map-all">Kartalla {list.length}</h2>
            <ul className="map-list">
              {list.slice(0, 200).map((p) => (
                <li key={`${p.kind}-${p.id}`}>
                  <button type="button" className="link-button" onClick={() => { setSelected(p); setNearest(null); map.current?.setView([p.latitude, p.longitude], 14); }}>
                    <span className="map-dot" style={{ background: p.kind === "CUSTOMER" ? "#5f6b77" : STATUS_COLOR[p.status ?? ""] ?? "#2f6fb3" }} aria-hidden="true" />
                    {p.code ? `${p.code} ` : ""}{p.title}
                  </button>
                  <small>{p.kind === "JOB" ? `${STATUS_LABEL[p.status ?? ""] ?? ""}${p.technicianName ? ` · ${p.technicianName}` : ""}` : "Asiakas"}</small>
                </li>
              ))}
            </ul>
            {(pins.data?.missing.length ?? 0) > 0 && (
              <details className="map-missing">
                <summary>Ilman sijaintia {pins.data!.missing.length}</summary>
                <ul className="map-list">{pins.data!.missing.slice(0, 100).map((m) => <li key={`${m.kind}-${m.id}`}>{m.title}<small>{m.address ?? ""} · {m.reason}</small></li>)}</ul>
              </details>
            )}
            {config.data && !config.data.geocoding && <p className="hint">Osoitteiden haku kartalle ei ole käytössä palvelimella.</p>}
          </section>
        </aside>
      </div>
    </div>
  );
}
