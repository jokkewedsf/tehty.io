"use client";

import { ROLE_LABEL, isOwner, isReadOnly, normalizeRole, seesOfficeData } from "@/lib/roles";
import { FormEvent, useEffect, useState } from "react";
import { Bell, CalendarDays, CheckCircle2, ClipboardList, Clock3, FileText, FolderKanban, LayoutDashboard, Menu, Moon, Package, ReceiptText, Search, Settings, Shield, Sun, UserCog, Users, X } from "lucide-react";
import { type AddressOwner, currentSession, fetchAddressOwner, resetDemoCompany, startSupportLoginFromUrl, isDemoMode, login, logout, resetDemoData, signUp, updateSessionCompany } from "@/lib/api";
import type { Session } from "@/lib/types";
import { MyDay } from "./field-sheet";
import { UsersView } from "./users-view";
import { PlatformView } from "./platform-view";
import { GuidedTour } from "./guided-tour";
import { OfflineStatus, useServiceWorker } from "./offline-status";
import { useData } from "@/lib/use-data";
import type { Company } from "@/lib/types";
import { PurchasesView } from "./purchases-view";
import { Customers, Invoices, Jobs, Materials, Overview, Quotes, Schedule, Settings as SettingsView, Tasks } from "./modules";
import { HoursView } from "./hours-view";
import { ReportsView } from "./reports-view";

const NAV = [
  { id: "Koti", icon: LayoutDashboard },
  { id: "Asiakkaat", icon: Users },
  { id: "Tarjoukset", icon: FileText },
  { id: "Työt", icon: FolderKanban },
  { id: "Aikataulu", icon: CalendarDays },
  { id: "Oma päivä", icon: ClipboardList },
  { id: "Tehtävät", icon: CheckCircle2 },
  { id: "Tunnit", icon: Clock3 },
  { id: "Materiaalit", icon: Package },
  { id: "Laskut", icon: FileText },
  { id: "Raportit", icon: LayoutDashboard },
  { id: "Asetukset", icon: Settings },
];

/** Sections that show the company's sales and finances. */
const ADMIN_ONLY = ["Tarjoukset", "Laskut", "Raportit"];

export function KenttaApp() {
  const [ready, setReady] = useState(false);
  const [session, setSession] = useState<Session | null>(null);
  const [section, setSection] = useState("Koti");
  const [search, setSearch] = useState("");
  const [dark, setDark] = useState(false);
  const [open, setOpen] = useState(false);
  const [demoVersion, setDemoVersion] = useState(0);
  const [focusJob, setFocusJob] = useState<number | null>(null);
  const [touring, setTouring] = useState(false);
  useServiceWorker();
  const [resetting, setResetting] = useState(false);
  const company_ = useData<Company>(session?.mode === "api" ? "/company" : null);
  // A demo opens with the guided tour the first time.
  useEffect(() => {
    if (!session?.demo) return;
    const key = `kentta-tour-${session.tenantId}`;
    if (!localStorage.getItem(key)) {
      localStorage.setItem(key, "shown");
      setTouring(true);
    }
  }, [session?.demo, session?.tenantId]);

  useEffect(() => {
    // A support login opened from the platform panel replaces any session in this tab.
    void startSupportLoginFromUrl()
      .then((support) => setSession(support ?? currentSession()))
      .catch(() => setSession(currentSession()))
      .finally(() => setReady(true));
  }, []);

  if (!ready) {
    return <main className="app-shell"><div className="login-screen"><div className="login-card"><h1>Kenttä</h1><p>Ladataan…</p></div></div></main>;
  }
  if (!session) return <Login onSuccess={setSession} />;

  const company = session.company ?? "Nordic Service Oy";
  const canManageUsers = session.mode === "api" && isOwner(session.role);
  // Office data (quotes, invoices, purchases, reports) is for owner, office and read-only users.
  const isAdmin = seesOfficeData(session.role);
  const readOnly = isReadOnly(session.role);
  // Field workers get their work tools; sales and finances are for admins.
  // Purchase invoices go right after sales invoices in the menu.
  const withPurchases = isAdmin
    ? NAV.flatMap((item) => item.id === "Laskut" ? [item, { id: "Ostolaskut", icon: ReceiptText }] : [item])
    : NAV.filter((item) => !ADMIN_ONLY.includes(item.id));
  const withUsers = canManageUsers ? [...withPurchases, { id: "Käyttäjät", icon: UserCog }] : withPurchases;
  const nav = session.platformAdmin ? [...withUsers, { id: "Ylläpito", icon: Shield }] : withUsers;

  const refreshDemo = () => {
    resetDemoData();
    setDemoVersion((value) => value + 1);
    setSection("Koti");
  };

  return (
    <div className={dark ? "app-frame dark-mode" : "app-frame"}>
      {session.mode === "demo" && (
        <div className="demo-banner">
          <span>Demo-tila: tiedot tallentuvat vain selaimeesi</span>
          <button type="button" onClick={refreshDemo}>Palauta demotiedot</button>
        </div>
      )}
      {session.url && typeof window !== "undefined" && window.location.origin !== session.url && (
        <div className="readonly-banner" role="status">Yrityksesi oma osoite on <a href={session.url}>{session.url}</a>. Käytä sitä jatkossa.</div>
      )}
      {session.mode === "api" && <OfflineStatus userId={session.userId} onSent={() => setDemoVersion((value) => value + 1)} />}
      {session.demo && (
        <div className="demo-company-banner" role="status">
          <span><b>DEMO</b> Esittelyympäristö: kaikki tiedot ovat keksittyjä.{session.demoExpiresAt ? ` Voimassa ${new Date(session.demoExpiresAt).toLocaleDateString("fi-FI")} asti.` : ""}</span>
          <span className="demo-actions">
            <button type="button" onClick={() => setTouring(true)}>Esittelykierros</button>
            <button type="button" disabled={resetting} onClick={() => {
              if (!window.confirm("Palautetaanko demo alkutilaan? Tekemäsi muutokset poistuvat.")) return;
              setResetting(true);
              void resetDemoCompany().then((next) => { setSession(next); setSection("Koti"); setDemoVersion((value) => value + 1); })
                .catch((reason: unknown) => window.alert(reason instanceof Error ? reason.message : "Palautus epäonnistui"))
                .finally(() => setResetting(false));
            }}>{resetting ? "Palautetaan…" : "Palauta alkutilanne"}</button>
          </span>
        </div>
      )}
      {touring && <GuidedTour onNavigate={setSection} onClose={() => setTouring(false)} />}
      {session.impersonatedBy && (
        <div className="support-banner" role="alert">
          <span><b>Tukitila:</b> olet kirjautunut käyttäjänä {session.name} ({session.email}). Kaikki toimet kirjataan tapahtumalokiin nimelläsi {session.impersonatedBy}.</span>
          <button type="button" onClick={() => { logout(); setSession(null); window.close(); }}>Lopeta tukitila</button>
        </div>
      )}
      {readOnly && (
        <div className="readonly-banner" role="status">Sinulla on lukuoikeus: voit katsoa tietoja, mutta et muuttaa niitä.</div>
      )}
      <main className="app-shell">
        <aside className={open ? "sidebar sidebar-open" : "sidebar"}>
          <div className="brand-row">
            {/* eslint-disable-next-line @next/next/no-img-element -- the logo is a data URL; nothing to optimise */}
            {company_.data?.logoDataUrl ? <img className="logo company-logo" src={company_.data.logoDataUrl} alt="" /> : <Logo />}
            <div><strong>Kenttä</strong><span>{company}</span></div>
            <button className="icon-button mobile-close" type="button" onClick={() => setOpen(false)} aria-label="Sulje valikko"><X size={18} /></button>
          </div>
          <div className="workspace-switcher"><div className="workspace-avatar">{company.charAt(0).toUpperCase()}</div><div><small>Yritys</small><b>{company}</b></div></div>
          <nav className="nav-list" aria-label="Päävalikko">
            {nav.map(({ id, icon: Icon }) => (
              <button className={section === id ? "nav-item active" : "nav-item"} type="button" key={id} onClick={() => { setSection(id); setOpen(false); }}>
                <Icon size={18} strokeWidth={1.75} /><span>{id}</span>
              </button>
            ))}
          </nav>
          <div className="sidebar-footer">
            <div className="user-row"><div className="user-avatar">{initials(session.name)}</div><div><b>{session.name}</b><span>{ROLE_LABEL[normalizeRole(session.role)]}</span></div></div>
          </div>
        </aside>
        {open && <button className="sidebar-scrim" type="button" onClick={() => setOpen(false)} aria-label="Sulje valikko" />}
        <section className="content-shell">
          <header className="topbar">
            <button className="icon-button mobile-menu" type="button" onClick={() => setOpen(true)} aria-label="Avaa valikko"><Menu size={20} /></button>
            <div className="breadcrumbs"><span>{company}</span><b>/</b><strong>{section}</strong></div>
            <div className="topbar-actions">
              <label className="search-box"><Search size={16} /><input value={search} onChange={(event) => setSearch(event.target.value)} placeholder="Hae" aria-label="Hae" /></label>
              <button className="icon-button" type="button" aria-label="Ilmoitukset"><Bell size={18} /></button>
              <button className="theme-button" type="button" onClick={() => setDark((value) => !value)} aria-label="Vaihda teema">{dark ? <Sun size={16} /> : <Moon size={16} />}</button>
              <button className="ghost-button" type="button" onClick={() => { logout(); setSession(null); }}>Kirjaudu ulos</button>
            </div>
          </header>
          <div key={`${session.mode}-${demoVersion}`}>
            {section === "Koti" && <Overview onOpen={setSection} userName={session.name} isAdmin={isAdmin} />}
            {section === "Asiakkaat" && <Customers search={search} />}
            {section === "Tarjoukset" && isAdmin && <Quotes search={search} />}
            {section === "Työt" && <Jobs search={search} focusId={focusJob} isAdmin={isAdmin} />}
            {section === "Aikataulu" && <Schedule search={search} onOpenJob={(id) => { setFocusJob(id); setSection("Työt"); }} />}
            {section === "Oma päivä" && <MyDay session={session} focusId={null} isAdmin={isAdmin} />}
            {section === "Tehtävät" && <Tasks search={search} />}
            {section === "Tunnit" && <HoursView isAdmin={isAdmin} userId={session.userId} />}
            {section === "Materiaalit" && <Materials search={search} />}
            {section === "Laskut" && isAdmin && <Invoices search={search} />}
            {section === "Ostolaskut" && isAdmin && <PurchasesView search={search} />}
            {section === "Raportit" && isAdmin && <ReportsView onOpenJob={(id) => { setFocusJob(id); setSection("Työt"); }} />}
            {section === "Asetukset" && <SettingsView canEdit={isOwner(session.role)} showAddress={session.mode === "api" && isOwner(session.role)} onSaved={(saved) => setSession(updateSessionCompany(saved.name))} />}
            {section === "Käyttäjät" && canManageUsers && <UsersView currentUserId={session.userId} />}
            {section === "Ylläpito" && session.platformAdmin && <PlatformView />}
          </div>
        </section>
      </main>
      <nav className="tabbar" aria-label="Pikavalikko">
        {[{ id: "Koti", icon: LayoutDashboard }, { id: "Oma päivä", icon: ClipboardList }, { id: "Työt", icon: FolderKanban }, isAdmin ? { id: "Laskut", icon: FileText } : { id: "Tunnit", icon: Clock3 }, { id: "Lisää", icon: Menu }].map(({ id, icon: Icon }) => (
          <button className={section === id ? "active" : ""} type="button" key={id} onClick={() => id === "Lisää" ? setOpen(true) : setSection(id)}>
            <Icon size={18} strokeWidth={1.75} />{id}
          </button>
        ))}
      </nav>
    </div>
  );
}

function Logo() {
  return (
    <svg className="logo" viewBox="0 0 32 32" aria-hidden="true">
      <rect width="32" height="32" rx="8" fill="#127a52" />
      <path d="M8.5 24V8h8a5.2 5.2 0 0 1 0 10.4H8.5" fill="none" stroke="#ffffff" strokeWidth="2.2" />
      <path d="M15.5 16.2 23.5 24" stroke="#ffffff" strokeWidth="2.2" />
    </svg>
  );
}

function Login({ onSuccess }: { onSuccess: (session: Session) => void }) {
  const [mode, setMode] = useState<"login" | "signup">("login");
  // Demo credentials are shown only when there is no server (the portfolio demo).
  const [demo, setDemo] = useState<boolean | null>(null);
  // At a company's own address the login page carries its name and offers no sign-up.
  const [owner, setOwner] = useState<AddressOwner>({ kind: "ROOT" });
  useEffect(() => {
    void isDemoMode().then(setDemo);
    void fetchAddressOwner().then(setOwner);
  }, []);
  // One key per sign-up form: sending it again returns the company already created.
  const [signUpKey] = useState(() => (typeof crypto !== "undefined" && "randomUUID" in crypto
    ? crypto.randomUUID() : `${Date.now()}-${Math.random().toString(36).slice(2)}`));
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(false);
  const submit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    const value = (name: string) => String(form.get(name) || "");
    setLoading(true);
    setError("");
    try {
      if (mode === "login") {
        onSuccess(await login(value("email"), value("password")));
      } else {
        if (value("password") !== value("password2")) throw new Error("Salasanat eivät täsmää");
        onSuccess(await signUp({
          companyName: value("companyName"),
          businessId: value("businessId"),
          firstName: value("firstName"),
          lastName: value("lastName"),
          email: value("email"),
          password: value("password"),
        }, signUpKey));
      }
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : "Kirjautuminen epäonnistui");
    } finally {
      setLoading(false);
    }
  };
  const switchTo = (next: "login" | "signup") => { setMode(next); setError(""); };
  return (
    <main className="app-shell login-shell">
      <div className="login-screen">
        <div className="login-card">
          <Logo />
          <h1>{owner.kind === "TENANT" ? owner.name : "Kenttä"}</h1>
          {owner.kind === "UNKNOWN" ? (
            <p className="form-error">Tässä osoitteessa ei ole yritystä. Tarkista osoite yritykseltäsi.</p>
          ) : mode === "login" ? (
            <>
              <p>{owner.kind === "TENANT" ? "Kirjaudu yrityksesi Kenttään." : "Työmaat, tunnit, kustannukset ja laskut yhdessä."}</p>
              <form className="login-form" key={String(demo)} onSubmit={(event) => void submit(event)}>
                <label>Sähköposti<input name="email" type="email" autoComplete="username" defaultValue={demo ? "admin@demo.local" : ""} required /></label>
                <label>Salasana<input name="password" type="password" autoComplete="current-password" defaultValue={demo ? "admin123" : ""} required /></label>
                {error && <p className="form-error">{error}</p>}
                <button className="primary-button" type="submit" disabled={loading}>{loading ? "Kirjaudutaan…" : "Kirjaudu sisään"}</button>
              </form>
              {demo && <small className="demo-note">Demo: admin@demo.local / admin123. Tiedot tallentuvat vain selaimeesi.</small>}
              {demo === false && owner.kind === "ROOT" && <p className="login-switch">Uusi asiakas? <button type="button" className="link-button" onClick={() => switchTo("signup")}>Luo yritystili</button></p>}
            </>
          ) : (
            <>
              <p>Luo yrityksellesi tili. Sinusta tulee tilin omistaja, ja yritys saa oman osoitteen.</p>
              <form className="login-form" onSubmit={(event) => void submit(event)}>
                <label>Yrityksen nimi<input name="companyName" autoComplete="organization" required /></label>
                <label>Y-tunnus<input name="businessId" placeholder="1234567-8" pattern="\d{7}-\d" required /></label>
                <label>Etunimi<input name="firstName" autoComplete="given-name" required /></label>
                <label>Sukunimi<input name="lastName" autoComplete="family-name" required /></label>
                <label>Sähköposti<input name="email" type="email" autoComplete="email" required /></label>
                <label>Salasana (vähintään 10 merkkiä)<input name="password" type="password" autoComplete="new-password" minLength={10} required /></label>
                <label>Salasana uudelleen<input name="password2" type="password" autoComplete="new-password" minLength={10} required /></label>
                {error && <p className="form-error">{error}</p>}
                <button className="primary-button" type="submit" disabled={loading}>{loading ? "Luodaan…" : "Luo tili"}</button>
              </form>
              <p className="login-switch">Onko sinulla jo tili? <button type="button" className="link-button" onClick={() => switchTo("login")}>Kirjaudu sisään</button></p>
            </>
          )}
        </div>
      </div>
    </main>
  );
}

function initials(name: string) {
  return name.split(" ").map((part) => part[0]).join("").slice(0, 2).toUpperCase();
}
