"use client";

import { useState } from "react";
import { Download, FileSpreadsheet, RotateCcw, Upload } from "lucide-react";
import { fileBlobUrl, request, upload } from "@/lib/api";
import { useData } from "@/lib/use-data";
import { AiButton, decideAi, useAi, type AiDraft } from "./ai";
import { StateMessage } from "./ui";

/**
 * Asetukset > Tuonti: customers and price lists from CSV or Excel in four steps. The file stays in
 * the browser and is sent again with each step, so nothing is saved before "Tuo".
 */

type Kind = "customers" | "materials";
type FieldInfo = { key: string; label: string; required: boolean };
type SavedMapping = { id: number; name: string; columns: Record<string, number>; matchesFile: boolean };
type Analysis = { fileName: string; kind: string; headers: string[]; sample: string[][]; rowCount: number; suggested: Record<string, number>;
  suggestedFrom: string; fields: FieldInfo[]; saved: SavedMapping[] };
type RowResult = { line: number; action: "CREATE" | "UPDATE" | "UNCHANGED" | "DUPLICATE" | "ERROR"; messages: string[]; values: Record<string, unknown>;
  existingId: number | null; existingName: string | null; changedFields: string[] };
type Preview = { total: number; create: number; update: number; unchanged: number; duplicate: number; error: number; rows: RowResult[] };
type Batch = { id: number; kind: string; fileName: string | null; status: "IMPORTED" | "ROLLED_BACK"; created: number; updated: number; skipped: number;
  errors: number; createdByName: string | null; createdAt: string; rolledBackAt: string | null; rolledBackByName: string | null; rollbackNote: string | null };

const KINDS: { id: Kind; label: string; hint: string; template: string }[] = [
  { id: "customers", label: "Asiakkaat", hint: "Nimi, Y-tunnus, yhteystiedot ja osoite. Olemassa olevat asiakkaat tunnistetaan Y-tunnuksesta tai nimestä.", template: "asiakkaat-pohja.csv" },
  { id: "materials", label: "Hinnasto ja materiaalit", hint: "Tukun hinnasto tai oma tuoterekisteri. Tuotteet tunnistetaan tuotekoodista, joten uusi hinnasto päivittää hinnat.", template: "hinnasto-pohja.csv" },
];

const ACTION: Record<RowResult["action"], { label: string; css: string }> = {
  CREATE: { label: "Uusi", css: "good" }, UPDATE: { label: "Päivitys", css: "warn" }, UNCHANGED: { label: "Ei muutoksia", css: "" },
  DUPLICATE: { label: "Kaksoiskappale", css: "" }, ERROR: { label: "Virhe", css: "bad" },
};

function errorText(failure: unknown, fallback: string) {
  return failure instanceof Error ? failure.message : fallback;
}

export function ImportView() {
  const [kind, setKind] = useState<Kind>("customers");
  const [file, setFile] = useState<File | null>(null);
  const [analysis, setAnalysis] = useState<Analysis | null>(null);
  const [mapping, setMapping] = useState<Record<string, number>>({});
  const [preview, setPreview] = useState<Preview | null>(null);
  const [filter, setFilter] = useState<"ALL" | RowResult["action"]>("ALL");
  const [saveAs, setSaveAs] = useState("");
  const [done, setDone] = useState<Batch | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [aiNote, setAiNote] = useState("");
  const history = useData<Batch[]>("/imports");
  const ai = useAi();

  function reset(next?: Kind) {
    if (next) setKind(next);
    setFile(null); setAnalysis(null); setMapping({}); setPreview(null); setDone(null); setError(""); setSaveAs(""); setAiNote(""); setFilter("ALL");
  }

  async function run<T>(work: () => Promise<T>): Promise<T | null> {
    setBusy(true);
    setError("");
    try {
      return await work();
    } catch (failure) {
      setError(errorText(failure, "Toiminto epäonnistui"));
      return null;
    } finally {
      setBusy(false);
    }
  }

  function form(extra: Record<string, string> = {}) {
    const data = new FormData();
    if (file) data.append("file", file);
    Object.entries(extra).forEach(([key, value]) => data.append(key, value));
    return data;
  }

  async function analyse(picked: File) {
    setFile(picked);
    setPreview(null);
    setDone(null);
    const data = new FormData();
    data.append("file", picked);
    const result = await run(() => upload<Analysis>(`/imports/${kind}/analyse`, data));
    if (result) { setAnalysis(result); setMapping(result.suggested); }
  }

  async function suggestWithAi() {
    if (!analysis) return;
    const data = new FormData();
    data.append("params", JSON.stringify({ kind: kind.toUpperCase(), headers: analysis.headers, sample: analysis.sample.slice(0, 5) }));
    const result = await run(() => upload<AiDraft<{ mapping: unknown; notes: string }>>("/ai/import-mapping", data));
    if (result) {
      setMapping((result.links.mapping ?? {}) as Record<string, number>);
      setAiNote(result.draft.notes || "Tarkista ehdotetut sarakkeet ennen esikatselua.");
      void decideAi(result.runId, "ACCEPTED");
    }
  }

  async function showPreview() {
    const result = await run(() => upload<Preview>(`/imports/${kind}/preview`, form({ mapping: JSON.stringify(mapping) })));
    if (result) { setPreview(result); setFilter(result.error > 0 ? "ERROR" : "ALL"); }
  }

  async function commit() {
    const result = await run(() => upload<Batch>(`/imports/${kind}/commit`, form({ mapping: JSON.stringify(mapping), ...(saveAs.trim() ? { saveAs: saveAs.trim() } : {}) })));
    if (result) { setDone(result); setPreview(null); setAnalysis(null); setFile(null); void history.reload(); }
  }

  async function downloadTemplate() {
    const found = KINDS.find((k) => k.id === kind)!;
    const url = await run(() => fileBlobUrl(`/imports/templates/${kind}`));
    if (!url) return;
    const link = document.createElement("a");
    link.href = url;
    link.download = found.template;
    link.click();
  }

  async function rollback(batch: Batch) {
    if (!window.confirm(`Perutaanko tuonti ${batch.fileName ?? ""}? Päivitetyt tiedot palautetaan ja uudet poistetaan, jos niitä ei ole jo käytetty.`)) return;
    await run(() => request("POST", `/imports/${batch.id}/rollback`));
    void history.reload();
  }

  const mappedColumns = new Set(Object.values(mapping));
  const missing = analysis?.fields.filter((f) => f.required && mapping[f.key] == null) ?? [];
  const rows = preview?.rows.filter((row) => filter === "ALL" || row.action === filter) ?? [];
  const importable = preview ? preview.create + preview.update : 0;

  return (
    <div className="page-content import-page">
      <div className="module-heading">
        <div>
          <p className="eyebrow">Asetukset</p>
          <h1>Tuonti</h1>
          <p className="subheading">Tuo asiakkaat ja hinnastot Excelistä tai CSV-tiedostosta. Näet ennen tuontia, mitä jokaiselle riville tapahtuu, ja tuonnin voi perua.</p>
        </div>
      </div>

      <section className="panel" aria-labelledby="import-step-1">
        <h2 id="import-step-1">1. Mitä tuodaan?</h2>
        <div className="import-kinds" role="radiogroup" aria-label="Tuotava aineisto">
          {KINDS.map((k) => (
            <button key={k.id} type="button" role="radio" aria-checked={kind === k.id} className={kind === k.id ? "template-card active" : "template-card"} onClick={() => reset(k.id)}>
              <b>{k.label}</b><small>{k.hint}</small>
            </button>
          ))}
        </div>
        <div className="hub-actions">
          <label className="primary-button file-pick">
            <Upload size={16} aria-hidden="true" /> {file ? "Vaihda tiedosto" : "Valitse tiedosto"}
            <input type="file" className="sr-only" accept=".csv,.txt,.xlsx,.xls,text/csv,application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
              onChange={(event) => { const picked = event.target.files?.[0]; event.target.value = ""; if (picked) void analyse(picked); }} />
          </label>
          <button type="button" className="ghost-button" onClick={() => void downloadTemplate()}><Download size={16} aria-hidden="true" /> Lataa pohja</button>
        </div>
        <p className="hint">Excel (.xlsx) tai CSV. Ensimmäisellä rivillä sarakkeiden otsikot. Desimaalipilkku, ALV 25,5 % ja suomalaiset puhelinnumerot ja osoitteet käyvät sellaisinaan.</p>
        {file && <p><FileSpreadsheet size={15} aria-hidden="true" /> {file.name}{analysis ? ` · ${analysis.rowCount} riviä` : ""}</p>}
      </section>

      {analysis && (
        <section className="panel" aria-labelledby="import-step-2">
          <div className="hub-card-head">
            <h2 id="import-step-2">2. Sarakkeet</h2>
            {ai.can("IMPORT_MAPPING") && <AiButton label="Ehdota tekoälyllä" disabled={busy} onClick={() => void suggestWithAi()} />}
          </div>
          <p className="hint">
            {analysis.suggestedFrom.startsWith("SAVED:") ? `Sarakkeet valittiin tallennetun järjestyksen "${analysis.suggestedFrom.slice(6)}" mukaan.`
              : "Sarakkeet tunnistettiin otsikoista. Tarkista ja korjaa tarvittaessa."}
          </p>
          {aiNote && <p className="ai-notice" role="note">{aiNote}</p>}
          <table className="platform-table import-mapping">
            <thead><tr><th>Kentän tieto</th><th>Sarake tiedostossa</th><th>Esimerkki</th></tr></thead>
            <tbody>
              {analysis.fields.map((field) => {
                const column = mapping[field.key];
                return (
                  <tr key={field.key}>
                    <td><label htmlFor={`map-${field.key}`}>{field.label}{field.required ? " *" : ""}</label></td>
                    <td>
                      <select id={`map-${field.key}`} value={column ?? ""} onChange={(event) => {
                        const value = event.target.value;
                        setPreview(null);
                        setMapping((current) => {
                          const next = { ...current };
                          if (value === "") delete next[field.key];
                          else {
                            for (const key of Object.keys(next)) if (next[key] === Number(value)) delete next[key];
                            next[field.key] = Number(value);
                          }
                          return next;
                        });
                      }}>
                        <option value="">Ei tuoda</option>
                        {analysis.headers.map((header, index) => (
                          <option key={index} value={index}>{header || `Sarake ${index + 1}`}{mappedColumns.has(index) && column !== index ? " (käytössä)" : ""}</option>
                        ))}
                      </select>
                    </td>
                    <td className="muted">{column != null ? analysis.sample.map((row) => row[column]).filter(Boolean).slice(0, 2).join(" · ") : ""}</td>
                  </tr>
                );
              })}
            </tbody>
          </table>
          {missing.length > 0 && <p className="form-error">Valitse sarake: {missing.map((f) => f.label).join(", ")}.</p>}
          <div className="hub-actions">
            <button type="button" className="primary-button" disabled={busy || missing.length > 0} onClick={() => void showPreview()}>{busy ? "Tarkistetaan…" : "Esikatsele"}</button>
          </div>
        </section>
      )}

      {preview && (
        <section className="panel" aria-labelledby="import-step-3">
          <h2 id="import-step-3">3. Esikatselu</h2>
          <div className="invoice-filters" role="group" aria-label="Näytä rivit">
            {([["ALL", `Kaikki ${preview.total}`], ["CREATE", `Uudet ${preview.create}`], ["UPDATE", `Päivitykset ${preview.update}`],
              ["UNCHANGED", `Ei muutoksia ${preview.unchanged}`], ["DUPLICATE", `Kaksoiskappaleet ${preview.duplicate}`], ["ERROR", `Virheet ${preview.error}`]] as const)
              .map(([id, label]) => <button key={id} type="button" className={filter === id ? "active" : ""} aria-pressed={filter === id} onClick={() => setFilter(id)}>{label}</button>)}
          </div>
          <div className="table-scroll">
            <table className="platform-table">
              <thead><tr><th>Rivi</th><th>Tulos</th><th>Tiedot</th><th>Huomiot</th></tr></thead>
              <tbody>
                {rows.slice(0, 300).map((row) => (
                  <tr key={row.line}>
                    <td>{row.line}</td>
                    <td><span className={`state-pill ${ACTION[row.action].css}`}>{ACTION[row.action].label}</span></td>
                    <td>{String(row.values.name ?? "")}{row.values.sku ? ` · ${String(row.values.sku)}` : ""}{row.values.businessId ? ` · ${String(row.values.businessId)}` : ""}</td>
                    <td>{row.action === "UPDATE" ? `Muuttuu: ${row.changedFields.join(", ")}` : row.messages.join(" · ")}{row.values.note ? ` ${String(row.values.note)}` : ""}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          {rows.length > 300 && <p className="hint">Näytetään 300 ensimmäistä.</p>}
          {preview.error > 0 && <p className="hint">Virheelliset rivit jätetään tuomatta. Voit korjata ne tiedostoon ja tuoda tiedoston uudelleen: jo tuodut rivit eivät tule kahteen kertaan.</p>}
          <div className="import-save">
            <label htmlFor="import-save-as">Tallenna sarakkeiden järjestys seuraavaa kertaa varten (valinnainen)</label>
            <input id="import-save-as" value={saveAs} maxLength={120} placeholder="esim. LVI-Tukun hinnasto" onChange={(event) => setSaveAs(event.target.value)} />
          </div>
          <div className="hub-actions">
            <button type="button" className="primary-button" disabled={busy || importable === 0} onClick={() => void commit()}>
              {busy ? "Tuodaan…" : `Tuo ${importable} riviä`}
            </button>
            <button type="button" className="ghost-button" onClick={() => reset()}>Peruuta</button>
          </div>
        </section>
      )}

      {done && (
        <section className="panel" role="status">
          <h2>Valmis</h2>
          <p>Uusia {done.created}, päivitettyjä {done.updated}, ohitettuja {done.skipped}, virheellisiä {done.errors}.</p>
          <p className="hint">Jos jokin meni väärin, peru tuonti alta.</p>
        </section>
      )}
      {error && <p className="form-error" role="alert">{error}</p>}

      <section className="panel" aria-labelledby="import-history">
        <h2 id="import-history">4. Aiemmat tuonnit</h2>
        <StateMessage loading={history.loading && !history.data} error={history.error} onRetry={() => void history.reload()} />
        {history.data?.length === 0 && <p className="hint">Ei vielä tuonteja.</p>}
        {history.data && history.data.length > 0 && (
          <table className="platform-table">
            <thead><tr><th>Aika</th><th>Aineisto</th><th>Tiedosto</th><th>Tulos</th><th>Tila</th><th></th></tr></thead>
            <tbody>
              {history.data.map((batch) => (
                <tr key={batch.id}>
                  <td>{new Date(batch.createdAt).toLocaleString("fi-FI", { day: "numeric", month: "numeric", year: "numeric", hour: "2-digit", minute: "2-digit" })}</td>
                  <td>{batch.kind === "CUSTOMERS" ? "Asiakkaat" : "Hinnasto"}</td>
                  <td>{batch.fileName ?? "–"}</td>
                  <td>{batch.created} uutta, {batch.updated} päivitetty{batch.errors ? `, ${batch.errors} virhettä` : ""}</td>
                  <td>{batch.status === "ROLLED_BACK" ? `Peruttu. ${batch.rollbackNote ?? ""}` : `Tuotu (${batch.createdByName ?? ""})`}</td>
                  <td>{batch.status === "IMPORTED" && (
                    <button type="button" className="ghost-button" disabled={busy} onClick={() => void rollback(batch)}><RotateCcw size={14} aria-hidden="true" /> Peru</button>
                  )}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </section>
    </div>
  );
}
