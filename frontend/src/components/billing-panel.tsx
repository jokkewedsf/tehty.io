"use client";

import { FormEvent, useState } from "react";
import { Plus } from "lucide-react";
import { request } from "@/lib/api";
import { formatEuro, money } from "@/lib/money";
import { lineRow } from "@/lib/payments";
import type { BillingMode, BillingSummary, ExtraWork, Invoice } from "@/lib/types";
import { useData } from "@/lib/use-data";
import { Editor, Field, Modal, StateMessage } from "./ui";
import { PlanNotice } from "./plan-notice";

const EXTRA_STATUS: Record<ExtraWork["status"], string> = {
  PENDING: "Odottaa asiakasta",
  APPROVED: "Hyväksytty",
  REJECTED: "Hylätty",
};

/**
 * How a job is billed (admins): time and material or fixed price with a payment schedule,
 * extra work for the customer to approve, and what the next invoice will contain.
 */
export function BillingPanel({ projectId, version, onChanged }: { projectId: number; version: number; onChanged: () => void }) {
  const billing = useData<BillingSummary>(`/projects/${projectId}/billing?v=${version}`);
  const extras = useData<ExtraWork[]>(`/projects/${projectId}/extra-works?v=${version}`);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [editing, setEditing] = useState<ExtraWork | "new" | null>(null);
  const [deciding, setDeciding] = useState<ExtraWork | null>(null);
  const [link, setLink] = useState<{ work: ExtraWork; url: string } | null>(null);
  const data = billing.data;

  const run = async (action: () => Promise<void>) => {
    setSaving(true);
    setError("");
    setNotice("");
    try {
      await action();
      await Promise.all([billing.reload(), extras.reload()]);
      onChanged();
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : "Tallennus epäonnistui");
    } finally {
      setSaving(false);
    }
  };

  const setMode = (mode: BillingMode, workSharePercent: number | null) =>
    void run(async () => { await request("PUT", `/projects/${projectId}/billing`, { mode, workSharePercent }); });

  const addInstalment = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    const target = event.currentTarget;
    void run(async () => {
      await request("POST", `/projects/${projectId}/instalments`, {
        name: String(form.get("name") || ""),
        amount: Number(form.get("amount") || 0),
        plannedDate: String(form.get("plannedDate") || "") || null,
      });
      target.reset();
    });
  };

  const saveExtra = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    const amount = String(form.get("amount") || "");
    const body = {
      title: String(form.get("title") || ""),
      description: String(form.get("description") || ""),
      amount: amount ? Number(amount) : null,
      workSharePercent: Number(form.get("workSharePercent") || 100),
    };
    const draft = editing;
    void run(async () => {
      if (draft === "new") await request("POST", `/projects/${projectId}/extra-works`, body);
      else if (draft) await request("PUT", `/projects/${projectId}/extra-works/${draft.id}`, body);
      setEditing(null);
    });
  };

  const decide = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    const work = deciding;
    if (!work) return;
    void run(async () => {
      await request("POST", `/projects/${projectId}/extra-works/${work.id}/decision`, {
        decision: String(form.get("decision")),
        name: String(form.get("name") || ""),
      });
      setDeciding(null);
    });
  };

  const fixed = data?.mode === "FIXED_PRICE";
  const draft = editing && editing !== "new" ? editing : null;
  return (
    <section className="panel billing-panel">
      <div className="panel-heading">
        <div><p className="section-kicker">Laskutus</p><h2>{fixed ? "Urakka" : "Laskutustyö"}</h2><PlanNotice feature="CONTRACT_BILLING" /></div>
        {data && (
          <div className="segmented" role="group" aria-label="Laskutustapa">
            <button type="button" className={!fixed ? "active" : ""} disabled={saving} onClick={() => setMode("TIME_AND_MATERIAL", data.workSharePercent)}>Laskutustyö</button>
            <button type="button" className={fixed ? "active" : ""} disabled={saving} onClick={() => setMode("FIXED_PRICE", data.workSharePercent)}>Urakka</button>
          </div>
        )}
      </div>
      <StateMessage loading={billing.loading && !data} error={billing.error} onRetry={() => void billing.reload()} />
      {data && (
        <>
          <p className="subheading">
            {fixed
              ? "Urakka laskutetaan maksuerinä. Tunnit ja materiaalit ovat kustannuksia, eikä niitä laskuteta erikseen."
              : "Tunnit ja materiaalit laskutetaan sitä mukaa kuin ne kirjataan."}
            {" "}Hyväksytyt lisätyöt ja asiakkaalta laskutettavat ostot tulevat seuraavalle laskulle.
          </p>

          {fixed && (
            <div className="billing-section">
              <h3>Maksuerätaulukko</h3>
              <label className="inline-label">Työn osuus urakasta (kotitalousvähennys)
                <input type="number" min="0" max="100" defaultValue={data.workSharePercent ?? ""} placeholder="esim. 60"
                  key={`share-${data.workSharePercent}`}
                  onBlur={(event) => {
                    const value = event.currentTarget.value === "" ? null : Number(event.currentTarget.value);
                    if (value !== data.workSharePercent) setMode("FIXED_PRICE", value);
                  }} /> %
              </label>
              {data.instalments.length > 0 && (
                <div className="table-wrap">
                  <table className="cost-table">
                    <thead><tr><th>Erä</th><th>Peruste</th><th>Arvio</th><th>Summa, alv 0</th><th /></tr></thead>
                    <tbody>
                      {data.instalments.map((item) => (
                        <tr key={item.id}>
                          <td>{item.position}/{data.instalments.length}</td>
                          <td>{item.name}</td>
                          <td>{item.plannedDate ? `${item.plannedDate.slice(8, 10)}.${item.plannedDate.slice(5, 7)}.` : "–"}</td>
                          <td>{formatEuro(item.amount)}</td>
                          <td className="row-actions">
                            {item.invoiceNumber
                              ? <span className="billed">Laskutettu {item.invoiceNumber}</span>
                              : (
                                <>
                                  <button className="primary-button small-button" type="button" disabled={saving}
                                    onClick={() => void run(async () => {
                                      const invoice = await request<Invoice>("POST", `/projects/${projectId}/instalments/${item.id}/invoice`);
                                      setNotice(`Lasku ${invoice.number} luotu.`);
                                    })}>Laskuta</button>
                                  <button className="ghost-button small-button" type="button" disabled={saving}
                                    onClick={() => void run(async () => { await request("DELETE", `/projects/${projectId}/instalments/${item.id}`); })}>Poista</button>
                                </>
                              )}
                          </td>
                        </tr>
                      ))}
                    </tbody>
                    <tfoot>
                      <tr><td /><td><b>Urakkahinta</b></td><td /><td><b>{formatEuro(data.contractTotal)}</b></td><td>Laskuttamatta {formatEuro(money(data.contractTotal - data.instalmentsInvoiced))}</td></tr>
                    </tfoot>
                  </table>
                </div>
              )}
              <form className="inline-form instalment-form" onSubmit={addInstalment}>
                <Field label="Maksuerän peruste"><input name="name" required placeholder="esim. Purkutyöt valmiit" /></Field>
                <Field label="Summa €, alv 0"><input name="amount" type="number" min="0.01" step="0.01" required /></Field>
                <Field label="Arvioitu pvm"><input name="plannedDate" type="date" /></Field>
                <button className="ghost-button" type="submit" disabled={saving}>Lisää maksuerä</button>
              </form>
            </div>
          )}

          <div className="billing-section">
            <div className="section-row">
              <h3>Lisätyöt</h3>
              <button className="ghost-button small-button" type="button" onClick={() => { setError(""); setEditing("new"); }}><Plus size={14} /> Lisätyö</button>
            </div>
            {(extras.data ?? []).length === 0 && <p className="subheading">Ei lisätöitä. Asentajat voivat kirjata lisätyön myös työkortilta.</p>}
            {(extras.data ?? []).map((work) => (
              <div className="extra-work" key={work.id}>
                <div>
                  <b>{work.title}</b>
                  <span>{[work.description, work.createdBy ? `kirjasi ${work.createdBy}` : null].filter(Boolean).join(" · ")}</span>
                </div>
                <b>{work.amount != null ? formatEuro(work.amount) : "Hinnoittelematta"}</b>
                <span className={`extra-status ${work.status.toLowerCase()}`}>
                  {work.invoiceNumber ? `Laskutettu ${work.invoiceNumber}` : EXTRA_STATUS[work.status]}{work.decisionName ? ` · ${work.decisionName}` : ""}
                </span>
                <div className="row-actions">
                  {work.status === "PENDING" && (
                    <>
                      <button className="ghost-button small-button" type="button" onClick={() => { setError(""); setEditing(work); }}>{work.amount == null ? "Hinnoittele" : "Muokkaa"}</button>
                      {work.amount != null && (
                        <button className="ghost-button small-button" type="button" disabled={saving}
                          onClick={() => void run(async () => {
                            const shared = await request<{ link: string }>("POST", `/projects/${projectId}/extra-works/${work.id}/share`);
                            setLink({ work, url: shared.link });
                          })}>Lähetä hyväksyttäväksi</button>
                      )}
                      {work.amount != null && <button className="ghost-button small-button" type="button" onClick={() => { setError(""); setDeciding(work); }}>Kirjaa vastaus</button>}
                    </>
                  )}
                  {!work.invoiceNumber && (
                    <button className="ghost-button small-button" type="button" disabled={saving}
                      onClick={() => void run(async () => { await request("DELETE", `/projects/${projectId}/extra-works/${work.id}`); })}>Poista</button>
                  )}
                </div>
              </div>
            ))}
          </div>

          <div className="billing-section next-invoice">
            <h3>Seuraava lasku</h3>
            {data.nextInvoice.length === 0
              ? <p className="subheading">{fixed ? "Ei laskutettavia lisätöitä tai ostoja. Laskuta urakka maksuerinä yllä." : "Ei laskuttamattomia tunteja, materiaaleja, lisätöitä tai ostoja."}</p>
              : (
                <>
                  {data.nextInvoice.map((line, index) => {
                    const row = lineRow(line);
                    return <div className="kv" key={index}><span>{row.label}</span><b>{formatEuro(row.amount)}</b></div>;
                  })}
                  <div className="kv total"><span>Yhteensä, alv 0</span><b>{formatEuro(data.nextInvoiceNet)}</b></div>
                  <button className="primary-button" type="button" disabled={saving}
                    onClick={() => void run(async () => {
                      const invoice = await request<Invoice>("POST", `/projects/${projectId}/invoices`);
                      setNotice(`Lasku ${invoice.number} luotu.`);
                    })}>Luo lasku työstä</button>
                </>
              )}
          </div>
          {notice && <p className="form-success">{notice}</p>}
          {error && !editing && !deciding && <p className="form-error">{error}</p>}
        </>
      )}

      {editing && (
        <Editor title={draft ? "Lisätyö" : "Uusi lisätyö"} kicker="Lisätyöt" onClose={() => setEditing(null)} onSubmit={saveExtra} saving={saving} error={error} submitLabel="Tallenna">
          <Field label="Otsikko"><input name="title" required defaultValue={draft?.title ?? ""} placeholder="esim. Lattiakaivon vaihto" /></Field>
          <Field label="Kuvaus"><input name="description" defaultValue={draft?.description ?? ""} /></Field>
          <Field label="Hinta €, alv 0"><input name="amount" type="number" min="0.01" step="0.01" defaultValue={draft?.amount ?? ""} /></Field>
          <Field label="Työn osuus % (kotitalousvähennys)"><input name="workSharePercent" type="number" min="0" max="100" defaultValue={draft?.workSharePercent ?? 100} /></Field>
        </Editor>
      )}
      {deciding && (
        <Editor title="Asiakkaan vastaus" kicker={deciding.title} onClose={() => setDeciding(null)} onSubmit={decide} saving={saving} error={error} submitLabel="Tallenna vastaus">
          <p className="subheading">Kirjaa vastaus, jonka asiakas antoi paikan päällä, puhelimessa tai paperilla.</p>
          <Field label="Vastaus"><select name="decision" defaultValue="APPROVED"><option value="APPROVED">Hyväksytty</option><option value="REJECTED">Hylätty</option></select></Field>
          <Field label="Kuka vastasi"><input name="name" required placeholder="Asiakkaan nimi" /></Field>
        </Editor>
      )}
      {link && (
        <Modal title="Hyväksyntälinkki" kicker={link.work.title} onClose={() => setLink(null)}>
          <p>Lähetä linkki asiakkaalle. Asiakas näkee lisätyön hinnan ja hyväksyy tai hylkää sen nimellään.</p>
          <input className="invite-link" readOnly value={link.url} onFocus={(event) => event.currentTarget.select()} />
          <div className="modal-actions">
            <button className="primary-button" type="button" onClick={() => void navigator.clipboard?.writeText(link.url)}>Kopioi linkki</button>
          </div>
        </Modal>
      )}
    </section>
  );
}
