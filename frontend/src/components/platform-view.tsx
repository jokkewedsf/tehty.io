"use client";

import { FormEvent, useState } from "react";
import { Plus, Sparkles } from "lucide-react";
import { fileBlobUrl, request } from "@/lib/api";
import { formatEuro } from "@/lib/money";
import { ROLE_LABEL, normalizeRole } from "@/lib/roles";
import { useData } from "@/lib/use-data";
import { Editor, Field, Modal, StateMessage } from "./ui";
import { DraftNotice } from "./ai";
import { PlatformMonitoring } from "./monitoring-view";
import { CustomerSetupWizard } from "./customer-setup";

type Usage = { users: number; activeUsers30d: number; jobs: number; invoicesThisMonth: number; invoicedThisMonth: number; photoBytes: number; lastActivity: string | null };
type TenantSummary = {
  id: number; name: string; businessId: string | null; slug: string; url: string | null; status: "ACTIVE" | "SUSPENDED" | "DELETED";
  plan: string; trialEndsAt: string | null; createdAt: string | null; suspendedReason: string | null; deletedAt: string | null;
  purgeAfter: string | null; demo: boolean; demoIndustry: string | null; demoExpiresAt: string | null; usage: Usage;
};
type Industry = { code: string; name: string };
type DemoCreated = { tenantId: number; name: string; url: string | null; expiresAt: string; shareLink: string | null };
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
  "platform.feature_set": "Ominaisuus muutettu",
  "platform.tenant_created": "Asiakas luotu",
  "platform.tenant_suspended": "Jäädytetty",
  "platform.tenant_resumed": "Palautettu käyttöön",
  "platform.tenant_deleted": "Poistettu",
  "platform.tenant_restored": "Poisto peruttu",
  "platform.tenant_purged": "Poistettu pysyvästi",
  "platform.tenant_purged_automatically": "Poistettu pysyvästi (30 päivää)",
  "platform.impersonation_started": "Tukikirjautuminen",
  "platform.demo_created": "Demo luotu",
  "platform.demo_extended": "Demoa jatkettu",
  "platform.demo_deleted": "Demo poistettu",
  "platform.demo_expired": "Demo vanheni ja poistettiin",
  "demo.reset": "Demo palautettu alkutilaan",
  "demo.opened": "Demo avattu linkistä",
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
  const [setupFor, setSetupFor] = useState<number | null>(null);
  const tenants = useData<TenantSummary[]>("/platform/tenants");
  const [tab, setTab] = useState<"tenants" | "features" | "ai" | "billing" | "monitoring" | "log">("tenants");
  const [filter, setFilter] = useState<"ALL" | "DEMO" | TenantSummary["status"]>("ALL");
  const [creatingDemo, setCreatingDemo] = useState(false);
  const [search, setSearch] = useState("");
  const [selectedId, setSelectedId] = useState<number | null>(null);
  const [creating, setCreating] = useState(false);
  const rows = (tenants.data ?? [])
    .filter((tenant) => filter === "ALL" || (filter === "DEMO" ? tenant.demo : !tenant.demo && tenant.status === filter))
    .filter((tenant) => `${tenant.name} ${tenant.slug} ${tenant.businessId ?? ""}`.toLowerCase().includes(search.toLowerCase()));
  const count = (status: TenantSummary["status"]) => (tenants.data ?? []).filter((tenant) => !tenant.demo && tenant.status === status).length;
  const demoCount = (tenants.data ?? []).filter((tenant) => tenant.demo).length;

  return (
    <div className="page-content module-page platform-page">
      <div className="module-heading">
        <div>
          <p className="eyebrow">Kenttä-palvelu</p>
          <h1>Ylläpito</h1>
          <p className="subheading">Kaikki asiakasyritykset, niiden käyttö ja tila. Jokainen muutos kirjataan tapahtumalokiin.</p>
        </div>
        <div className="quick-create">
          <button className="ghost-button" type="button" onClick={() => setCreatingDemo(true)}><Plus size={16} /> Uusi demo</button>
          <button className="primary-button" type="button" onClick={() => setCreating(true)}><Plus size={16} /> Uusi asiakas</button>
        </div>
      </div>
      <nav className="invoice-filters" aria-label="Näkymä">
        <button type="button" className={tab === "tenants" ? "active" : ""} onClick={() => setTab("tenants")}>Asiakkaat</button>
        <button type="button" className={tab === "features" ? "active" : ""} onClick={() => setTab("features")}>Ominaisuudet</button>
        <button type="button" className={tab === "ai" ? "active" : ""} onClick={() => setTab("ai")}>Tekoäly</button>
        <button type="button" className={tab === "billing" ? "active" : ""} onClick={() => setTab("billing")}>Laskutus</button>
        <button type="button" className={tab === "monitoring" ? "active" : ""} onClick={() => setTab("monitoring")}>Seuranta</button>
        <button type="button" className={tab === "log" ? "active" : ""} onClick={() => setTab("log")}>Tapahtumaloki</button>
      </nav>

      {tab === "features" ? <section className="panel"><FeatureSwitches path="/platform/features" scope="platform" /></section> : tab === "ai" ? <PlatformAi /> : tab === "billing" ? <PlatformBilling /> : tab === "monitoring" ? <PlatformMonitoring /> : tab === "log" ? <PlatformLog /> : (
        <>
          <div className="platform-toolbar">
            <div className="invoice-filters" role="group" aria-label="Tila">
              {(["ALL", "ACTIVE", "SUSPENDED", "DELETED"] as const).map((status) => (
                <button key={status} type="button" className={filter === status ? "active" : ""} onClick={() => setFilter(status)}>
                  {status === "ALL" ? `Kaikki · ${(tenants.data ?? []).length}` : `${STATUS[status].label} · ${count(status)}`}
                </button>
              ))}
              <button type="button" className={filter === "DEMO" ? "active" : ""} onClick={() => setFilter("DEMO")}>Demot · {demoCount}</button>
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
                        <td>{tenant.demo
                          ? <span className="purchase-status demo">DEMO</span>
                          : <span className={`purchase-status ${STATUS[tenant.status].css}`}>{STATUS[tenant.status].label}</span>}</td>
                        <td>{tenant.demo ? <>Demo<span>{`voimassa ${date(tenant.demoExpiresAt)} asti`}</span></> : tenant.plan === "TRIAL" ? <>Kokeilu<span>{tenant.trialEndsAt ? `päättyy ${date(tenant.trialEndsAt)}` : ""}</span></> : tenant.plan}</td>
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
            {selectedId && <TenantPanel key={`${selectedId}-${setupFor === selectedId}`} id={selectedId} openSetup={setupFor === selectedId}
              onChanged={() => void tenants.reload()} onClose={() => { setSelectedId(null); setSetupFor(null); }} />}
          </div>
        </>
      )}
      {creatingDemo && <NewDemo onClose={() => setCreatingDemo(false)} onCreated={(id) => { void tenants.reload(); setSelectedId(id); setTab("tenants"); }} />}
      {creating && <NewCustomer onClose={() => setCreating(false)} onCreated={(id) => { void tenants.reload(); setSelectedId(id); setTab("tenants"); }}
        onStartSetup={(id) => { setCreating(false); setSelectedId(id); setSetupFor(id); setTab("tenants"); }} />}
    </div>
  );
}

function TenantPanel({ id, onChanged, onClose, openSetup = false }: { id: number; onChanged: () => void; onClose: () => void; openSetup?: boolean }) {
  const detail = useData<TenantDetail>(`/platform/tenants/${id}`);
  const [action, setAction] = useState<"suspend" | "delete" | "purge" | { userId: number; name: string } | null>(null);
  const [settingUp, setSettingUp] = useState(openSetup);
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
          {!tenant.demo && <PlanPicker tenantId={tenant.id} plan={tenant.plan} onChanged={() => { void detail.reload(); onChanged(); }} />}
          <div className="kv"><span>Käyttäjät</span><b>{tenant.usage.users}, joista {tenant.usage.activeUsers30d} aktiivisia 30 pv</b></div>
          <div className="kv"><span>Työt</span><b>{tenant.usage.jobs}</b></div>
          <div className="kv"><span>Laskutettu tässä kuussa</span><b>{formatEuro(tenant.usage.invoicedThisMonth)}</b></div>
          <div className="kv"><span>Kuvat ja allekirjoitukset</span><b>{megabytes(tenant.usage.photoBytes)}</b></div>

          {tenant.demo && <DemoActions tenant={tenant} onChanged={() => { void detail.reload(); onChanged(); }} onDeleted={() => { onChanged(); onClose(); }} />}
          <div className="tenant-actions" hidden={tenant.demo}>
            {tenant.status === "ACTIVE" && <button className="primary-button" type="button" onClick={() => setSettingUp(true)}>Käyttöönotto</button>}
            {tenant.status === "ACTIVE" && <button className="ghost-button" type="button" onClick={() => { setError(""); setAction("suspend"); }}>Jäädytä</button>}
            {tenant.status === "SUSPENDED" && <button className="primary-button" type="button" disabled={saving} onClick={() => void run(async () => { await request("POST", `${path}/resume`); })}>Palauta käyttöön</button>}
            {tenant.status !== "DELETED" && <button className="ghost-button danger" type="button" onClick={() => { setError(""); setAction("delete"); }}>Poista</button>}
            {tenant.status === "DELETED" && <button className="primary-button" type="button" disabled={saving} onClick={() => void run(async () => { await request("POST", `${path}/restore`); })}>Peru poisto</button>}
            {tenant.status === "DELETED" && <button className="ghost-button danger" type="button" onClick={() => { setError(""); setAction("purge"); }}>Poista pysyvästi nyt</button>}
          </div>
          {error && !action && <p className="form-error">{error}</p>}
          {settingUp && <CustomerSetupWizard tenantId={tenant.id} tenantName={tenant.name} url={tenant.url ?? null} onClose={() => { setSettingUp(false); void detail.reload(); onChanged(); }} />}

          <h3 className="purchase-subhead">Käyttäjät</h3>
          {detail.data.users.map((user) => (
            <div className="kv tenant-user" key={user.id}>
              <span><b>{user.name}</b> · {ROLE_LABEL[normalizeRole(user.role)]}{user.active ? "" : " · ei käytössä"}<small>{user.email} · kirjautui {time(user.lastLoginAt)}</small></span>
              {tenant.status === "ACTIVE" && user.active && (
                <button className="ghost-button small-button" type="button" onClick={() => { setError(""); setAction({ userId: user.id, name: user.name }); }}>Kirjaudu käyttäjänä</button>
              )}
            </div>
          ))}

          <h3 className="purchase-subhead">Ominaisuudet</h3>
          <FeatureSwitches path={`/platform/tenants/${id}/features`} scope="company" />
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

function NewCustomer({ onClose, onCreated, onStartSetup }: { onClose: () => void; onCreated: (id: number) => void; onStartSetup: (id: number) => void }) {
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
          <button className="ghost-button" type="button" onClick={onClose}>Valmis</button>
          <button className="primary-button" type="button" onClick={() => onStartSetup(created.tenantId)}>Jatka käyttöönottoon</button>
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

function DemoActions({ tenant, onChanged, onDeleted }: { tenant: TenantSummary; onChanged: () => void; onDeleted: () => void }) {
  const [link, setLink] = useState<string | null>(null);
  const [error, setError] = useState("");
  const [saving, setSaving] = useState(false);
  const [notice, setNotice] = useState("");
  const run = async (work: () => Promise<string | void>) => {
    setSaving(true);
    setError("");
    setNotice("");
    try {
      const done = await work();
      if (done) setNotice(done);
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : "Toiminto epäonnistui");
    } finally {
      setSaving(false);
    }
  };
  const path = `/platform/demos/${tenant.id}`;
  return (
    <div className="demo-admin">
      <p className="subheading">Demo · voimassa {date(tenant.demoExpiresAt)} asti, poistetaan sen jälkeen automaattisesti.</p>
      <div className="tenant-actions">
        <button className="primary-button" type="button" disabled={saving} onClick={() => void run(async () => {
          const result = await request<{ shareLink: string }>("POST", `${path}/share-link`);
          setLink(result.shareLink);
          return "Uusi linkki luotu. Vanha linkki ei enää toimi.";
        })}>Uusi jakolinkki</button>
        <button className="ghost-button" type="button" disabled={saving} onClick={() => void run(async () => {
          if (!window.confirm("Palautetaanko demo alkutilaan? Kaikki muutokset poistuvat.")) return;
          await request("POST", `${path}/reset`);
          onChanged();
          return "Demo palautettu alkutilaan.";
        })}>Palauta alkutilaan</button>
        <button className="ghost-button" type="button" disabled={saving} onClick={() => void run(async () => {
          await request("POST", `${path}/extend`, { days: 14 });
          onChanged();
          return "Demoa jatkettiin 14 päivää.";
        })}>Jatka 14 päivää</button>
        <button className="ghost-button danger" type="button" disabled={saving} onClick={() => void run(async () => {
          if (!window.confirm(`Poistetaanko ${tenant.name} pysyvästi?`)) return;
          await request("DELETE", path);
          onDeleted();
        })}>Poista demo</button>
      </div>
      {link && <ShareLink link={link} />}
      {notice && <p className="form-success">{notice}</p>}
      {error && <p className="form-error">{error}</p>}
    </div>
  );
}

function ShareLink({ link }: { link: string }) {
  return (
    <div className="share-link">
      <input className="invite-link" readOnly value={link} onFocus={(event) => event.currentTarget.select()} aria-label="Jakolinkki" />
      <div className="modal-actions">
        <button className="ghost-button" type="button" onClick={() => void navigator.clipboard?.writeText(link)}>Kopioi linkki</button>
        <a className="ghost-button" href={link} target="_blank" rel="noreferrer">Avaa omistajana</a>
        <a className="ghost-button" href={`${link}&rooli=asentaja`} target="_blank" rel="noreferrer">Avaa asentajana</a>
      </div>
      <p className="subheading">Linkki näytetään vain nyt. Se kirjaa avaajan demoon ilman salasanaa ja lakkaa toimimasta, kun demo vanhenee tai teet uuden linkin.</p>
    </div>
  );
}

const LOGO_LIMIT = 300_000;

function NewDemo({ onClose, onCreated }: { onClose: () => void; onCreated: (id: number) => void }) {
  const industries = useData<Industry[]>("/platform/demos/industries");
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  const [logo, setLogo] = useState<string | null>(null);
  const [created, setCreated] = useState<DemoCreated | null>(null);
  const [aiText, setAiText] = useState("");
  const [aiBusy, setAiBusy] = useState(false);
  const [filled, setFilled] = useState<DemoCompanyDraft | null>(null);
  const [aiRun, setAiRun] = useState<number | null>(null);
  const lines = (value: string) => value.split("\n").map((line) => line.trim()).filter(Boolean);
  async function fillFromText() {
    setAiBusy(true);
    setError("");
    try {
      const result = await request<{ runId: number; draft: DemoCompanyDraft }>("POST", "/platform/ai/demo-company", { text: aiText });
      setFilled(result.draft);
      setAiRun(result.runId);
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : "Tietoja ei saatu luettua");
    } finally {
      setAiBusy(false);
    }
  }
  const submit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    const value = (name: string) => String(form.get(name) || "").trim();
    setSaving(true);
    setError("");
    void request<DemoCreated>("POST", "/platform/demos", {
      industry: value("industry"), days: Number(value("days") || 14),
      companyName: value("companyName") || null, businessId: value("businessId") || null, city: value("city") || null,
      services: lines(value("services")), sampleCustomers: lines(value("customers")), priceLevel: value("priceLevel"),
      logoDataUrl: logo,
    })
      .then((result) => { setCreated(result); onCreated(result.tenantId); if (aiRun) void request("POST", `/platform/ai/runs/${aiRun}/decision`, { decision: "ACCEPTED" }).catch(() => undefined); })
      .catch((reason) => setError(reason instanceof Error ? reason.message : "Demon luonti epäonnistui"))
      .finally(() => setSaving(false));
  };
  if (created) {
    return (
      <Modal title="Demo valmis" kicker={created.name} onClose={onClose}>
        <p>Demo on voimassa {date(created.expiresAt)} asti. Lähetä linkki asiakkaalle tai avaa se itse esitystä varten.</p>
        {created.shareLink && <ShareLink link={created.shareLink} />}
        <div className="modal-actions"><button className="primary-button" type="button" onClick={onClose}>Valmis</button></div>
      </Modal>
    );
  }
  return (
    <Editor title="Uusi demo" kicker="Myynti" submitLabel={saving ? "Luodaan demoa…" : "Luo demo"} saving={saving} error={error} onClose={onClose} onSubmit={submit}>
      <p className="subheading">Demo rakennetaan toimialan esimerkkiaineistosta. Täytä yrityksen tiedot, niin demo näyttää asiakkaan omalta – kaikki kentät ovat valinnaisia.</p>
      <details className="ai-section">
        <summary><Sparkles size={14} aria-hidden="true" /> Täytä yrityksen tiedoista tekoälyllä</summary>
        <Field label="Liitä yrityksen verkkosivun teksti, esite tai muistiinpanot">
          <textarea rows={5} maxLength={30000} value={aiText} onChange={(event) => setAiText(event.target.value)} />
        </Field>
        <button type="button" className="ai-button" disabled={aiBusy || !aiText.trim()} onClick={() => void fillFromText()}>
          <Sparkles size={15} aria-hidden="true" /> {aiBusy ? "Luetaan…" : "Täytä kentät"}
        </button>
        {filled && <DraftNotice>{filled.sampleCustomersInvented ? "Esimerkkiasiakkaat ovat keksittyjä." : ""} {filled.notes}</DraftNotice>}
      </details>
      <Field label="Toimiala">
        <select key={`industry-${aiRun ?? 0}`} name="industry" required defaultValue={filled?.industry ?? "LVI"}>
          {(industries.data ?? []).map((industry) => <option key={industry.code} value={industry.code}>{industry.name}</option>)}
        </select>
      </Field>
      <Field label="Yrityksen nimi"><input key={`name-${aiRun ?? 0}`} name="companyName" placeholder="esim. Putki Pro Oy" defaultValue={filled?.companyName ?? ""} /></Field>
      <Field label="Y-tunnus"><input key={`bid-${aiRun ?? 0}`} name="businessId" placeholder="1234567-8" pattern="\d{7}-\d" defaultValue={filled?.businessId ?? ""} /></Field>
      <Field label="Paikkakunta"><input key={`city-${aiRun ?? 0}`} name="city" placeholder="esim. Lahti" defaultValue={filled?.city ?? ""} /></Field>
      <Field label="Palvelut (yksi per rivi, tulevat työlajeiksi)"><textarea key={`services-${aiRun ?? 0}`} name="services" rows={3} placeholder={"Putkiremontit\nLämpöpumput"} defaultValue={filled?.services.join("\n") ?? ""} /></Field>
      <Field label="Esimerkkiasiakkaat (yksi per rivi)"><textarea key={`customers-${aiRun ?? 0}`} name="customers" rows={3} placeholder={"As Oy Esimerkki\nMatti Meikäläinen"} defaultValue={filled?.sampleCustomers.join("\n") ?? ""} /></Field>
      <Field label="Hintataso">
        <select key={`price-${aiRun ?? 0}`} name="priceLevel" defaultValue={filled?.priceLevel ?? "NORMAL"}><option value="LOW">Edullinen (−10 %)</option><option value="NORMAL">Tavallinen</option><option value="HIGH">Korkea (+15 %)</option></select>
      </Field>
      <Field label="Logo (PNG, JPG tai SVG, enintään 300 kt)">
        <input type="file" accept="image/png,image/jpeg,image/svg+xml" onChange={(event) => {
          const file = event.currentTarget.files?.[0];
          setError("");
          if (!file) { setLogo(null); return; }
          if (file.size > LOGO_LIMIT * 0.74) { setError("Logo on liian suuri (enintään noin 220 kt)"); setLogo(null); return; }
          const reader = new FileReader();
          reader.onload = () => setLogo(String(reader.result));
          reader.readAsDataURL(file);
        }} />
      </Field>
      <Field label="Voimassa, päivää"><input name="days" type="number" min={1} max={90} defaultValue={14} /></Field>
    </Editor>
  );
}

type FeatureRow = { key: string; description: string; defaultValue: boolean; platformValue: boolean | null; companyValue: boolean | null; effective: boolean };

/**
 * Feature switches. On the platform tab a switch is set for every company; in a company's panel it
 * overrides the platform value for that company only. "Oletus" removes the setting.
 */
function FeatureSwitches({ path, scope }: { path: string; scope: "platform" | "company" }) {
  const rows = useData<FeatureRow[]>(path);
  const [error, setError] = useState("");
  async function set(key: string, value: string) {
    setError("");
    try {
      await request("PUT", `${path}/${key}`, { enabled: value === "" ? null : value === "on" });
      await rows.reload();
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Tallennus epäonnistui");
    }
  }
  return (
    <div className="feature-switches">
      <StateMessage loading={rows.loading && !rows.data} error={rows.error || error} onRetry={() => void rows.reload()} />
      {(rows.data ?? []).map((row) => {
        const own = scope === "platform" ? row.platformValue : row.companyValue;
        const inherited = scope === "platform" ? row.defaultValue : (row.platformValue ?? row.defaultValue);
        return (
          <label className="feature-row" key={row.key}>
            <span><b>{row.description}</b><small>{row.key} · nyt {row.effective ? "päällä" : "pois"}</small></span>
            <select value={own === null ? "" : own ? "on" : "off"} onChange={(event) => void set(row.key, event.target.value)}>
              <option value="">{scope === "platform" ? "Oletus" : "Kuten muilla"} ({inherited ? "päällä" : "pois"})</option>
              <option value="on">Päällä</option>
              <option value="off">Pois</option>
            </select>
          </label>
        );
      })}
    </div>
  );
}

type DemoCompanyDraft = { industry: string; companyName: string; businessId: string; city: string; services: string[]; sampleCustomers: string[];
  sampleCustomersInvented: boolean; priceLevel: string; notes: string };

type AiFeatureSetting = { feature: string; enabled: boolean; model: string; effort: string; credits: number; prompt: string; customModel: boolean; customEffort: boolean;
  customPrompt: boolean; updatedBy: string | null; updatedAt: string | null };
type AiUsageRow = { tenantId: number | null; companyName: string; runs: number; costEur: number; limitEur: number | null; accepted: number; rejected: number };
type PlatformAi = { configured: boolean; provider: string; features: AiFeatureSetting[]; usage: AiUsageRow[] };

const AI_FEATURE_LABEL: Record<string, string> = {
  JOB_REPORT: "Työraportti muistiinpanoista", FORM_FILL: "Lomakkeen täyttö kuvista", CHECKLIST: "Tehtävälistan ehdotus", WORK_DESCRIPTION: "Työn kuvaus asiakkaalle",
  QUOTE_FROM_REQUEST: "Tarjous tarjouspyynnöstä", INVOICE_CHECK: "Laskun tarkistus", JOB_INSIGHT: "Työn tilannekatsaus", COMPLAINT_TRIAGE: "Reklamaation käsittely",
  SUPPLIER_INVOICE: "Ostolaskun luku", DEMO_COMPANY: "Demo yrityksen tiedoista", IMPORT_MAPPING: "Tuonnin sarakkeiden tunnistus",
};

/** AI: whether a key is set, each feature's model, effort and prompt, and this month's use per company. */
function PlatformAi() {
  const data = useData<PlatformAi>("/platform/ai");
  const [editing, setEditing] = useState<AiFeatureSetting | null>(null);
  const [limitFor, setLimitFor] = useState<AiUsageRow | null>(null);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  async function save(feature: string, body: Record<string, unknown>) {
    setSaving(true);
    setError("");
    try {
      await request("PUT", `/platform/ai/features/${feature}`, body);
      setEditing(null);
      await data.reload();
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : "Tallennus epäonnistui");
    } finally {
      setSaving(false);
    }
  }
  const d = data.data;
  const total = (d?.usage ?? []).reduce((sum, row) => sum + row.costEur, 0);
  return (
    <div className="platform-ai">
      <StateMessage loading={data.loading && !d} error={data.error} onRetry={() => void data.reload()} />
      {d && (
        <>
          <section className="panel">
            <h2>Tila</h2>
            {d.configured
              ? <p>Tekoäly on käytössä ({d.provider}). Tämän kuun kulut yhteensä {formatEuro(total)}.</p>
              : <p className="form-error">Tekoäly ei ole käytössä: palvelimelta puuttuu ANTHROPIC_API_KEY. Ohjeet ovat tiedostossa DEPLOYMENT.md.</p>}
            <p className="hint">Asiakkaiden tietoja ei käytetä mallien koulutukseen (Anthropicin kaupalliset ehdot). Jokainen kutsu kirjataan yrityksen tekoälylokiin.</p>
          </section>
          <section className="panel">
            <h2>Toiminnot</h2>
            <table className="platform-table">
              <thead><tr><th>Toiminto</th><th>Malli</th><th>Tarkkuus</th><th>Krediitit</th><th>Ohje</th><th>Käytössä</th><th></th></tr></thead>
              <tbody>
                {d.features.map((f) => (
                  <tr key={f.feature}>
                    <td>{AI_FEATURE_LABEL[f.feature] ?? f.feature}</td>
                    <td>{f.model}{f.customModel ? " *" : ""}</td>
                    <td>{f.effort}{f.customEffort ? " *" : ""}</td>
                    <td>{f.credits}</td>
                    <td>{f.customPrompt ? "Muokattu" : "Oletus"}</td>
                    <td>
                      <label className="check-label"><input type="checkbox" checked={f.enabled} disabled={saving}
                        onChange={(event) => void save(f.feature, { enabled: event.target.checked })} /> <span className="sr-only">{AI_FEATURE_LABEL[f.feature]} käytössä</span></label>
                    </td>
                    <td><button type="button" className="link-button" onClick={() => setEditing(f)}>Muokkaa</button></td>
                  </tr>
                ))}
              </tbody>
            </table>
            <p className="hint">* poikkeaa oletuksesta. Tyhjä kenttä palauttaa oletuksen.</p>
          </section>
          <section className="panel">
            <h2>Käyttö tässä kuussa</h2>
            {d.usage.length === 0 ? <p className="hint">Ei vielä käyttöä tässä kuussa.</p> : (
              <table className="platform-table">
                <thead><tr><th>Yritys</th><th>Kutsuja</th><th>Kulut</th><th>Kiintiö</th><th>Hyväksytty / hylätty</th><th></th></tr></thead>
                <tbody>
                  {d.usage.map((row) => (
                    <tr key={row.tenantId ?? 0}>
                      <td>{row.companyName}</td><td>{row.runs}</td><td>{formatEuro(row.costEur)}</td>
                      <td>{row.limitEur == null ? "–" : formatEuro(row.limitEur)}</td><td>{row.accepted} / {row.rejected}</td>
                      <td>{row.tenantId != null && <button type="button" className="link-button" onClick={() => setLimitFor(row)}>Muuta kiintiötä</button>}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </section>
          {error && !editing && <p className="form-error">{error}</p>}
        </>
      )}
      {editing && (
        <Editor title={AI_FEATURE_LABEL[editing.feature] ?? editing.feature} kicker="Tekoäly" submitLabel="Tallenna" saving={saving} error={error}
          onClose={() => setEditing(null)} onSubmit={(event) => {
            event.preventDefault();
            const form = new FormData(event.currentTarget);
            void save(editing.feature, { model: String(form.get("model") ?? ""), effort: String(form.get("effort") ?? ""), prompt: String(form.get("prompt") ?? ""),
              credits: Number(form.get("credits") ?? editing.credits) });
          }}>
          <Field label="Malli (tyhjä = oletus)"><input name="model" defaultValue={editing.customModel ? editing.model : ""} placeholder={editing.customModel ? "" : editing.model} /></Field>
          <Field label="Tarkkuus">
            <select name="effort" defaultValue={editing.customEffort ? editing.effort : ""}>
              <option value="">Oletus ({editing.customEffort ? "" : editing.effort})</option>
              {["low", "medium", "high", "xhigh", "max"].map((effort) => <option key={effort} value={effort}>{effort}</option>)}
            </select>
          </Field>
          <Field label="Krediittejä luonnosta kohden (asiakkaan hinta; kuvista +1 työraportissa ja tarjouksessa)"><input name="credits" type="number" min={0} max={50} defaultValue={editing.credits} /></Field>
          <Field label="Ohje mallille (tyhjä = oletus)"><textarea name="prompt" className="ai-prompt" defaultValue={editing.prompt} /></Field>
          <p className="hint">Luonnoksen rakenne on kiinteä, koska sovellus lukee sen. Ohjeella voi muuttaa sävyä, pituutta ja painotuksia.</p>
        </Editor>
      )}
      {limitFor && (
        <Editor title={`Kiintiö: ${limitFor.companyName}`} kicker="Tekoäly" submitLabel="Tallenna" saving={saving} error={error}
          onClose={() => setLimitFor(null)} onSubmit={(event) => {
            event.preventDefault();
            const raw = String(new FormData(event.currentTarget).get("limit") ?? "").trim().replace(",", ".");
            setSaving(true);
            setError("");
            void request("PUT", `/platform/tenants/${limitFor.tenantId}/ai-limit`, { limitEur: raw === "" ? null : Number(raw) })
              .then(async () => { setLimitFor(null); await data.reload(); })
              .catch((reason) => setError(reason instanceof Error ? reason.message : "Tallennus epäonnistui"))
              .finally(() => setSaving(false));
          }}>
          <Field label="Kuukausikiintiö euroina (tyhjä = oletus)"><input name="limit" inputMode="decimal" defaultValue={limitFor.limitEur ?? ""} /></Field>
        </Editor>
      )}
    </div>
  );
}

const PLAN_LABEL: Record<string, string> = { TRIAL: "Kokeilu", PERUS: "Perus", PRO: "Pro", YRITYS: "Yritys", OMA_PALVELIN: "Oma palvelin" };

/** Sets a company's plan, for example a negotiated deal or a longer trial. */
function PlanPicker({ tenantId, plan, onChanged }: { tenantId: number; plan: string; onChanged: () => void }) {
  const [value, setValue] = useState(plan);
  const [trialEnds, setTrialEnds] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  return (
    <form className="inline-add plan-picker" onSubmit={(event) => {
      event.preventDefault();
      setBusy(true);
      setError("");
      void request("PUT", `/platform/tenants/${tenantId}/plan`, { plan: value, trialEndsAt: value === "TRIAL" && trialEnds ? new Date(`${trialEnds}T23:59:00`).toISOString() : null })
        .then(onChanged, (reason) => setError(reason instanceof Error ? reason.message : "Tallennus epäonnistui"))
        .finally(() => setBusy(false));
    }}>
      <label htmlFor={`plan-${tenantId}`}>Vaihda paketti</label>
      <select id={`plan-${tenantId}`} value={value} onChange={(event) => setValue(event.target.value)}>
        {Object.entries(PLAN_LABEL).map(([key, label]) => <option key={key} value={key}>{label}</option>)}
      </select>
      {value === "TRIAL" && <><label htmlFor={`trial-${tenantId}`}>Kokeilu päättyy</label><input id={`trial-${tenantId}`} type="date" value={trialEnds} onChange={(event) => setTrialEnds(event.target.value)} /></>}
      <button type="submit" className="ghost-button" disabled={busy}>Tallenna</button>
      {error && <span className="form-error">{error}</span>}
    </form>
  );
}

type CompanyMonth = { tenantId: number; company: string; plan: string; interval: string; users: number; planFee: number; extraUsers: number; aiPacks: number;
  aiTopups: number; total: number; aiCost: number; margin: number };

/** Each company's billing for a month: plan, extra users, AI packs and top-ups, our AI cost and the margin. */
function PlatformBilling() {
  const [month, setMonth] = useState(() => new Date().toISOString().slice(0, 7));
  const data = useData<CompanyMonth[]>(`/platform/billing?month=${month}`);
  const [error, setError] = useState("");
  const rows = data.data ?? [];
  const sum = (pick: (row: CompanyMonth) => number) => rows.reduce((total, row) => total + pick(row), 0);
  async function download() {
    setError("");
    try {
      const url = await fileBlobUrl(`/platform/billing.csv?month=${month}`);
      const link = document.createElement("a");
      link.href = url;
      link.download = `laskutus-${month}.csv`;
      link.click();
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : "Lataus epäonnistui");
    }
  }
  return (
    <section className="panel">
      <div className="hub-card-head">
        <h2>Laskutus</h2>
        <div className="inline-add">
          <label htmlFor="billing-month">Kuukausi</label>
          <input id="billing-month" type="month" value={month} onChange={(event) => setMonth(event.target.value)} />
          <button type="button" className="ghost-button" onClick={() => void download()}>Lataa CSV</button>
        </div>
      </div>
      <p className="hint">Asiakkaiden kuukausilaskut paketin, lisäkäyttäjien ja tekoälyn lisäostojen mukaan, ja oma tekoälykulumme. Lasku lähetetään asiakkaalle tämän mukaan.</p>
      <StateMessage loading={data.loading && !data.data} error={data.error} onRetry={() => void data.reload()} />
      {rows.length > 0 && (
        <div className="table-scroll">
          <table className="platform-table">
            <thead><tr><th>Yritys</th><th>Paketti</th><th>Käyttäjät</th><th>Paketti €</th><th>Lisäkäyttäjät €</th><th>AI-ostot €</th><th>Yhteensä</th><th>AI-kulu</th><th>Kate</th></tr></thead>
            <tbody>
              {rows.map((row) => (
                <tr key={row.tenantId}>
                  <td>{row.company}</td><td>{row.plan}{row.interval === "YEARLY" ? " (vuosi)" : ""}</td><td>{row.users}</td>
                  <td>{formatEuro(row.planFee)}</td><td>{formatEuro(row.extraUsers)}</td><td>{formatEuro(row.aiPacks + row.aiTopups)}</td>
                  <td><b>{formatEuro(row.total)}</b></td><td>{formatEuro(row.aiCost)}</td><td className={row.margin < 0 ? "form-error" : ""}>{formatEuro(row.margin)}</td>
                </tr>
              ))}
            </tbody>
            <tfoot><tr><th>Yhteensä</th><th></th><th>{sum((r) => r.users)}</th><th>{formatEuro(sum((r) => r.planFee))}</th><th>{formatEuro(sum((r) => r.extraUsers))}</th>
              <th>{formatEuro(sum((r) => r.aiPacks + r.aiTopups))}</th><th>{formatEuro(sum((r) => r.total))}</th><th>{formatEuro(sum((r) => r.aiCost))}</th><th>{formatEuro(sum((r) => r.margin))}</th></tr></tfoot>
          </table>
        </div>
      )}
      {error && <p className="form-error">{error}</p>}
    </section>
  );
}
