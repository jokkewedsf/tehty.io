"use client";

import { useState } from "react";
import { Mail } from "lucide-react";
import { request } from "@/lib/api";
import { useData } from "@/lib/use-data";
import { Field } from "./ui";

type Message = { id: number; kind: string; recipient: string; subject: string; body: string; sentByName: string | null; createdAt: string };
type Draft = { kind: string; recipient: string | null; subject: string; body: string };

const KINDS: { kind: string; label: string }[] = [
  { kind: "VISIT_CONFIRM", label: "Vahvista käynti" },
  { kind: "ON_THE_WAY", label: "Olemme matkalla" },
  { kind: "DONE", label: "Työ valmis" },
  { kind: "FREE", label: "Oma viesti" },
];
const LABEL = Object.fromEntries(KINDS.map((k) => [k.kind, k.label]));

/** On a job: email the customer with a ready text (editable before sending); sent messages stay on the job. */
export function MessagesCard({ projectId, canSend }: { projectId: number; canSend: boolean }) {
  const messages = useData<Message[]>(`/projects/${projectId}/messages`);
  const [draft, setDraft] = useState<Draft | null>(null);
  const [eta, setEta] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");

  async function open(kind: string, minutes?: string) {
    setBusy(true);
    setError("");
    setNotice("");
    try {
      const query = minutes && Number(minutes) > 0 ? `&eta=${Number(minutes)}` : "";
      setDraft(await request<Draft>("GET", `/projects/${projectId}/messages/draft?kind=${kind}${query}`));
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Viestipohjaa ei saatu");
    } finally {
      setBusy(false);
    }
  }

  async function send() {
    if (!draft) return;
    setBusy(true);
    setError("");
    try {
      const sent = await request<Message>("POST", `/projects/${projectId}/messages`, { kind: draft.kind, subject: draft.subject, body: draft.body });
      setNotice(`Viesti lähetetty osoitteeseen ${sent.recipient}.`);
      setDraft(null);
      setEta("");
      await messages.reload();
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Viestiä ei voitu lähettää");
    } finally {
      setBusy(false);
    }
  }

  const sent = messages.data ?? [];
  return (
    <section className="panel hub-card" aria-labelledby={`messages-${projectId}`}>
      <div className="hub-card-head"><h2 id={`messages-${projectId}`}>Viestit asiakkaalle</h2></div>
      {canSend && !draft && (
        <>
          <div className="hub-actions">
            {KINDS.map((k) => (
              <button key={k.kind} type="button" className={k.kind === "ON_THE_WAY" ? "primary-button" : "ghost-button"} disabled={busy}
                onClick={() => void open(k.kind, k.kind === "ON_THE_WAY" ? eta : undefined)}>{k.label}</button>
            ))}
          </div>
          <Field label="Saapumisaika minuutteina (Olemme matkalla -viestiin)">
            <input type="number" inputMode="numeric" min={1} max={600} value={eta} onChange={(event) => setEta(event.target.value)} />
          </Field>
        </>
      )}
      {draft && (
        <div className="message-draft">
          {draft.recipient
            ? <p className="hint">Vastaanottaja: <b>{draft.recipient}</b></p>
            : <p className="form-error" role="alert">Asiakkaalla ei ole sähköpostiosoitetta. Lisää se asiakkaan tietoihin, tai liitä työ asiakkaaseen.</p>}
          <Field label="Otsikko">
            <input value={draft.subject} maxLength={200} onChange={(event) => setDraft({ ...draft, subject: event.target.value })} />
          </Field>
          <Field label="Viesti">
            <textarea rows={8} value={draft.body} maxLength={4000} onChange={(event) => setDraft({ ...draft, body: event.target.value })} />
          </Field>
          <div className="hub-actions">
            <button type="button" className="primary-button" disabled={busy || !draft.recipient} onClick={() => void send()}><Mail size={16} aria-hidden="true" /> Lähetä</button>
            <button type="button" className="ghost-button" disabled={busy} onClick={() => setDraft(null)}>Peruuta</button>
          </div>
        </div>
      )}
      {notice && <p className="hint" role="status">{notice}</p>}
      {error && <p className="form-error" role="alert">{error}</p>}
      {sent.length === 0 && !draft && <p className="hint">Lähetä asiakkaalle käyntivahvistus tai ilmoitus, kun olette matkalla. Viestit jäävät tähän talteen.</p>}
      {sent.length > 0 && (
        <ul className="message-list">
          {sent.map((m) => (
            <li key={m.id}>
              <details>
                <summary>
                  <b>{LABEL[m.kind] ?? m.kind}</b> · {new Date(m.createdAt).toLocaleString("fi-FI", { day: "numeric", month: "numeric", hour: "2-digit", minute: "2-digit" })}
                  {m.sentByName ? ` · ${m.sentByName}` : ""}
                </summary>
                <p className="hint">{m.recipient} — {m.subject}</p>
                <p className="pre">{m.body}</p>
              </details>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}
