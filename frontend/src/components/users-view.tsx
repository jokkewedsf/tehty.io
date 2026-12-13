"use client";

import { ROLE_HINT, ROLE_LABEL, normalizeRole, type Role } from "@/lib/roles";
import { FormEvent, useState } from "react";
import { Plus } from "lucide-react";
import { request } from "@/lib/api";
import { useData } from "@/lib/use-data";
import { Editor, Field, Modal, StateMessage } from "./ui";

type CompanyUser = { id: number; name: string; email: string; role: string; active: boolean };
type Invite = { id: number; name: string; email: string; role: string; expiresAt: string; link?: string };



/** The company's users and open invites. Admins only, and only against the real API. */
export function UsersView({ currentUserId }: { currentUserId: number }) {
  const users = useData<CompanyUser[]>("/admin/users");
  const invites = useData<Invite[]>("/admin/invites");
  const [inviting, setInviting] = useState(false);
  const [created, setCreated] = useState<Invite | null>(null);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");

  const run = async (action: () => Promise<void>) => {
    setSaving(true);
    setError("");
    try {
      await action();
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : "Tallennus epäonnistui");
    } finally {
      setSaving(false);
    }
  };

  const submitInvite = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    const body = {
      email: String(form.get("email") || ""),
      firstName: String(form.get("firstName") || ""),
      lastName: String(form.get("lastName") || ""),
      role: String(form.get("role") || "TECHNICIAN"),
    };
    void run(async () => {
      const invite = await request<Invite>("POST", "/admin/invites", body);
      setInviting(false);
      setCreated(invite);
      await invites.reload();
    });
  };

  return (
    <div className="page-content module-page">
      <div className="module-heading">
        <div><p className="eyebrow">Yritys</p><h1>Käyttäjät</h1><p className="subheading">Kutsu toimiston väki ja asentajat. Käytöstä poistettu käyttäjä ei pääse enää kirjautumaan.</p></div>
        <button className="primary-button" type="button" onClick={() => { setError(""); setInviting(true); }}><Plus size={16} /> Kutsu käyttäjä</button>
      </div>

      <section className="panel">
        <div className="panel-heading"><div><p className="section-kicker">Tilit</p><h2>Käyttäjät</h2></div></div>
        <StateMessage loading={users.loading} error={users.error} empty={users.data?.length === 0} onRetry={() => void users.reload()} />
        {users.data && users.data.length > 0 && (
          <div className="table-wrap">
            <table>
              <thead><tr><th>Nimi</th><th>Rooli</th><th>Tila</th><th /></tr></thead>
              <tbody>
                {users.data.map((user) => (
                  <tr key={user.id}>
                    <td><b>{user.name}</b><span>{user.email}</span></td>
                    <td>{ROLE_LABEL[normalizeRole(user.role)]}</td>
                    <td>{user.active ? "Käytössä" : "Poistettu käytöstä"}</td>
                    <td>
                      {user.id !== currentUserId && (
                        <button className="ghost-button" type="button" disabled={saving} onClick={() => void run(async () => {
                          await request("PATCH", `/admin/users/${user.id}`, { active: !user.active });
                          await users.reload();
                        })}>{user.active ? "Poista käytöstä" : "Ota käyttöön"}</button>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
        {error && !inviting && <p className="form-error">{error}</p>}
      </section>

      <section className="panel">
        <div className="panel-heading"><div><p className="section-kicker">Odottaa</p><h2>Avoimet kutsut</h2></div></div>
        <StateMessage loading={invites.loading} error={invites.error} empty={invites.data?.length === 0} onRetry={() => void invites.reload()} />
        {invites.data && invites.data.length > 0 && (
          <div className="table-wrap">
            <table>
              <thead><tr><th>Nimi</th><th>Rooli</th><th>Voimassa</th><th /></tr></thead>
              <tbody>
                {invites.data.map((invite) => (
                  <tr key={invite.id}>
                    <td><b>{invite.name}</b><span>{invite.email}</span></td>
                    <td>{ROLE_LABEL[normalizeRole(invite.role)]}</td>
                    <td>{new Date(invite.expiresAt).toLocaleDateString("fi-FI")} asti</td>
                    <td>
                      <button className="ghost-button" type="button" disabled={saving} onClick={() => void run(async () => {
                        await request("DELETE", `/admin/invites/${invite.id}`);
                        await invites.reload();
                      })}>Peru kutsu</button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>

      {inviting && (
        <Editor title="Kutsu käyttäjä" kicker="Käyttäjät" onClose={() => setInviting(false)} onSubmit={submitInvite} saving={saving} error={error} submitLabel="Luo kutsu">
          <Field label="Etunimi"><input name="firstName" required /></Field>
          <Field label="Sukunimi"><input name="lastName" required /></Field>
          <Field label="Sähköposti"><input name="email" type="email" required /></Field>
          <Field label="Rooli">
            <select name="role" defaultValue="TECHNICIAN">
              {(Object.keys(ROLE_LABEL) as Role[]).map((role) => <option key={role} value={role}>{ROLE_LABEL[role]} – {ROLE_HINT[role]}</option>)}
            </select>
          </Field>
        </Editor>
      )}

      {created?.link && (
        <Modal title="Kutsulinkki on valmis" kicker={created.name} onClose={() => setCreated(null)}>
          <p>Lähetä tämä linkki osoitteeseen {created.email}. Linkki näytetään vain kerran ja on voimassa 7 päivää.</p>
          <input className="invite-link" readOnly value={created.link} onFocus={(event) => event.currentTarget.select()} />
          <div className="modal-actions">
            <button className="primary-button" type="button" onClick={() => void navigator.clipboard?.writeText(created.link ?? "")}>Kopioi linkki</button>
          </div>
        </Modal>
      )}
    </div>
  );
}
