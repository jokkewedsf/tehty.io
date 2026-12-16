"use client";

import { useState } from "react";
import { ArrowRightLeft, ClipboardList, MapPin, PackagePlus, Plus, Trash2 } from "lucide-react";
import { request } from "@/lib/api";
import { useData } from "@/lib/use-data";
import type { StockItem, StockLocation, StockMovement } from "@/lib/types";
import { Editor, Field, StateMessage } from "./ui";

const KIND: Record<string, string> = { IN: "Vastaanotto", OUT: "Työlle", MOVE: "Siirto", COUNT: "Inventaario" };
const num = (value: number) => value.toLocaleString("fi-FI", { maximumFractionDigits: 2 });
const LAST_KEY = "kentta-stock-location";

/** "Mistä otettu": the place a job's material came from (a van), remembered on this device. */
export function StockLocationSelect() {
  const locations = useData<StockLocation[]>("/stock/locations");
  const active = (locations.data ?? []).filter((l) => l.active);
  if (active.length === 0) return null;
  const last = typeof window === "undefined" ? "" : window.localStorage.getItem(LAST_KEY) ?? "";
  return (
    <Field label="Mistä otettu">
      <select name="locationId" defaultValue={active.some((l) => String(l.id) === last) ? last : ""}
        onChange={(event) => window.localStorage.setItem(LAST_KEY, event.target.value)}>
        <option value="">Ei varastopaikkaa</option>
        {active.map((l) => <option key={l.id} value={l.id}>{l.name}</option>)}
      </select>
    </Field>
  );
}

/** Varasto: stock by location, goods in, moving to a van, counting and the log. */
export function StockView({ isOffice, search }: { isOffice: boolean; search: string }) {
  const items = useData<StockItem[]>("/stock");
  const locations = useData<StockLocation[]>("/stock/locations");
  const [selected, setSelected] = useState<number | null>(null);
  const movements = useData<StockMovement[]>(selected ? `/stock/movements?materialId=${selected}` : "/stock/movements");
  const [dialog, setDialog] = useState<"receive" | "move" | "count" | "locations" | null>(null);
  const [countAt, setCountAt] = useState<string>("");
  const [onlyLow, setOnlyLow] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const places = (locations.data ?? []).filter((l) => l.active);
  const rows = (items.data ?? []).filter((i) => (!onlyLow || i.low) && `${i.name} ${i.sku}`.toLowerCase().includes(search.toLowerCase()));
  const lowCount = (items.data ?? []).filter((i) => i.low).length;
  const at = (item: StockItem, id: number) => item.places.find((p) => p.locationId === id)?.quantity ?? 0;
  const run = async (work: () => Promise<unknown>, message: string) => {
    setBusy(true);
    setError("");
    try {
      await work();
      await Promise.all([items.reload(), movements.reload(), locations.reload()]);
      setNotice(message);
      if (dialog !== "locations") setDialog(null);
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Toiminto epäonnistui");
    } finally {
      setBusy(false);
    }
  };
  const form = (event: React.FormEvent<HTMLFormElement>) => { event.preventDefault(); return new FormData(event.currentTarget); };
  const id = (data: FormData, name: string) => (data.get(name) ? Number(data.get(name)) : null);
  const qty = (data: FormData, name: string) => Number(String(data.get(name) ?? "").replace(",", "."));
  const materialOptions = (items.data ?? []).map((i) => <option key={i.materialId} value={i.materialId}>{i.name}{i.sku ? ` (${i.sku})` : ""}</option>);
  const placeOptions = places.map((l) => <option key={l.id} value={l.id}>{l.name}</option>);

  return (
    <div className="page-content module-page">
      <div className="module-heading">
        <div><p className="eyebrow">Materiaalit</p><h1>Varasto</h1>
          <p className="subheading">Saldot varastopaikoittain, kuten päävarasto ja pakettiautot. Työlle kirjattu materiaali vähentää saldoa siitä paikasta, josta se otettiin.</p></div>
        <div className="heading-actions">
          {isOffice && <button className="ghost-button" type="button" onClick={() => { setError(""); setDialog("locations"); }}><MapPin size={16} aria-hidden="true" /> Varastopaikat</button>}
          {isOffice && <button className="ghost-button" type="button" disabled={!items.data?.length} onClick={() => { setError(""); setCountAt(places[0] ? String(places[0].id) : ""); setDialog("count"); }}><ClipboardList size={16} aria-hidden="true" /> Inventaario</button>}
          <button className="ghost-button" type="button" disabled={places.length === 0} onClick={() => { setError(""); setDialog("move"); }}><ArrowRightLeft size={16} aria-hidden="true" /> Siirrä</button>
          {isOffice && <button className="primary-button" type="button" disabled={!items.data?.length} onClick={() => { setError(""); setDialog("receive"); }}><PackagePlus size={16} aria-hidden="true" /> Vastaanota</button>}
        </div>
      </div>
      {notice && <p className="form-success" role="status">{notice}</p>}
      {error && !dialog && <p className="form-error" role="alert">{error}</p>}
      <StateMessage loading={items.loading && !items.data} error={items.error} onRetry={() => void items.reload()} />
      {places.length === 0 && items.data && <p className="hint">Lisää varastopaikat (esim. Päävarasto ja Pakettiauto), niin näet saldot paikoittain ja asentajat voivat kirjata, mistä materiaali otettiin.</p>}
      <div className="invoice-filters">
        <button className={!onlyLow ? "active" : ""} type="button" onClick={() => setOnlyLow(false)}>Kaikki</button>
        <button className={onlyLow ? "active" : ""} type="button" onClick={() => setOnlyLow(true)}>Tilattavat {lowCount > 0 ? `· ${lowCount}` : ""}</button>
      </div>
      <div className="split stock-split">
        <section className="panel stock-table-panel">
          <table className="stock-table">
            <thead><tr><th scope="col">Materiaali</th><th scope="col">Yhteensä</th>{places.map((l) => <th scope="col" key={l.id}>{l.name}</th>)}{places.length > 0 && <th scope="col">Sijoittamaton</th>}</tr></thead>
            <tbody>
              {rows.map((i) => (
                <tr key={i.materialId} className={selected === i.materialId ? "is-selected" : ""}>
                  <td><button type="button" className="link-button" onClick={() => setSelected(selected === i.materialId ? null : i.materialId)}>{i.name}</button><small>{i.sku}</small></td>
                  <td className={i.low ? "stock-low" : ""}><b>{num(i.total)}</b>{i.low && <small>Tilaa (raja {num(i.reorderPoint ?? 0)})</small>}</td>
                  {places.map((l) => <td key={l.id}>{at(i, l.id) ? num(at(i, l.id)) : "–"}</td>)}
                  {places.length > 0 && <td>{i.unlocated ? num(i.unlocated) : "–"}</td>}
                </tr>
              ))}
            </tbody>
          </table>
          {items.data && rows.length === 0 && <p className="empty-state">{onlyLow ? "Mitään ei tarvitse tilata." : "Ei materiaaleja. Lisää ne kohdassa Asetukset > Materiaalit."}</p>}
        </section>
        <aside className="panel">
          <h2>{selected ? `Tapahtumat: ${(items.data ?? []).find((i) => i.materialId === selected)?.name ?? ""}` : "Viimeisimmät tapahtumat"}</h2>
          <ul className="plain-list stock-log">
            {(movements.data ?? []).slice(0, 40).map((m) => (
              <li key={m.id}>
                <span className={`stock-qty ${m.quantity < 0 ? "minus" : "plus"}`}>{m.quantity > 0 ? "+" : ""}{num(m.quantity)}</span>
                <div><b>{KIND[m.kind]}{!selected ? ` · ${m.materialName}` : ""}</b>
                  <small>{[m.locationName ?? (m.kind === "MOVE" ? null : "ei paikkaa"), m.projectCode, m.note, m.createdByName, new Date(m.createdAt).toLocaleDateString("fi-FI")].filter(Boolean).join(" · ")}</small></div>
              </li>
            ))}
          </ul>
          {movements.data?.length === 0 && <p className="hint">Ei tapahtumia vielä.</p>}
        </aside>
      </div>

      {dialog === "receive" && (
        <Editor title="Vastaanota tavaraa" kicker="Varasto" onClose={() => setDialog(null)} saving={busy} error={error} submitLabel="Vastaanota" onSubmit={(event) => {
          const data = form(event);
          void run(() => request("POST", "/stock/receive", { materialId: id(data, "materialId"), locationId: id(data, "locationId"), quantity: qty(data, "quantity"), note: data.get("note") }), "Vastaanotto kirjattu.");
        }}>
          <Field label="Materiaali"><select name="materialId" required>{materialOptions}</select></Field>
          <div className="form-row">
            <Field label="Määrä"><input name="quantity" inputMode="decimal" required /></Field>
            <Field label="Varastopaikka"><select name="locationId" defaultValue={places[0]?.id ?? ""}><option value="">Ei paikkaa</option>{placeOptions}</select></Field>
          </div>
          <Field label="Huomio (valinnainen)"><input name="note" maxLength={300} placeholder="esim. toimittaja ja lähetteen numero" /></Field>
        </Editor>
      )}
      {dialog === "move" && (
        <Editor title="Siirrä tavaraa" kicker="Varasto" onClose={() => setDialog(null)} saving={busy} error={error} submitLabel="Siirrä" onSubmit={(event) => {
          const data = form(event);
          void run(() => request("POST", "/stock/move", { materialId: id(data, "materialId"), fromLocationId: id(data, "from"), toLocationId: id(data, "to"), quantity: qty(data, "quantity") }), "Siirto kirjattu.");
        }}>
          <Field label="Materiaali"><select name="materialId" required defaultValue={selected ?? undefined}>{materialOptions}</select></Field>
          <div className="form-row">
            <Field label="Mistä"><select name="from" defaultValue={places[0]?.id ?? ""}><option value="">Sijoittamaton</option>{placeOptions}</select></Field>
            <Field label="Mihin"><select name="to" required defaultValue={places[1]?.id ?? places[0]?.id}>{placeOptions}</select></Field>
          </div>
          <Field label="Määrä"><input name="quantity" inputMode="decimal" required /></Field>
        </Editor>
      )}
      {dialog === "count" && (
        <Editor title="Inventaario" kicker="Varasto" onClose={() => setDialog(null)} saving={busy} error={error} submitLabel="Tallenna lasketut" onSubmit={(event) => {
          const data = form(event);
          const location = countAt ? Number(countAt) : null;
          const lines = (items.data ?? []).map((i) => ({ materialId: i.materialId, raw: String(data.get(`count-${i.materialId}`) ?? "").trim() }))
            .filter((l) => l.raw !== "").map((l) => ({ materialId: l.materialId, quantity: Number(l.raw.replace(",", ".")) }));
          void run(() => request("POST", "/stock/count", { locationId: location, lines, note: data.get("note") }), `Inventaario tallennettu (${lines.length} riviä).`);
        }}>
          <Field label="Laskettava paikka">
            <select value={countAt} onChange={(event) => setCountAt(event.target.value)}><option value="">Sijoittamaton saldo</option>{placeOptions}</select>
          </Field>
          <p className="hint">Kirjoita laskettu määrä niille riveille, jotka laskit. Tyhjät rivit jäävät ennalleen; ero kirjataan inventaarioeroksi.</p>
          <div className="count-list" key={countAt}>
            {(items.data ?? []).map((i) => {
              const now = countAt ? at(i, Number(countAt)) : i.unlocated;
              return <label key={i.materialId} className="count-row"><span>{i.name}<small>järjestelmässä {num(now)}</small></span>
                <input name={`count-${i.materialId}`} inputMode="decimal" placeholder={num(now)} aria-label={`${i.name}, laskettu määrä`} /></label>;
            })}
          </div>
          <Field label="Huomio (valinnainen)"><input name="note" maxLength={300} placeholder="esim. vuodenvaihteen inventaario" /></Field>
        </Editor>
      )}
      {dialog === "locations" && (
        <Editor title="Varastopaikat" kicker="Varasto" onClose={() => setDialog(null)} saving={busy} error={error} submitLabel="Lisää paikka" onSubmit={(event) => {
          const data = form(event);
          const target = event.currentTarget;
          void run(() => request("POST", "/stock/locations", { name: data.get("name") }), "Varastopaikka lisätty.").then(() => target.reset());
        }}>
          <ul className="plain-list resource-list">
            {(locations.data ?? []).map((l) => (
              <li key={l.id}><span className="resource-icon"><MapPin size={16} aria-hidden="true" /></span><div><b>{l.name}</b></div>
                <button type="button" className="icon-button" aria-label={`Poista ${l.name}`} disabled={busy}
                  onClick={() => void run(() => request("DELETE", `/stock/locations/${l.id}`), "Varastopaikka poistettu.")}><Trash2 size={15} /></button></li>
            ))}
          </ul>
          <Field label="Uusi varastopaikka"><input name="name" required maxLength={80} placeholder="esim. Pakettiauto KTA-412" /></Field>
          <p className="hint"><Plus size={13} aria-hidden="true" /> Jokaiselle autolle oma paikka, niin asentaja näkee, mitä autossa on.</p>
        </Editor>
      )}
    </div>
  );
}
