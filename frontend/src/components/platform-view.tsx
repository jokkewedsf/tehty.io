"use client";

import { FormEvent, useState } from "react";
import { Plus } from "lucide-react";
import { request } from "@/lib/api";
import { formatEuro } from "@/lib/money";
import { ROLE_LABEL, normalizeRole } from "@/lib/roles";
import { useData } from "@/lib/use-data";
import { Editor, Field, Modal, StateMessage } from "./ui";

type Usage = { users: number; activeUsers30d: number; jobs: number; invoicesThisMonth: number; invoicedThisMonth: number; photoBytes: number; lastActivity: string | null };
type TenantSummary = {
  id: number; name: string; businessId: string | null; slug: string; url: string | null; status: "ACTIVE" | "SUSPENDED" | "DELETED";
  plan: string; trialEndsAt: string | null; createdAt: string | null; suspendedReason: string | null; deletedAt: string | null;
  purgeAfter: string | null; usage: Usage;
};
type UserRow = { id: number; name: string; email: string; role: string; active: boolean; lastLoginAt: string | null };
type AuditRow = { at: string; actor: string | null; impersonated: boolean; action: string; details: string | null; tenantId: number | null };
type TenantDetail = { tenant: TenantSummary; users: UserRow[]; audit: AuditRow[] };
type Created = { tenantId: number; slug: string; url: string | null; inviteLink: string | null; repeated: boolean };
type SupportLogin = { token: string; expiresAt: string; url: string; name: string; email: string };

const STATUS: Record<TenantSummary["status"], { label: string; css: string }> = {
  ACTIVE: { label: "Aktiivinen", css: "allocated" },
  SUSPENDED: { label: "Jäädytetty", css: "" },
  DELETED: { label: "Poistettu", css: "deleted" },
};

const ACTIONS: Record<string, string> = {
  "platform.tenant_created": "Asiakas luotu",
  "platform.tenant_suspended": "Jäädytetty",
  "platform.tenant_resumed": "Palautettu käyttöön",
  "platform.tenant_deleted": "Poistettu",
  "platform.tenant_restored": "Poisto peruttu",
  "platform.tenant_purged": "Poistettu pysyvästi",
  "platform.tenant_purged_automatically": "Poistettu pysyvästi (30 päivää)",
  "platform.impersonation_started": "Tukikirjautuminen",
  "support.request": "Muutos tukitilassa",
  "tenant.provisioned": "Yritys perustettu",
  "account.signup": "Rekisteröityminen",
  "auth.login": "Kirjautuminen",
  "auth.login_failed": "Epäonnistunut kirjautuminen",
  "invite.created": "Kutsu luotu",
  "invite.accepted": "Kutsu hyväksytty",
  "company.updated": "Yrityksen tiedot muutettu",
  "company.slug_changed": "Osoite vaihdettu",
};

const date = (value: string | null) => value ? new Date(value).toLocaleDateString("fi-FI") : "–";
const time = (value: string | null) => value ? new Date(value).toLocaleString("fi-FI", { dateStyle: "short", timeStyle: "short" }) : "–";
const megabytes = (bytes: number) => bytes < 100_000 ? "< 0,1 Mt" : `${(bytes / 1_000_000).toLocaleString("fi-FI", { maximumFractionDigits: 1 })} Mt`;

/** Platform administration: every customer company. Platform admins only. */
export function PlatformView() {
  const tenants = useData<TenantSummary[]>("/platform/tenants");
  const [tab, setTab] = useState<"tenants" | "log">("tenants");
  const [filter, setFilter] = useState<"ALL" | TenantSummary["status"]>("ALL");
  const [search, setSearch] = useState("");
  const [selectedId, setSelectedId] = useState<number | null>(null);
  const [creating, setCreating] = useState(false);
  const rows = (tenants.data ?? [])
    .filter((tenant) => filter === "ALL" || tenant.status === filter)
    .filter((tenant) => `${tenant.name} ${tenant.slug} ${tenant.businessId ?? ""}`.toLowerCase().includes(search.toLowerCase()));
  const count = (status: TenantSummary["status"]) => (tenants.data ?? []).filter((tenant) => tenant.status === status).length;

  return (
    <div className="page-content module-page platform-page">
      <div className="module-heading">
        <div>
          <p className="eyebrow">Kenttä-palvelu</p>
          <h1>Ylläpito</h1>
          <p className="subheading">Kaikki asiakasyritykset, niiden käyttö ja tila. Jokainen muutos kirjataan tapahtumalokiin.</p>
        </div>
        <button className="primary-button" type="button" onClick={() => setCreating(true)}><Plus size={16} /> Uusi asiakas</button>
      </div>
      <nav className="invoice-filters" aria-label="Näkymä">
        <button type="button" className={tab === "tenants" ? "active" : ""} onClick={() => setTab("tenants")}>Asiakkaat</button>
        <button type="button" className={tab === "log" ? "active" : ""} onClick={() => setTab("log")}>Tapahtumaloki</button>
      </nav>

      {tab === "log" ? <PlatformLog /> : (
        <>
          <div className="platform-toolbar">
            <div className="invoice-filters" role="group" aria-label="Tila">
              {(["ALL", "ACTIVE", "SUSPENDED", "DELETED"] as const).map((status) => (
                <button key={status} type="button" className={filter === status ? "active" : ""} onClick={() => setFilter(status)}>
                  {status === "ALL" ? `Kaikki · ${(tenants.data ?? []).length}` : `${STATUS[status].label} · ${count(status)}`}
                </button>
              ))}
            </div>
            <label className="search-box platform-search"><input value={search} onChange={(event) => setSearch(event.target.value)} placeholder="Hae nimellä tai osoitteella" aria-label="Hae asiakasta" /></label>
          </div>
          <StateMessage loading={tenants.loading && !tenants.data} error={tenants.error} empty={!tenants.loading && rows.length === 0} onRetry={() => void tenants.reload()} />
          <div className={selectedId ? "invoice-layout" : ""}>
            {rows.length > 0 && (
              <section className="panel table-wrap">
                <table className="platform-table">
                  <thead><tr><th>Yritys</th><th>Tila</th><th>Paketti</th><th>Käyttäjät</th><th>Työt</th><th>Laskutettu kk</th><th>Viimeksi</th></tr></thead>
                  <tbody>
                    {rows.map((tenant) => (
                      <tr key={tenant.id} className={selectedId === tenant.id ? "selected" : ""} onClick={() => setSelectedId(tenant.id)} tabIndex={0}
                        onKeyDown={(event) => { if (event.key === "Enter") setSelectedId(tenant.id); }}>
                        <td><b>{tenant.name}</b><span>{tenant.url ?? tenant.slug}</span></td>
                        <td><span className={`purchase-status ${STATUS[tenant.status].css}`}>{STATUS[tenant.status].label}</span></td>
                        <td>{tenant.plan === "TRIAL" ? <>Kokeilu<span>{tenant.trialEndsAt ? `päättyy ${date(tenant.trialEndsAt)}` : ""}</span></> : tenant.plan}</td>
                        <td>{tenant.usage.activeUsers30d} / {tenant.usage.users}<span>aktiivisia / kaikki</span></td>
                        <td>{tenant.usage.jobs}</td>
                        <td>{formatEuro(tenant.usage.invoicedThisMonth)}<span>{tenant.usage.invoicesThisMonth} laskua</span></td>
                        <td>{date(tenant.usage.lastActivity)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </section>
            )}
            {selectedId && <TenantPanel key={selectedId} id={selectedId} onChanged={() => void tenants.reload()} onClose={() => setSelectedId(null)} />}
          </div>
        </>
      )}
      {creating && <NewCustomer onClose={() => setCreating(false)} onCreated={(id) => { void tenants.reload(); setSelectedId(id); setTab("tenants"); }} />}
    </div>
  );
}

function TenantPanel({ id, onChanged, onClose }: { id: number; onChanged: () => void; onClose: () => void }) {
  const detail = useData<TenantDetail>(`/platform/tenants/${id}`);
  const [action, setAction] = useState<"suspend" | "delete" | "purge" | { userId: number; name: string } | null>(null);
  const [error, setError] = useState("");
  const [saving, setSaving] = useState(false);
  const run = async (work: () => Promise<void>) => {
    setSaving(true);
    setError("");
    try {
      await work();
      setAction(null);
      await detail.reload();
      onChanged();
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : "Toiminto epäonnistui");
    } finally {
      setSaving(false);
    }
  };
  const tenant = detail.data?.tenant;
  const field = (event: FormEvent<HTMLFormElement>, name: string) => {
    event.preventDefault();
    return String(new FormData(event.currentTarget).get(name) || "");
  };
  const path = `/platform/tenants/${id}`;

  return (
    <aside className="panel tenant-panel">
      <div className="panel-heading">
        <div><p className="section-kicker">{tenant ? STATUS[tenant.status].label : "Asiakas"}</p><h2>{tenant?.name ?? "…"}</h2></div>
        <button className="ghost-button small-button" type="button" onClick={onClose}>Sulje</button>
      </div>
      <StateMessage loading={detail.loading && !detail.data} error={detail.error} onRetry={() => void detail.reload()} />
      {tenant && detail.data && (
        <>
          {tenant.url && <p><a href={tenant.url} target="_blank" rel="noreferrer">{tenant.url}</a></p>}
          {tenant.status === "SUSPENDED" && <p className="form-error">Jäädytetty: {tenant.suspendedReason}</p>}
          {tenant.status === "DELETED" && <p className="form-error">Poistettu {date(tenant.deletedAt)}. Tiedot poistetaan pysyvästi {date(tenant.purgeAfter)}.</p>}
          <div className="kv"><span>Y-tunnus</span><b>{tenant.businessId ?? "–"}</b></div>
          <div className="kv"><span>Asiakkaana</span><b>{date(tenant.createdAt)}</b></div>
          <div className="kv"><span>Paketti</span><b>{tenant.plan === "TRIAL" ? `Kokeilu, päättyy ${date(tenant.trialEndsAt)}` : tenant.plan}</b></div>
          <div className="kv"><span>Käyttäjät</span><b>{tenant.usage.users}, joista {tenant.usage.activeUsers30d} aktiivisia 30 pv</b></div>
          <div className="kv"><span>Työt</span><b>{tenant.usage.jobs}</b></div>
          <div className="kv"><span>Laskutettu tässä kuussa</span><b>{formatEuro(tenant.usage.invoicedThisMonth)}</b></div>
          <div className="kv"><span>Kuvat ja allekirjoitukset</span><b>{megabytes(tenant.usage.photoBytes)}</b></div>

          <div className="tenant-actions">
            {tenant.status === "ACTIVE" && <button className="ghost-button" type="button" onClick={() => { setError(""); setAction("suspend"); }}>Jäädytä</button>}
            {tenant.status === "SUSPENDED" && <button className="primary-button" type="button" disabled={saving} onClick={() => void run(async () => { await request("POST", `${path}/resume`); })}>Palauta käyttöön</button>}
            {tenant.status !== "DELETED" && <button className="ghost-button danger" type="button" onClick={() => { setError(""); setAction("delete"); }}>Poista</button>}
            {tenant.status === "DELETED" && <button className="primary-button" type="button" disabled={saving} onClick={() => void run(async () => { await request("POST", `${path}/restore`); })}>Peru poisto</button>}
            {tenant.status === "DELETED" && <button className="ghost-button danger" type="button" onClick={() => { setError(""); setAction("purge"); }}>Poista pysyvästi nyt</button>}
          </div>
          {error && !action && <p className="form-error">{error}</p>}

          <h3 className="purchase-subhead">Käyttäjät</h3>
          {detail.data.users.map((user) => (
            <div className="kv tenant-user" key={user.id}>
              <span><b>{user.name}</b> · {ROLE_LABEL[normalizeRole(user.role)]}{user.active ? "" : " · ei käytössä"}<small>{user.email} · kirjautui {time(user.lastLoginAt)}</small></span>
              {tenant.status === "ACTIVE" && user.active && (
                <button className="ghost-button small-button" type="button" onClick={() => { setError(""); setAction({ userId: user.id, name: user.name }); }}>Kirjaudu käyttäjänä</button>
              )}
            </div>
          ))}

          <h3 className="purchase-subhead">Tapahtumat</h3>
          <AuditList rows={detail.data.audit} />
        </>
      )}

      {tenant && action === "suspend" && (
        <Editor title="Jäädytä asiakas" kicker={tenant.name} submitLabel="Jäädytä" saving={saving} error={error} onClose={() => setAction(null)}
          onSubmit={(event) => { const reason = field(event, "reason"); void run(async () => { await request("POST", `${path}/suspend`, { reason }); }); }}>
          <p className="subheading">Käyttäjät eivät pääse kirjautumaan, eivätkä asiakaslinkit toimi, ennen kuin palautat yrityksen käyttöön. Tiedot säilyvät.</p>
          <Field label="Syy (näkyy yrityksen tapahtumalokissa)"><input name="reason" required placeholder="esim. laskut maksamatta" /></Field>
        </Editor>
      )}
      {tenant && (action === "delete" || action === "purge") && (
        <Editor title={action === "delete" ? "Poista asiakas" : "Poista tiedot pysyvästi"} kicker={tenant.name}
          submitLabel={action === "delete" ? "Poista" : "Poista pysyvästi"} saving={saving} error={error} onClose={() => setAction(null)}
          onSubmit={(event) => { const confirmName = field(event, "confirmName"); void run(async () => { await request("POST", `${path}/${action}`, { confirmName }); }); }}>
          <p className="subheading">{action === "delete"
            ? "Yritys katoaa heti: kukaan ei pääse kirjautumaan eikä osoite toimi. Poiston voi perua 30 päivän ajan, sen jälkeen tiedot poistetaan pysyvästi."
            : "Kaikki yrityksen tiedot poistetaan heti, eikä niitä voi palauttaa."}</p>
          <Field label={`Vahvista kirjoittamalla yrityksen nimi: ${tenant.name}`}><input name="confirmName" required autoComplete="off" /></Field>
        </Editor>
      )}
      {tenant && typeof action === "object" && action !== null && (
        <Editor title={`Kirjaudu käyttäjänä ${action.name}`} kicker={tenant.name} submitLabel="Avaa tukitila" saving={saving} error={error} onClose={() => setAction(null)}
          onSubmit={(event) => {
            const reason = field(event, "reason");
            void run(async () => {
              const login = await request<SupportLogin>("POST", `${path}/impersonate`, { userId: action.userId, reason });
              window.open(`${login.url}/#tuki=${encodeURIComponent(login.token)}&exp=${encodeURIComponent(login.expiresAt)}`, "_blank", "noopener");
            });
          }}>
          <p className="subheading">Tukitila aukeaa uuteen välilehteen 30 minuutiksi. Toimit käyttäjän oikeuksin, ja kaikki toimet kirjataan sekä yrityksen että palvelun tapahtumalokiin nimelläsi.</p>
          <Field label="Syy (näkyy yrityksen tapahtumalokissa)"><input name="reason" required placeholder="esim. asiakas pyysi apua laskun kanssa" /></Field>
        </Editor>
      )}
    </aside>
  );
}

function AuditList({ rows }: { rows: AuditRow[] }) {
  if (rows.length === 0) return <p className="subheading">Ei tapahtumia.</p>;
  return (
    <div className="audit-list">
      {rows.map((row, index) => (
        <div className="audit-row" key={index}>
          <span className="audit-time">{time(row.at)}</span>
          <span><b>{ACTIONS[row.action] ?? row.action}</b>{row.impersonated && <em className="audit-support">tukitila</em>}{row.details ? ` · ${row.details}` : ""}<small>{row.actor ?? "järjestelmä"}</small></span>
        </div>
      ))}
    </div>
  );
}

function PlatformLog() {
  const log = useData<AuditRow[]>("/platform/audit");
  return (
    <section className="panel">
      <StateMessage loading={log.loading && !log.data} error={log.error} empty={!log.loading && (log.data ?? []).length === 0} onRetry={() => void log.reload()} />
      <AuditList rows={log.data ?? []} />
    </section>
  );
}

function NewCustomer({ onClose, onCreated }: { onClose: () => void; onCreated: (id: number) => void }) {
  const [key] = useState(() => (typeof crypto !== "undefined" && "randomUUID" in crypto ? crypto.randomUUID() : `${Date.now()}-${Math.random()}`));
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  const [created, setCreated] = useState<Created | null>(null);
  const submit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    const value = (name: string) => String(form.get(name) || "").trim();
    setSaving(true);
    setError("");
    void request<Created>("POST", "/platform/tenants", {
      companyName: value("companyName"), businessId: value("businessId"), slug: value("slug") || null,
      ownerFirstName: value("firstName"), ownerLastName: value("lastName"), ownerEmail: value("email"),
    }, { "Idempotency-Key": key })
      .then((result) => { setCreated(result); onCreated(result.tenantId); })
      .catch((reason) => setError(reason instanceof Error ? reason.message : "Luonti epäonnistui"))
      .finally(() => setSaving(false));
  };
  if (created) {
    return (
      <Modal title="Asiakas luotu" kicker="Uusi asiakas" onClose={onClose}>
        <p>Yrityksen osoite: <b>{created.url ?? created.slug}</b></p>
        <p className="subheading">Omistaja saa sähköpostiin kutsun valita salasana. Jos sähköposti ei ole vielä käytössä, lähetä tämä linkki hänelle itse (voimassa 7 päivää, näytetään vain nyt):</p>
        {created.inviteLink && <input className="invite-link" readOnly value={created.inviteLink} onFocus={(event) => event.currentTarget.select()} />}
        <div className="modal-actions">
          {created.inviteLink && <button className="ghost-button" type="button" onClick={() => void navigator.clipboard?.writeText(created.inviteLink ?? "")}>Kopioi linkki</button>}
          <button className="primary-button" type="button" onClick={onClose}>Valmis</button>
        </div>
      </Modal>
    );
  }
  return (
    <Editor title="Uusi asiakas" kicker="Ylläpito" submitLabel="Luo asiakas" saving={saving} error={error} onClose={onClose} onSubmit={submit}>
      <Field label="Yrityksen nimi"><input name="companyName" required /></Field>
      <Field label="Y-tunnus"><input name="businessId" required placeholder="1234567-8" pattern="\d{7}-\d" /></Field>
      <Field label="Osoite (valinnainen, muuten nimestä)"><input name="slug" placeholder="esim. putki-lampo" pattern="[a-z0-9-]{3,40}" /></Field>
      <Field label="Omistajan etunimi"><input name="firstName" required /></Field>
      <Field label="Omistajan sukunimi"><input name="lastName" required /></Field>
      <Field label="Omistajan sähköposti"><input name="email" type="email" required /></Field>
    </Editor>
  );
}
