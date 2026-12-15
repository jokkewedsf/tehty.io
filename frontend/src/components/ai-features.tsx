"use client";

import { fiDate } from "@/lib/format";
import { useState } from "react";
import { Copy } from "lucide-react";
import { request } from "@/lib/api";
import { formatEuro } from "@/lib/money";
import { AiDialog, AiList, copyText } from "./ai";

/**
 * One dialog per AI feature. Each shows the draft in plain words and offers the one or two actions
 * that use it; the normal forms then open so the person checks and saves.
 */

type Finish = (decision: "ACCEPTED" | "EDITED") => void;

function CopyButton({ text, label = "Kopioi" }: { text: string; label?: string }) {
  const [done, setDone] = useState(false);
  return (
    <button type="button" className="ghost-button" onClick={() => void copyText(text).then((ok) => { setDone(ok); window.setTimeout(() => setDone(false), 2000); })}>
      <Copy size={14} aria-hidden="true" /> {done ? "Kopioitu" : label}
    </button>
  );
}

function Text({ title, text }: { title: string; text: string | undefined }) {
  if (!text) return null;
  return <div className="ai-section"><h3>{title}</h3><p>{text}</p></div>;
}

// ---- job report (site diary) -------------------------------------------------------------------

export type JobReportDraft = { workDone: string; deviations: string; weather: string; workers: string; followUps: string[]; customerSummary: string; missingInfo: string[] };

export function JobReportDialog({ projectId, onUse, onClose }: {
  projectId: number; onUse: (entry: { weather: string; workers: string; workDone: string; deviations: string }) => void; onClose: () => void;
}) {
  return (
    <AiDialog<JobReportDraft> feature="JOB_REPORT" title="Työraportti muistiinpanoista" projectId={projectId}
      params={{ date: new Date().toISOString().slice(0, 10) }}
      intro="Kirjoita tai sanele lyhyesti, mitä tänään tehtiin, ja liitä kuvia. Tekoäly kirjoittaa päiväkirjamerkinnän päivän tunneista, materiaaleista ja muistiinpanoistasi."
      notesLabel="Mitä tehtiin?" notesPlaceholder="esim. vaihdettiin kolme patterinventtiiliä, yksi vuoti, tilattava uusi DN15. Tero ja Mikko paikalla."
      onClose={onClose}
      renderDraft={(result, finish: Finish) => {
        const d = result.draft;
        const workDone = [d.workDone, d.followUps.length ? `Jatkotoimet:\n${d.followUps.map((f) => `- ${f}`).join("\n")}` : ""].filter(Boolean).join("\n\n");
        return (
          <>
            <Text title="Tehdyt työt" text={d.workDone} />
            <Text title="Poikkeamat" text={d.deviations} />
            <AiList title="Jatkotoimet" items={d.followUps} />
            <Text title="Asiakkaalle" text={d.customerSummary} />
            <AiList title="Raportista puuttuu" items={d.missingInfo} />
            <div className="modal-actions">
              {d.customerSummary && <CopyButton text={d.customerSummary} label="Kopioi asiakkaan teksti" />}
              <button type="button" className="primary-button" onClick={() => { onUse({ weather: d.weather, workers: d.workers, workDone, deviations: d.deviations }); finish("ACCEPTED"); }}>
                Avaa päiväkirjaan
              </button>
            </div>
          </>
        );
      }} />
  );
}

// ---- checklist -----------------------------------------------------------------------------------

export function ChecklistDialog({ projectId, onAdded, onClose }: { projectId: number; onAdded: () => void; onClose: () => void }) {
  return (
    <AiDialog<{ tasks: { title: string; why: string }[] }> feature="CHECKLIST" title="Ehdota tehtävät" projectId={projectId} autoRun
      intro="Tekoäly ehdottaa työn tietojen perusteella tarkistettavia tehtäviä. Valitse, mitkä lisätään." onClose={onClose}
      renderDraft={(result, finish) => <ChecklistChoice projectId={projectId} tasks={result.draft.tasks} onDone={(all) => { onAdded(); finish(all ? "ACCEPTED" : "EDITED"); }} />} />
  );
}

function ChecklistChoice({ projectId, tasks, onDone }: { projectId: number; tasks: { title: string; why: string }[]; onDone: (all: boolean) => void }) {
  const [chosen, setChosen] = useState<boolean[]>(tasks.map(() => true));
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  async function add() {
    setBusy(true);
    setError("");
    try {
      const due = new Date(Date.now() + 7 * 86400000).toISOString().slice(0, 10);
      for (let i = 0; i < tasks.length; i++) {
        if (chosen[i]) await request("POST", "/tasks", { projectId, title: tasks[i].title.slice(0, 200), dueDate: due, priority: "NORMAL" });
      }
      onDone(chosen.every(Boolean));
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Tehtäviä ei voitu lisätä");
      setBusy(false);
    }
  }
  if (tasks.length === 0) return <p className="hint">Tekoäly ei löytänyt lisättävää.</p>;
  return (
    <>
      <ul className="ai-findings">
        {tasks.map((task, index) => (
          <li key={index} className="info">
            <label className="ai-choice">
              <input type="checkbox" checked={chosen[index]} onChange={(event) => setChosen((c) => c.map((v, i) => (i === index ? event.target.checked : v)))} />
              <span>{task.title}<small>{task.why}</small></span>
            </label>
          </li>
        ))}
      </ul>
      {error && <p className="form-error">{error}</p>}
      <div className="modal-actions">
        <button type="button" className="primary-button" disabled={busy || !chosen.some(Boolean)} onClick={() => void add()}>
          {busy ? "Lisätään…" : `Lisää valitut (${chosen.filter(Boolean).length})`}
        </button>
      </div>
    </>
  );
}

// ---- complaint triage ----------------------------------------------------------------------------

const CATEGORY: Record<string, string> = { workmanship: "Työn laatu", material: "Materiaalivika", damage: "Vahinko", billing: "Laskutus",
  schedule: "Aikataulu", communication: "Viestintä", other: "Muu" };
const URGENCY: Record<string, string> = { low: "Ei kiireellinen", normal: "Normaali", high: "Kiireellinen", urgent: "Heti" };

type TriageDraft = { category: string; urgency: string; likelyCause: string; warrantyAssessment: string; suggestedActions: string[]; customerReply: string };

export function ComplaintTriageDialog({ projectId, complaintId, title, onUse, onClose }: {
  projectId: number; complaintId: number; title: string; onUse: (resolution: string) => void; onClose: () => void;
}) {
  return (
    <AiDialog<TriageDraft> feature="COMPLAINT_TRIAGE" title={`Reklamaatio: ${title}`} projectId={projectId} params={{ complaintId }} autoRun
      intro="Tekoäly lukee reklamaation, sen kuvat ja työn historian ja ehdottaa käsittelyä sekä vastausta asiakkaalle." onClose={onClose}
      renderDraft={(result, finish) => {
        const d = result.draft;
        return (
          <>
            <ul className="ai-findings">
              <li className={d.urgency}><b>{URGENCY[d.urgency] ?? d.urgency}</b><small>{CATEGORY[d.category] ?? d.category}</small></li>
            </ul>
            <Text title="Todennäköinen syy" text={d.likelyCause} />
            <Text title="Takuu" text={d.warrantyAssessment} />
            <AiList title="Ehdotetut toimenpiteet" items={d.suggestedActions} />
            <Text title="Vastausluonnos asiakkaalle" text={d.customerReply} />
            <div className="modal-actions">
              <CopyButton text={d.customerReply} label="Kopioi vastaus" />
              <button type="button" className="primary-button" onClick={() => {
                onUse([d.suggestedActions.length ? `Toimenpiteet:\n${d.suggestedActions.map((a) => `- ${a}`).join("\n")}` : "", d.likelyCause ? `Syy: ${d.likelyCause}` : ""].filter(Boolean).join("\n\n"));
                finish("ACCEPTED");
              }}>Käsittele ehdotuksella</button>
            </div>
          </>
        );
      }} />
  );
}

// ---- invoice check and work description ----------------------------------------------------------

type InvoiceCheckDraft = { summary: string; readyToInvoice: boolean; findings: { severity: string; title: string; detail: string }[];
  suggestedLines: { description: string; quantity: number; unit: string; unitPrice: number; reason: string }[]; invoiceText: string };

export function InvoiceCheckDialog({ projectId, onChanged, onCreateInvoice, onClose }: {
  projectId: number; onChanged: () => void; onCreateInvoice?: () => void; onClose: () => void;
}) {
  return (
    <AiDialog<InvoiceCheckDraft> feature="INVOICE_CHECK" title="Tarkista ennen laskutusta" projectId={projectId} autoRun
      intro="Tekoäly vertaa laskuttamattomia tunteja, materiaaleja, maksueriä, lisätöitä ja päiväkirjaa ja etsii unohtuneita tai poikkeavia asioita." onClose={onClose}
      renderDraft={(result, finish) => <InvoiceCheckView projectId={projectId} draft={result.draft} onChanged={onChanged}
        onCreateInvoice={onCreateInvoice ? () => { finish("ACCEPTED"); onCreateInvoice(); } : undefined} onDone={() => finish("ACCEPTED")} />} />
  );
}

function InvoiceCheckView({ projectId, draft, onChanged, onCreateInvoice, onDone }: {
  projectId: number; draft: InvoiceCheckDraft; onChanged: () => void; onCreateInvoice?: () => void; onDone: () => void;
}) {
  const [added, setAdded] = useState<number[]>([]);
  const [error, setError] = useState("");
  async function addExtra(index: number) {
    const line = draft.suggestedLines[index];
    setError("");
    try {
      const amount = line.unitPrice > 0 ? Math.round(line.unitPrice * (line.quantity || 1) * 100) / 100 : null;
      await request("POST", `/projects/${projectId}/extra-works`, { title: line.description.slice(0, 200), description: line.reason, amount, workSharePercent: 100 });
      setAdded((a) => [...a, index]);
      onChanged();
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Lisätyötä ei voitu lisätä");
    }
  }
  return (
    <>
      <ul className="ai-findings"><li className={draft.readyToInvoice ? "ok" : "warning"}><b>{draft.readyToInvoice ? "Valmis laskutettavaksi" : "Tarkista ennen laskutusta"}</b><small>{draft.summary}</small></li></ul>
      {draft.findings.length > 0 && (
        <div className="ai-section">
          <h3>Havainnot</h3>
          <ul className="ai-findings">{draft.findings.map((f, i) => <li key={i} className={f.severity}><b>{f.title}</b><small>{f.detail}</small></li>)}</ul>
        </div>
      )}
      {draft.suggestedLines.length > 0 && (
        <div className="ai-section">
          <h3>Mahdollisesti laskuttamatta</h3>
          <ul className="ai-findings">
            {draft.suggestedLines.map((line, i) => (
              <li key={i} className="info">
                <b>{line.description}</b>
                <small>{line.quantity ? `${line.quantity} ${line.unit}` : ""}{line.unitPrice ? ` · ${formatEuro(line.unitPrice)}` : ""} · {line.reason}</small>
                <button type="button" className="link-button" disabled={added.includes(i)} onClick={() => void addExtra(i)}>{added.includes(i) ? "Lisätty lisätöihin" : "Lisää lisätyöksi"}</button>
              </li>
            ))}
          </ul>
          <p className="hint">Lisätyö odottaa hyväksyntää Laskutus-osiossa ennen kuin se tulee laskulle.</p>
        </div>
      )}
      <Text title="Teksti laskulle" text={draft.invoiceText} />
      {error && <p className="form-error">{error}</p>}
      <div className="modal-actions">
        {draft.invoiceText && <CopyButton text={draft.invoiceText} label="Kopioi laskun teksti" />}
        {onCreateInvoice ? <button type="button" className="primary-button" onClick={onCreateInvoice}>Luo lasku</button>
          : <button type="button" className="primary-button" onClick={onDone}>Valmis</button>}
      </div>
    </>
  );
}

export function WorkDescriptionDialog({ projectId, purpose, onClose }: { projectId: number; purpose: "QUOTE" | "INVOICE" | "REPORT"; onClose: () => void }) {
  return (
    <AiDialog<{ text: string }> feature="WORK_DESCRIPTION" title="Työn kuvaus asiakkaalle" projectId={projectId} params={{ purpose }} autoRun
      intro="Tekoäly kirjoittaa asiakkaalle sopivan kuvauksen työn tiedoista, päiväkirjasta ja materiaaleista." onClose={onClose}
      renderDraft={(result, finish) => (
        <>
          <Text title="Kuvaus" text={result.draft.text} />
          <div className="modal-actions">
            <button type="button" className="primary-button" onClick={() => void copyText(result.draft.text).then(() => finish("ACCEPTED"))}>Kopioi ja sulje</button>
          </div>
        </>
      )} />
  );
}

// ---- job insight -------------------------------------------------------------------------------

const PROFIT: Record<string, string> = { ok: "Kannattavuus kunnossa", watch: "Seuraa kannattavuutta", risk: "Kannattavuus vaarassa" };
const LEVEL: Record<string, string> = { low: "Pieni", medium: "Keskitaso", high: "Suuri" };

type InsightDraft = { summary: string; nextStep: string; profitability: { state: string; explanation: string }; risks: { level: string; text: string }[] };

export function JobInsightDialog({ projectId, onClose }: { projectId: number; onClose: () => void }) {
  return (
    <AiDialog<InsightDraft> feature="JOB_INSIGHT" title="Työn tilannekatsaus" projectId={projectId} autoRun
      intro="Tekoäly tiivistää työn historian, talouden ja avoimet asiat ja ehdottaa seuraavaa askelta." onClose={onClose}
      renderDraft={(result, finish) => {
        const d = result.draft;
        return (
          <div className="ai-insight">
            <Text title="Tilanne" text={d.summary} />
            <ul className="ai-findings"><li className="info"><b>Seuraavaksi</b><small>{d.nextStep}</small></li></ul>
            <ul className="ai-findings"><li className={d.profitability.state}><b>{PROFIT[d.profitability.state] ?? d.profitability.state}</b><small>{d.profitability.explanation}</small></li></ul>
            {d.risks.length > 0 && (
              <div className="ai-section">
                <h3>Riskit</h3>
                <ul className="ai-findings">{d.risks.map((r, i) => <li key={i} className={r.level}><b>{LEVEL[r.level] ?? r.level}</b><small>{r.text}</small></li>)}</ul>
              </div>
            )}
            <div className="modal-actions"><button type="button" className="primary-button" onClick={() => finish("ACCEPTED")}>Selvä</button></div>
          </div>
        );
      }} />
  );
}

// ---- form fill -----------------------------------------------------------------------------------

export function FormFillDialog({ projectId, formId, formName, onUse, onClose }: {
  projectId: number; formId: number; formName: string; onUse: (values: Record<string, unknown>) => void; onClose: () => void;
}) {
  return (
    <AiDialog<{ values: { key: string; value: string; confidence: string; note: string }[]; warnings: string[] }> feature="FORM_FILL"
      title={`Täytä: ${formName}`} projectId={projectId} params={{ formId }} files="required"
      intro="Ota kuva mittarista, tyyppikilvestä tai pöytäkirjasta. Tekoäly lukee arvot lomakkeelle; tarkista jokainen arvo ennen tallennusta."
      notesLabel="Lisätiedot (valinnainen)" notesPlaceholder="esim. koepaine 10 bar, ei vuotoja" onClose={onClose}
      renderDraft={(result, finish) => {
        const values = (result.links.values ?? {}) as Record<string, unknown>;
        const rows = result.draft.values.filter((v) => v.key in values);
        return (
          <>
            {rows.length === 0 ? <p className="hint">Kuvista ei löytynyt lomakkeen arvoja.</p> : (
              <ul className="ai-findings">
                {rows.map((v) => <li key={v.key} className={v.confidence === "high" ? "ok" : "warning"}><b>{v.value}</b><small>{v.note || v.key}{v.confidence === "low" ? " · epävarma" : ""}</small></li>)}
              </ul>
            )}
            <AiList title="Huomiot" items={result.draft.warnings} />
            <div className="modal-actions">
              <button type="button" className="primary-button" disabled={rows.length === 0} onClick={() => { onUse(values); finish("ACCEPTED"); }}>Täytä lomakkeelle</button>
            </div>
          </>
        );
      }} />
  );
}

// ---- quote from request ------------------------------------------------------------------------

export type QuotePrefill = { clientName: string; customerId: number | null; title: string; description: string; source: string };

type QuoteDraft = { customerName: string; customerContact: string; siteAddress: string; matchedCustomer: string; title: string; description: string; source: string;
  workType: string; laborHours: number; hoursReasoning: string; rows: { material: string; inCatalogue: boolean; quantity: number; unit: string; note: string }[];
  quoteText: string; questions: string[] };

export function QuoteRequestDialog({ onUse, onClose }: { onUse: (prefill: QuotePrefill) => void; onClose: () => void }) {
  return (
    <AiDialog<QuoteDraft> feature="QUOTE_FROM_REQUEST" title="Tarjouspyyntö tekstistä"
      intro="Liitä asiakkaan sähköposti, verkkolomake tai Urakkamaailman ilmoituksen teksti ja mahdolliset kuvat. Tekoäly poimii tiedot, arvioi työn ja kirjoittaa tarjoustekstin."
      notesLabel="Tarjouspyynnön teksti" notesPlaceholder="Liitä teksti tähän" onClose={onClose}
      renderDraft={(result, finish) => {
        const d = result.draft;
        const description = [
          d.description,
          d.siteAddress ? `Kohde: ${d.siteAddress}` : "",
          d.customerContact ? `Yhteystiedot: ${d.customerContact}` : "",
          d.laborHours ? `Työarvio: ${d.laborHours} h${d.workType ? ` (${d.workType})` : ""}. ${d.hoursReasoning}` : "",
          d.rows.length ? `Materiaalit:\n${d.rows.map((r) => `- ${r.material} ${r.quantity || ""} ${r.unit}`.trim()).join("\n")}` : "",
          d.quoteText ? `Tarjousteksti:\n${d.quoteText}` : "",
          d.questions.length ? `Kysyttävää asiakkaalta:\n${d.questions.map((q) => `- ${q}`).join("\n")}` : "",
        ].filter(Boolean).join("\n\n");
        return (
          <>
            <ul className="ai-findings"><li className="info"><b>{d.title}</b><small>{d.customerName}{d.matchedCustomer ? " · nykyinen asiakas" : ""}{d.source ? ` · ${d.source}` : ""}</small></li></ul>
            <Text title="Pyyntö" text={d.description} />
            {d.laborHours > 0 && <Text title="Työarvio" text={`${d.laborHours} h${d.workType ? `, ${d.workType}` : ""}. ${d.hoursReasoning}`} />}
            <AiList title="Materiaalit" items={d.rows.map((r) => `${r.material}${r.quantity ? `, ${r.quantity} ${r.unit}` : ""}${r.inCatalogue ? "" : " (ei hinnastossa)"}`)} />
            <Text title="Tarjousteksti" text={d.quoteText} />
            <AiList title="Kysy asiakkaalta" items={d.questions} />
            <div className="modal-actions">
              <button type="button" className="primary-button" onClick={() => {
                onUse({ clientName: d.matchedCustomer || d.customerName, customerId: (result.links.customerId as number | undefined) ?? null,
                  title: d.title, description: description.slice(0, 4000), source: d.source });
                finish("ACCEPTED");
              }}>Luo tarjouspyyntö</button>
            </div>
          </>
        );
      }} />
  );
}

// ---- supplier invoice ----------------------------------------------------------------------------

export type SupplierInvoiceDraft = { supplierName: string; supplierBusinessId: string; invoiceNumber: string; invoiceDate: string; dueDate: string;
  netAmount: number; vatAmount: number; reverseCharge: boolean; purchaseOrderNumber: string; projectCode: string;
  lines: { description: string; quantity: number; unit: string; unitPrice: number; total: number }[]; warnings: string[] };

export function SupplierInvoiceDialog({ onUse, onClose }: {
  onUse: (draft: SupplierInvoiceDraft, links: { purchaseOrderId?: number | null; projectId?: number | null }) => void; onClose: () => void;
}) {
  return (
    <AiDialog<SupplierInvoiceDraft> feature="SUPPLIER_INVOICE" title="Lue ostolasku" files="required" acceptPdf
      intro="Liitä toimittajan lasku (PDF tai kuva). Tekoäly lukee summat ja rivit, etsii tilauksen ja kertoo erot."
      notesLabel="Lisätiedot (valinnainen)" onClose={onClose}
      renderDraft={(result, finish) => {
        const d = result.draft;
        const differences = (result.links.orderDifferences ?? []) as string[];
        return (
          <>
            <ul className="ai-findings">
              <li className="info"><b>{d.supplierName} · {d.invoiceNumber}</b>
                <small>{fiDate(d.invoiceDate)} · eräpäivä {fiDate(d.dueDate) || "–"} · {formatEuro(d.netAmount)} + alv {formatEuro(d.vatAmount)}{d.reverseCharge ? " (käännetty alv)" : ""}</small></li>
              {d.purchaseOrderNumber && <li className={result.links.purchaseOrderId ? "ok" : "warning"}><b>Tilaus {d.purchaseOrderNumber}</b>
                <small>{result.links.purchaseOrderId ? "Löytyi Kentästä" : "Tilausta ei löytynyt"}</small></li>}
            </ul>
            <AiList title="Rivit" items={d.lines.map((l) => `${l.description}: ${l.quantity} ${l.unit} × ${formatEuro(l.unitPrice)} = ${formatEuro(l.total)}`)} />
            {result.links.businessIdValid === false && <p className="form-error">Laskulta luettu Y-tunnus {d.supplierBusinessId} ei ole kelvollinen. Se jätetään tyhjäksi; tarkista se laskulta.</p>}
            <AiList title="Erot tilaukseen" items={differences} />
            <AiList title="Huomiot" items={d.warnings} />
            <div className="modal-actions">
              <button type="button" className="primary-button" onClick={() => {
                onUse(result.links.businessIdValid === false ? { ...d, supplierBusinessId: "" } : d, { purchaseOrderId: (result.links.purchaseOrderId as number | null) ?? null, projectId: (result.links.projectId as number | null) ?? null });
                finish("ACCEPTED");
              }}>Avaa ostolaskuksi</button>
            </div>
          </>
        );
      }} />
  );
}
