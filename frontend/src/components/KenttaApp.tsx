"use client";

import { ROLE_LABEL, isOwner, isReadOnly, normalizeRole, seesOfficeData } from "@/lib/roles";
import { FormEvent, useEffect, useState } from "react";
import { CalendarCheck2, ClipboardList, FileText, FolderKanban, LayoutDashboard, Menu, Receipt, Search, Settings, Shield, Smartphone, Sparkles, Users, X } from "lucide-react";
import { UserMenu } from "./user-menu";
import { ConnectPhone, NativeServerLine } from "./connect-phone";
import { followCompanyAddress, isNativeApp, listenForCompanyLinks, pushToken, registerPush } from "@/lib/native";
import { type AddressOwner, currentSession, fetchAddressOwner, resetDemoCompany, startSupportLoginFromUrl, isDemoMode, login, logout, request, resetDemoData, signUp, updateSessionCompany } from "@/lib/api";
import type { Session } from "@/lib/types";
import { MyDay } from "./field-sheet";
import { UsersView } from "./users-view";
import { PlatformView } from "./platform-view";
import { GuidedTour } from "./guided-tour";
import { I18nProvider, LanguagePicker, useI18n } from "@/lib/i18n";
import { groupOf, visibleGroups, type GroupId, type Section } from "@/lib/navigation";
import { OfflineStatus, useServiceWorker } from "./offline-status";
import { useData } from "@/lib/use-data";
import type { Company } from "@/lib/types";
import { PurchasesView } from "./purchases-view";
import { ContractsView } from "./contracts-view";
import { ResourcesView } from "./resources-view";
import { StockView } from "./stock-view";
import { AgreementSettings } from "./agreement-view";
import { WorkClock } from "./work-clock";
import { Attention } from "./attention";
import { PortalSettings } from "./portal-settings";
import { QuoteFollowUpSettings } from "./quote-options";
import { BookkeepingCard } from "./bookkeeping-card";
import { SettingsBack, SettingsHome, SettingsTopicPage, topicsFor } from "./settings-home";
import { Customers, Invoices, Jobs, Materials, Overview, Schedule, Settings as SettingsView, Tasks } from "./modules";
import { HoursView } from "./hours-view";
import { HomeExtras } from "./getting-started";
import { BoardsView } from "./boards-view";
import { CalendarView } from "./calendar-view";
import { FormTemplatesView } from "./form-templates-view";
import { AiUsageView } from "./ai-usage-view";
import { ImportView } from "./import-view";
import { MapView } from "./map-view";
import { DeveloperView } from "./developer-view";
import { PayView } from "./workforce-view";
import { InvoicingSettings, WorkSettings } from "./company-settings";
import { PrivacyCard } from "./privacy-card";
import { setJobStatusNames } from "@/lib/labels";
import type { CompanySettings } from "@/lib/company-settings";
import { IntegrationsView } from "./integrations-view";
import { BillingView } from "./billing-view";
import { TrialBanner } from "./trial-banner";
import { QuotesPipeline } from "./quotes-pipeline";
import { ReportsView } from "./reports-view";

const GROUP_ICONS: Record<GroupId, typeof LayoutDashboard> = {
  home: LayoutDashboard, day: ClipboardList, work: FolderKanban, customers: Users, money: FileText, settings: Settings, platform: Shield,
};

/** Pages that show the company's sales and finances: owner, office and read-only users. */
const OFFICE_ONLY: Section[] = ["Tarjoukset", "Sopimukset", "Laskut", "Ostolaskut", "Raportit", "Lomakepohjat", "Tekoäly", "Tuonti", "Paketti", "Kartta", "Integraatiot"];

export function KenttaApp() {
  return <I18nProvider><App /></I18nProvider>;
}

function App() {
  const { t } = useI18n();
  const [ready, setReady] = useState(false);
  const [session, setSession] = useState<Session | null>(null);
  const [section, setSection] = useState("Koti");
  // Asetukset: null is the list of topics; otherwise the topic open on the Asetukset page.
  const [settingsPart, setSettingsPart] = useState<string | null>(null);
  const [search, setSearch] = useState("");
  const [dark, setDark] = useState(false);
  const [open, setOpen] = useState(false);
  const [demoVersion, setDemoVersion] = useState(0);
  const [focusJob, setFocusJob] = useState<number | null>(null);
  const [touring, setTouring] = useState(false);
  const [connectingPhone, setConnectingPhone] = useState(false);
  const [calendarResult, setCalendarResult] = useState<string | null>(null);
  useServiceWorker();
  const [resetting, setResetting] = useState(false);
  const company_ = useData<Company>(session?.mode === "api" ? "/company" : null);
  // The company's own job status names, used wherever a status is shown.
  const companySettings = useData<CompanySettings>(session ? "/company/settings" : null);
  if (companySettings.data) setJobStatusNames(companySettings.data.jobs.statusLabels);
  // Native app: company links open the app; once logged in, this phone gets notifications.
  useEffect(() => { void listenForCompanyLinks(); }, []);
  useEffect(() => {
    if (!session || session.mode !== "api" || !isNativeApp()) return;
    void registerPush((platform, token) => request("POST", "/me/devices", { platform, token }),
      (jobId) => { setFocusJob(jobId); setSection("Työt"); }).catch(() => undefined);
  }, [session]);
  // Back from connecting Google or Outlook (?kalenteri=ok|peruttu|virhe): open the calendar page.
  useEffect(() => {
    if (!session) return;
    const params = new URLSearchParams(window.location.search);
    const result = params.get("kalenteri");
    if (!result) return;
    setCalendarResult(result);
    setSection("Kalenteri");
    params.delete("kalenteri");
    window.history.replaceState(null, "", `${window.location.pathname}${params.size ? `?${params}` : ""}${window.location.hash}`);
  }, [session]);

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
    return <main className="app-shell"><div className="login-screen"><div className="login-card"><h1>Kenttä</h1><p>{t("shell.loading")}</p></div></div></main>;
  }
  // In the native app, a login at the main address continues at the company's own address.
  if (!session) return <Login onSuccess={(next) => { if (!followCompanyAddress(next.url)) setSession(next); }} />;

  const company = session.company ?? "Nordic Service Oy";
  const canManageUsers = session.mode === "api" && isOwner(session.role);
  // Office data (quotes, invoices, purchases, reports) is for owner, office and read-only users.
  const isAdmin = seesOfficeData(session.role);
  const readOnly = isReadOnly(session.role);
  // Field workers get their work tools; sales and finances are for the office.
  const allowed = (page: Section) => {
    if ((page === "Paketti" || page === "Tuonti" || page === "Integraatiot") && session.mode !== "api") return false;
    if (page === "Rajapinta") return session.role === "OWNER";
    if (page === "Palkat") return session.role === "OWNER" || session.role === "OFFICE";
    if (OFFICE_ONLY.includes(page)) return isAdmin;
    if (page === "Käyttäjät") return canManageUsers;
    if (page === "Ylläpito") return Boolean(session.platformAdmin);
    return true;
  };
  const groups = visibleGroups(allowed);
  const settingsTopics = topicsFor(allowed, isAdmin, isOwner(session.role), (part) => ["company", "pricing", "privacy"].includes(part) || isAdmin);
  const openTopic = settingsTopics.find((topic) => topic.section === "Asetukset" && topic.part === settingsPart) ?? null;
  const currentGroup = groupOf(groups, section as Section);
  const openGroup = (id: GroupId) => {
    const group = groups.find((candidate) => candidate.id === id);
    if (group) setSection(group.sections[0]);
    setSettingsPart(null);
    setOpen(false);
  };

  const refreshDemo = () => {
    resetDemoData();
    setDemoVersion((value) => value + 1);
    setSection("Koti");
  };

  return (
    <div className={dark ? "app-frame dark-mode" : "app-frame"}>
      <a className="skip-link" href="#sisalto">{t("shell.skip")}</a>
      {session.mode === "demo" && (
        <div className="demo-banner">
          <span>{t("shell.browserDemo")}</span>
          <button type="button" onClick={refreshDemo}>{t("shell.browserDemoReset")}</button>
        </div>
      )}
      {session.url && typeof window !== "undefined" && window.location.origin !== session.url && (
        <div className="readonly-banner" role="status">{t("shell.ownAddress")} <a href={session.url}>{session.url}</a>. {t("shell.ownAddressUse")}</div>
      )}
      {session.mode === "api" && <OfflineStatus userId={session.userId} onSent={() => setDemoVersion((value) => value + 1)} />}
      {session.mode === "api" && isAdmin && !session.demo && <TrialBanner onOpen={() => setSection("Paketti")} />}
      {session.demo && (
        <div className="demo-company-banner" role="status">
          <span><b>DEMO</b> {t("shell.demo")}{session.demoExpiresAt ? ` ${t("shell.demoValid", { date: new Date(session.demoExpiresAt).toLocaleDateString("fi-FI") })}` : ""}</span>
          <span className="demo-actions">
            <button type="button" onClick={() => setTouring(true)}>{t("shell.demoTour")}</button>
            <button type="button" disabled={resetting} onClick={() => {
              if (!window.confirm(t("shell.demoResetConfirm"))) return;
              setResetting(true);
              void resetDemoCompany().then((next) => { setSession(next); setSection("Koti"); setDemoVersion((value) => value + 1); })
                .catch((reason: unknown) => window.alert(reason instanceof Error ? reason.message : "Palautus epäonnistui"))
                .finally(() => setResetting(false));
            }}>{resetting ? t("shell.demoResetting") : t("shell.demoReset")}</button>
          </span>
        </div>
      )}
      {connectingPhone && <ConnectPhone onClose={() => setConnectingPhone(false)} />}
      {touring && <GuidedTour onNavigate={setSection} onClose={() => setTouring(false)} />}
      {session.impersonatedBy && (
        <div className="support-banner" role="alert">
          <span>{t("shell.support", { name: session.name, email: session.email, admin: session.impersonatedBy })}</span>
          <button type="button" onClick={() => { logout(); setSession(null); window.close(); }}>{t("shell.supportEnd")}</button>
        </div>
      )}
      {readOnly && (
        <div className="readonly-banner" role="status">{t("shell.readOnly")}</div>
      )}
      <main className="app-shell">
        <aside className={open ? "sidebar sidebar-open" : "sidebar"}>
          <div className="brand-row">
            {/* eslint-disable-next-line @next/next/no-img-element -- the logo is a data URL; nothing to optimise */}
            {company_.data?.logoDataUrl ? <img className="logo company-logo" src={company_.data.logoDataUrl} alt="" /> : <Logo />}
            <div><strong>Kenttä</strong></div>
            <button className="icon-button mobile-close" type="button" onClick={() => setOpen(false)} aria-label={t("shell.closeMenu")}><X size={18} /></button>
          </div>
          <div className="workspace-switcher"><div className="workspace-avatar">{company.charAt(0).toUpperCase()}</div><div><small>{t("shell.company")}</small><b>{company}</b></div></div>
          <nav className="nav-list" aria-label={t("nav.main")}>
            {groups.map((group) => {
              const Icon = GROUP_ICONS[group.id];
              const active = currentGroup?.id === group.id;
              return (
                <button className={active ? "nav-item active" : "nav-item"} type="button" key={group.id} aria-current={active ? "page" : undefined} onClick={() => openGroup(group.id)}>
                  <Icon size={18} strokeWidth={1.75} aria-hidden="true" /><span>{t(group.label)}</span>
                </button>
              );
            })}
          </nav>
          <div className="sidebar-footer">
            <UserMenu name={session.name} role={ROLE_LABEL[normalizeRole(session.role)]} dark={dark} onToggleDark={() => setDark((value) => !value)}
              onLogout={() => {
                const token = pushToken();
                const done = () => { logout(); setSession(null); };
                if (token && isNativeApp()) void request("DELETE", `/me/devices?token=${encodeURIComponent(token)}`).catch(() => undefined).finally(done);
                else done();
              }}
              onConnectPhone={!isNativeApp() ? () => setConnectingPhone(true) : undefined} />
          </div>
        </aside>
        {open && <button className="sidebar-scrim" type="button" onClick={() => setOpen(false)} aria-label="Sulje valikko" />}
        <section className="content-shell">
          <header className="topbar">
            <button className="icon-button mobile-menu" type="button" onClick={() => setOpen(true)} aria-label={t("shell.openMenu")}><Menu size={20} /></button>
            <div className="topbar-title">{currentGroup && currentGroup.sections.length > 1 ? t(currentGroup.label) : t(`section.${section}` as never)}</div>
            <div className="topbar-actions">
              <label className="search-box"><Search size={16} aria-hidden="true" /><input value={search} onChange={(event) => setSearch(event.target.value)} placeholder={t("shell.search")} aria-label={t("shell.search")} /></label>
            </div>
          </header>
          {currentGroup && currentGroup.sections.length > 1 && currentGroup.id !== "settings" && (
            <nav className="subnav" aria-label={t("nav.sections")}>
              {currentGroup.sections.map((page) => (
                <button key={page} type="button" className={section === page ? "active" : ""} aria-current={section === page ? "page" : undefined}
                  onClick={() => setSection(page)}>{t(`section.${page}` as never)}</button>
              ))}
            </nav>
          )}
          <div key={`${session.mode}-${demoVersion}`} id="sisalto" tabIndex={-1}>
            {section === "Koti" && (
              <Overview onOpen={setSection} userName={session.name} isAdmin={isAdmin}>
                <Attention office={session.role === "OWNER" || session.role === "OFFICE"} onOpen={(page) => setSection(page as Section)} />
                {session.role !== "READ_ONLY" && <WorkClock onOpenHours={() => setSection("Tunnit")} />}
                <HomeExtras userId={session.userId} role={session.role} demo={session.mode === "demo" || Boolean(session.demo)}
                  onOpen={(page) => { setSettingsPart(page === "Asetukset" ? "company" : null); setSection(page as Section); }} />
              </Overview>
            )}
            {section === "Asiakkaat" && <Customers search={search} isOffice={isAdmin} />}
            {section === "Varasto" && <StockView isOffice={session.role === "OWNER" || session.role === "OFFICE"} search={search} />}
            {section === "Kalusto" && <ResourcesView canEdit={session.role === "OWNER" || session.role === "OFFICE"} onOpenJob={(id) => { setFocusJob(id); setSection("Työt"); }} />}
            {section === "Sopimukset" && isAdmin && <ContractsView onOpenJob={(id) => { setFocusJob(id); setSection("Työt"); }} />}
            {section === "Tarjoukset" && isAdmin && <QuotesPipeline search={search} />}
            {section === "Työt" && <Jobs search={search} focusId={focusJob} isAdmin={isAdmin} role={session.role} userName={session.name} />}
            {section === "Taulut" && <BoardsView search={search} userId={session.userId} canManage={session.role === "OWNER" || session.role === "OFFICE"} readOnly={isReadOnly(session.role)} />}
            {section === "Lomakepohjat" && <FormTemplatesView canEdit={session.role === "OWNER" || session.role === "OFFICE"} />}
            {section === "Tekoäly" && <AiUsageView />}
            {section === "Tuonti" && <ImportView />}
            {section === "Paketti" && <BillingView />}
            {section === "Integraatiot" && <IntegrationsView isOwner={session.role === "OWNER"} />}
            {section === "Rajapinta" && <DeveloperView />}
            {section === "Palkat" && <PayView isOwner={session.role === "OWNER"} />}
            {section === "Kalenteri" && <CalendarView office={isAdmin} result={calendarResult} />}
            {section === "Kartta" && <MapView onOpenJob={(id) => { setFocusJob(id); setSection("Työt"); }} />}
            {section === "Aikataulu" && <Schedule search={search} onOpenJob={(id) => { setFocusJob(id); setSection("Työt"); }} />}
            {section === "Oma päivä" && <MyDay session={session} focusId={null} isAdmin={isAdmin} />}
            {section === "Tehtävät" && <Tasks search={search} />}
            {section === "Tunnit" && <HoursView isAdmin={isAdmin} userId={session.userId} isOffice={session.role === "OWNER" || session.role === "OFFICE"} canWrite={!readOnly} />}
            {section === "Materiaalit" && <Materials search={search} isOffice={session.role === "OWNER" || session.role === "OFFICE"} />}
            {section === "Laskut" && isAdmin && <Invoices search={search} />}
            {section === "Ostolaskut" && isAdmin && <PurchasesView search={search} />}
            {section === "Raportit" && isAdmin && <ReportsView onOpenJob={(id) => { setFocusJob(id); setSection("Työt"); }} />}
            {settingsTopics.length > 0 && currentGroup?.id === "settings" && !(section === "Asetukset" && !settingsPart) && (
              <SettingsBack onBack={() => { setSection("Asetukset"); setSettingsPart(null); }} />
            )}
            {section === "Asetukset" && !settingsPart && (
              <SettingsHome topics={settingsTopics} company={company} onOpen={(topic) => { setSettingsPart(topic.part ?? null); setSection(topic.section); }} />
            )}
            {section === "Asetukset" && openTopic && (
              <SettingsTopicPage topic={openTopic}>
                {(openTopic.part === "company" || openTopic.part === "pricing") && (
                  <SettingsView part={openTopic.part} canEdit={isOwner(session.role)} showAddress={session.mode === "api" && isOwner(session.role)} onSaved={(saved) => setSession(updateSessionCompany(saved.name))} />
                )}
                {openTopic.part === "invoicing" && <InvoicingSettings canEdit={isOwner(session.role)} />}
                {(openTopic.part === "time" || openTopic.part === "calendar" || openTopic.part === "jobs" || openTopic.part === "messages" || openTopic.part === "permissions" || openTopic.part === "payroll" || openTopic.part === "kinds") && (
                  <WorkSettings only={openTopic.part} canEdit={isOwner(session.role)} />
                )}
                {openTopic.part === "agreement" && <AgreementSettings canEdit={isOwner(session.role)} />}
                {openTopic.part === "quoteFollowUp" && <QuoteFollowUpSettings canEdit={isOwner(session.role)} />}
                {openTopic.part === "portal" && <PortalSettings canEdit={isOwner(session.role)} />}
                {openTopic.part === "bookkeeping" && <BookkeepingCard canInvite={canManageUsers} onInvite={() => { setSettingsPart(null); setSection("Käyttäjät"); }} />}
                {openTopic.part === "privacy" && <PrivacyCard isOwner={session.role === "OWNER"} companyName={session.company ?? ""} />}
              </SettingsTopicPage>
            )}
            {section === "Käyttäjät" && canManageUsers && <UsersView currentUserId={session.userId} />}
            {section === "Ylläpito" && session.platformAdmin && <PlatformView />}
          </div>
        </section>
      </main>
      <nav className="tabbar" aria-label={t("nav.quick")}>
        {groups.filter((group) => ["home", "day", "work", "money"].includes(group.id)).map((group) => {
          const Icon = GROUP_ICONS[group.id];
          const active = currentGroup?.id === group.id;
          return (
            <button className={active ? "active" : ""} type="button" key={group.id} aria-current={active ? "page" : undefined} onClick={() => openGroup(group.id)}>
              <Icon size={18} strokeWidth={1.75} aria-hidden="true" />{t(group.label)}
            </button>
          );
        })}
        <button type="button" onClick={() => setOpen(true)}><Menu size={18} strokeWidth={1.75} aria-hidden="true" />{t("nav.more")}</button>
      </nav>
    </div>
  );
}

function Logo() {
  return (
    <svg className="logo" viewBox="0 0 32 32" aria-hidden="true">
      <rect width="32" height="32" rx="8" fill="#000053" />
      {/* K: an upright and two strokes meeting it, like a path branching on a site plan. */}
      <path d="M10.5 8v16" stroke="#ffffff" strokeWidth="2.6" strokeLinecap="round" />
      <path d="M22 8.5 12.6 16.6" stroke="#ffffff" strokeWidth="2.6" strokeLinecap="round" />
      <path d="M15.6 14.4 22.4 23.5" stroke="#ffffff" strokeWidth="2.6" strokeLinecap="round" />
      <circle cx="22.4" cy="23.5" r="1.9" fill="#e6ff00" />
    </svg>
  );
}

function Login({ onSuccess }: { onSuccess: (session: Session) => void }) {
  const { t } = useI18n();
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
        <aside className="login-brand" aria-hidden="true">
          <div className="login-brand-top"><Logo /><b>Kenttä</b></div>
          <div className="login-brand-body">
            <h2>Työt, tunnit ja laskut yhdessä paikassa.</h2>
            <ul>
              <li><CalendarCheck2 size={18} /> Työt, aikataulu ja kartta toimistolle</li>
              <li><Smartphone size={18} /> Asentajalle oma päivä, tunnit ja kuvat puhelimella</li>
              <li><Receipt size={18} /> Laskut, verkkolaskut ja maksujen seuranta</li>
              <li><Sparkles size={18} /> Tekoäly kirjoittaa raportit ja laskurivit valmiiksi</li>
            </ul>
          </div>
          <p className="login-brand-foot">Suomalainen kenttäpalvelu · Tiedot EU:ssa</p>
        </aside>
        <div className="login-card">
          <Logo />
          <h1>{owner.kind === "TENANT" ? owner.name : "Kenttä"}</h1>
          {owner.kind === "UNKNOWN" ? (
            <p className="form-error">{t("login.unknownAddress")}</p>
          ) : mode === "login" ? (
            <>
              <p>{owner.kind === "TENANT" ? t("login.companyTagline") : t("login.tagline")}</p>
              <form className="login-form" key={String(demo)} onSubmit={(event) => void submit(event)}>
                <label>{t("login.email")}<input name="email" type="email" autoComplete="username" defaultValue={demo ? "admin@demo.local" : ""} required /></label>
                <label>{t("login.password")}<input name="password" type="password" autoComplete="current-password" defaultValue={demo ? "admin123" : ""} required /></label>
                {error && <p className="form-error">{error}</p>}
                <button className="primary-button" type="submit" disabled={loading}>{loading ? t("login.submitting") : t("login.submit")}</button>
              </form>
              {isNativeApp() && <NativeServerLine />}
              {demo && <small className="demo-note">Demo: admin@demo.local / admin123. Tiedot tallentuvat vain selaimeesi.</small>}
              {demo === false && owner.kind === "ROOT" && <p className="login-switch">{t("login.newCustomer")} <button type="button" className="link-button" onClick={() => switchTo("signup")}>{t("login.createAccount")}</button></p>}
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
          <LanguagePicker className="language-picker login-language" />
        </div>
      </div>
    </main>
  );
}

