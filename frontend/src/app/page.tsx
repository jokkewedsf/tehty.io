"use client";

import { useEffect, useState } from "react";
import {
  Activity,
  Bell,
  CalendarDays,
  ChevronDown,
  CircleHelp,
  Clock3,
  FileText,
  FolderKanban,
  LayoutDashboard,
  Menu,
  Moon,
  MoreHorizontal,
  Package,
  Plus,
  Search,
  Settings,
  Sun,
  Users,
  X,
  CheckCircle2,
  ArrowUpRight,
} from "lucide-react";

const projects = [
  { number: "TY-2408", name: "Ilmalämpöpumpun asennus", customer: "Kallio & Co.", status: "Active", progress: 72, color: "mint", team: "MK" },
  { number: "TY-2411", name: "Sähkötöiden vikakorjaus", customer: "Pohjoinen Kulma Oy", status: "Planning", progress: 34, color: "blue", team: "AL" },
  { number: "TY-2397", name: "Terassin vesieristys", customer: "Mira Salonen", status: "At risk", progress: 58, color: "amber", team: "JS" },
  { number: "TY-2389", name: "Toimistokiinteistön huolto", customer: "Helsingin Kiinteistöt Oy", status: "Completed", progress: 100, color: "purple", team: "RK" },
];

const navItems = [
  { label: "Overview", icon: LayoutDashboard },
  { label: "Customers", icon: Users },
  { label: "Quotations", icon: FileText, count: "4" },
  { label: "Invoices", icon: FileText, count: "5" },
  { label: "Projects", icon: FolderKanban, active: true },
  { label: "Tasks", icon: CheckCircle2 },
  { label: "Schedule", icon: CalendarDays },
  { label: "Resources", icon: Users },
  { label: "Time tracking", icon: Clock3 },
  { label: "Materials", icon: Package },
];

type DashboardSummary = {
  customerCount: number;
  projectCount: number;
  openProjectCount: number;
  taskCount: number;
  quoteCount: number;
};

const fallbackSummary: DashboardSummary = {
  customerCount: 4,
  projectCount: 12,
  openProjectCount: 12,
  taskCount: 4,
  quoteCount: 4,
};

const sectionLabels: Record<string, string> = { Overview: "Koti", Customers: "Asiakkaat", Quotations: "Tarjoukset", Invoices: "Laskut", Projects: "Työt", Tasks: "Tehtävät", Schedule: "Aikataulu", Resources: "Resurssit", "Time tracking": "Tuntikirjaus", Materials: "Tuotteet ja materiaalit", Reports: "Raportit", Settings: "Asetukset" };
const statusLabels: Record<string, string> = { Active: "Aktiivinen", Planning: "Suunnittelu", "At risk": "Riskissä", Completed: "Valmis", Draft: "Luonnos", Accepted: "Hyväksytty", "Not started": "Aloittamatta" };
const label = (value: string) => sectionLabels[value] ?? value;
const statusLabel = (value: string) => statusLabels[value] ?? value;
const visibleEnglishLabels: Record<string, string> = { "Pipeline overview": "Myyntiputken yleiskatsaus", "Today's focus": "Tämän päivän tärkeät asiat", "Active projects": "Aktiiviset projektit", "My tasks": "Omat tehtävät", "My tasks 4": "Omat tehtävät 4", "Sales pulse": "Myynnin tilanne", "Your week": "Viikkosi", "Delivery": "Toimitukset", "To do": "Tehtävälista", "This quarter": "Tämä vuosineljännes", "Open calendar": "Avaa kalenteri", "View all": "Näytä kaikki", "Open task board": "Avaa tehtävätaulu", "Workspace": "Työtila", "Jul": "Heinä", "Aug": "Elo", "Sep": "Syys", "Oct": "Loka", "Nov": "Marras", "Dec": "Joulu" };

type AuthSession = {
  email: string;
  password: string;
  tenantId: string;
};

// Legacy quote renderer remains for backwards-compatible source structure; live UI uses LiveQuoteModuleView.
// eslint-disable-next-line @typescript-eslint/no-explicit-any
type QuoteRecord = any;

function getStoredAuth(): AuthSession {
  const fallback: AuthSession = { email: "admin@demo.local", password: "admin123", tenantId: "1" };

  if (typeof window === "undefined") {
    return fallback;
  }

  try {
    const saved = window.localStorage.getItem("workflowhub-auth");
    if (!saved) {
      return fallback;
    }

    const parsed = JSON.parse(saved) as Partial<AuthSession>;
    return {
      email: parsed.email ?? fallback.email,
      password: parsed.password ?? fallback.password,
      tenantId: String(parsed.tenantId ?? fallback.tenantId),
    };
  } catch {
    return fallback;
  }
}

function getAuthHeaders() {
  const session = getStoredAuth();
  return {
    Authorization: `Basic ${btoa(`${session.email}:${session.password}`)}`,
    "X-Tenant-Id": session.tenantId,
  };
}

export default function Home() {
  const [dark, setDark] = useState(false);
  const [sidebarOpen, setSidebarOpen] = useState(false);
  const [activeSection, setActiveSection] = useState("Overview");
  const [checked, setChecked] = useState<number[]>([1]);
  const [search, setSearch] = useState("");
  const [dashboard, setDashboard] = useState<DashboardSummary>(fallbackSummary);
  const [authSession, setAuthSession] = useState<AuthSession | null>(null);
  const [loginForm, setLoginForm] = useState<AuthSession>({ email: "admin@demo.local", password: "admin123", tenantId: "1" });
  const [loginError, setLoginError] = useState("");
  const [loginLoading, setLoginLoading] = useState(false);
  const [authReady, setAuthReady] = useState(false);

  useEffect(() => {
    const saved = window.localStorage.getItem("workflowhub-auth");
    if (saved) {
      try {
        const parsed = JSON.parse(saved) as Partial<AuthSession>;
        const session = {
          email: parsed.email ?? "admin@demo.local",
          password: parsed.password ?? "admin123",
          tenantId: String(parsed.tenantId ?? "1"),
        };
        setAuthSession(session);
        setLoginForm(session);
      } catch {
        setAuthSession(null);
      }
    }
    setAuthReady(true);
  }, []);

  useEffect(() => {
    if (!authSession) {
      return;
    }

    fetch("/backend/dashboard", {
      headers: getAuthHeaders(),
    })
      .then((response) => response.ok ? response.json() : Promise.reject(new Error("Dashboard unavailable")))
      .then((summary: DashboardSummary) => setDashboard(summary))
      .catch(() => setDashboard(fallbackSummary));
  }, [authSession]);

  useEffect(() => {
    document.querySelectorAll("h1, h2, p, button, span, label, small, b").forEach((element) => {
      const translation = visibleEnglishLabels[element.textContent?.trim() ?? ""];
      if (!translation) return;
      if (element.tagName === "BUTTON") {
        Array.from(element.childNodes).filter((node) => node.nodeType === Node.TEXT_NODE).forEach((node) => { node.textContent = translation; });
      } else {
        element.textContent = translation;
      }
    });
  }, [activeSection]);

  const visibleProjects = projects.filter((project) =>
    `${project.name} ${project.customer} ${project.number}`.toLowerCase().includes(search.toLowerCase()),
  );

  const handleLogin = async (event: React.FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    setLoginLoading(true);
    setLoginError("");

    const tenantId = loginForm.tenantId || "1";
    const authorization = `Basic ${btoa(`${loginForm.email}:${loginForm.password}`)}`;

    try {
      const response = await fetch("/backend/dashboard", {
        headers: {
          Authorization: authorization,
          "X-Tenant-Id": tenantId,
        },
      });

      if (!response.ok) {
        throw new Error("Virheellinen sähköposti tai salasana");
      }

      const session: AuthSession = {
        email: loginForm.email,
        password: loginForm.password,
        tenantId,
      };

      window.localStorage.setItem("workflowhub-auth", JSON.stringify(session));
      setAuthSession(session);
      setLoginForm(session);
    } catch (error) {
      setLoginError(error instanceof Error ? error.message : "Kirjautuminen epäonnistui");
    } finally {
      setLoginLoading(false);
    }
  };

  const handleLogout = () => {
    window.localStorage.removeItem("workflowhub-auth");
    setAuthSession(null);
    setLoginForm({ email: "admin@demo.local", password: "admin123", tenantId: "1" });
    setLoginError("");
  };

  if (!authReady) {
    return <main className="app-shell"><div className="login-screen"><div className="login-card"><h1>WorkFlow Hub</h1><p>Ladataan...</p></div></div></main>;
  }

  if (!authSession) {
    return (
      <main className="app-shell login-shell">
        <div className="login-screen">
          <div className="login-card">
            <div className="brand-mark">K</div>
            <h1>Kenttä</h1>
            <p>Kirjaudu jatkaaksesi työtilaa</p>
            <form className="login-form" onSubmit={handleLogin}>
              <label>
                Sähköposti
                <input type="email" value={loginForm.email} onChange={(event) => setLoginForm({ ...loginForm, email: event.target.value })} required />
              </label>
              <label>
                Salasana
                <input type="password" value={loginForm.password} onChange={(event) => setLoginForm({ ...loginForm, password: event.target.value })} required />
              </label>
              {loginError && <p className="form-error">{loginError}</p>}
              <button type="submit" className="primary-button" disabled={loginLoading}>{loginLoading ? "Kirjaudutaan..." : "Kirjaudu sisään"}</button>
            </form>
            <small className="demo-note">Demo: admin@demo.local / admin123</small>
          </div>
        </div>
      </main>
    );
  }

  return (
    <main className={dark ? "app-shell dark-mode" : "app-shell"}>
      <aside className={sidebarOpen ? "sidebar sidebar-open" : "sidebar"}>
        <div className="brand-row">
          <div className="brand-mark">K</div>
          <div><strong>Kenttä</strong><span>PALVELU</span></div>
          <button className="icon-button mobile-close" onClick={() => setSidebarOpen(false)} aria-label="Close navigation"><X size={18} /></button>
        </div>
        <div className="workspace-switcher"><div className="workspace-avatar">N</div><div><small>Yritys</small><b>Nordic Service Oy</b></div><ChevronDown size={15} /></div>
        <nav className="nav-list" aria-label="Primary navigation">
          <p className="nav-label">Työtila</p>
          {navItems.map(({ label: section, icon: Icon, count }) => <button className={activeSection === section ? "nav-item active" : "nav-item"} key={section} onClick={() => { setActiveSection(section); setSidebarOpen(false); }}><Icon size={18} /><span>{label(section)}</span>{count && <em>{count}</em>}</button>)}
          <p className="nav-label lower">Hallinta</p>
          <button className={activeSection === "Reports" ? "nav-item active" : "nav-item"} onClick={() => { setActiveSection("Reports"); setSidebarOpen(false); }}><Activity size={18} /><span>Raportit</span></button>
          <button className={activeSection === "Settings" ? "nav-item active" : "nav-item"} onClick={() => { setActiveSection("Settings"); setSidebarOpen(false); }}><Settings size={18} /><span>Asetukset</span></button>
        </nav>
        <div className="sidebar-footer"><div className="help-card"><CircleHelp size={17} /><div><b>Tarvitsetko apua?</b><span>Avaa ohjekeskus</span></div><ArrowUpRight size={15} /></div><div className="user-row"><div className="user-avatar">EL</div><div><b>Emilia Laine</b><span>Ylläpitäjä</span></div><MoreHorizontal size={17} /></div></div>
      </aside>
      {sidebarOpen && <button className="sidebar-scrim" onClick={() => setSidebarOpen(false)} aria-label="Close navigation" />}
      <section className="content-shell">
        <header className="topbar"><button className="icon-button mobile-menu" onClick={() => setSidebarOpen(true)} aria-label="Avaa navigointi"><Menu size={20} /></button><div className="breadcrumbs"><span>Työtila</span><b>/</b><strong>{label(activeSection)}</strong></div><div className="topbar-actions"><label className="search-box"><Search size={17} /><input value={search} onChange={(event) => setSearch(event.target.value)} placeholder="Hae työtilasta" /><kbd>⌘ K</kbd></label><button className="icon-button notification" aria-label="Ilmoitukset"><Bell size={18} /><i /></button><button className="theme-button" onClick={() => setDark(!dark)} aria-label="Vaihda teema">{dark ? <Sun size={17} /> : <Moon size={17} />}</button><button className="ghost-button" onClick={handleLogout}>Kirjaudu ulos</button></div></header>
        {activeSection === "Overview" ? <div className="page-content">
          <div className="welcome-row"><div><p className="eyebrow">Torstai 4. joulukuuta</p><h1>Hei Emilia <span>👋</span></h1><p className="subheading">Tässä sinun ja tiimin työpäivän tilanne.</p></div><div className="quick-create"><button className="primary-button" onClick={() => setActiveSection("Quotations")}><Plus size={17} /> Lisää tarjous</button><button className="ghost-button" onClick={() => setActiveSection("Projects")}><Plus size={15} /> Lisää työ</button></div></div>
          <div className="jobber-summary"><button className="summary-card" onClick={() => setActiveSection("Schedule")}><span>Päivän työtilaukset</span><strong>4</strong><small>2 odottaa aloitusta</small></button><button className="summary-card" onClick={() => setActiveSection("Quotations")}><span>Avatut tarjoukset</span><strong>{dashboard.quoteCount}</strong><small>Yhteensä 28 450 €</small></button><button className="summary-card" onClick={() => setActiveSection("Time tracking")}><span>Kirjaamaton työaika</span><strong>6 h 30 min</strong><small>3 työntekijää</small></button><button className="summary-card" onClick={() => setActiveSection("Reports")}><span>Maksettavat laskut</span><strong>18 920 €</strong><small>5 laskua avoinna</small></button></div>
          <div className="dashboard-grid"><section className="panel pipeline-panel"><div className="panel-heading"><div><p className="section-kicker">Myynnin tilanne</p><h2>Tarjoukset ja ennuste</h2></div><button className="ghost-button">Tämä vuosineljännes <ChevronDown size={14} /></button></div><div className="pipeline-value">€284,600 <span>+18.4%</span></div><div className="chart" aria-label="Pipeline trend"><div className="chart-grid"><i /><i /><i /><i /></div><svg viewBox="0 0 700 190" preserveAspectRatio="none"><defs><linearGradient id="chartFill" x1="0" x2="0" y1="0" y2="1"><stop offset="0" stopColor="#4b9c87" stopOpacity=".28" /><stop offset="1" stopColor="#4b9c87" stopOpacity="0" /></linearGradient></defs><path d="M0 160 C65 148, 62 132, 120 140 S185 111, 238 120 S298 80, 350 100 S420 82, 465 88 S520 46, 580 67 S640 40, 700 24 L700 190 L0 190Z" fill="url(#chartFill)" /><path d="M0 160 C65 148, 62 132, 120 140 S185 111, 238 120 S298 80, 350 100 S420 82, 465 88 S520 46, 580 67 S640 40, 700 24" fill="none" stroke="#4b9c87" strokeWidth="3" /></svg></div><div className="chart-labels"><span>Heinä</span><span>Elo</span><span>Syys</span><span>Loka</span><span>Marras</span><span>Joulu</span></div></section><section className="panel week-panel"><div className="panel-heading"><div><p className="section-kicker">Viikon työ</p><h2>Tämän päivän tärkeät asiat</h2></div><button className="more-button" aria-label="More options"><MoreHorizontal size={18} /></button></div><div className="focus-list"><FocusItem time="08:30" title="Työmaavierailu · Kallio" meta="Kallio & Co. · 2 h" color="mint" /><FocusItem time="11:00" title="Tiimin aamukatselmus" meta="Toimisto · 30 min" color="blue" /><FocusItem time="13:30" title="Tarjous Q-1048 tarkastettavana" meta="Pohjoinen Kulma Oy · 1 h" color="violet" /><FocusItem time="15:00" title="Materiaalitoimitus" meta="Harju · 45 min" color="amber" /></div><button className="full-link">Avaa kalenteri <ArrowUpRight size={15} /></button></section></div>
          <div className="lower-grid"><section className="panel projects-panel"><div className="panel-heading"><div><p className="section-kicker">Työmaalla</p><h2>Aktiiviset työt</h2></div><button className="ghost-button">Näytä kaikki <ArrowUpRight size={14} /></button></div><div className="table-wrap"><table><thead><tr><th>Työ</th><th>Asiakas</th><th>Tila</th><th>Eteneminen</th><th>Vastuuhenkilö</th></tr></thead><tbody>{visibleProjects.map((project) => <tr key={project.number}><td><b>{project.name}</b><span>{project.number}</span></td><td>{project.customer}</td><td><StatusBadge status={project.status} /></td><td><div className="progress-cell"><div className="progress-track"><i className={project.color} style={{ width: `${project.progress}%` }} /></div><span>{project.progress}%</span></div></td><td><div className="mini-avatar">{project.team}</div></td></tr>)}</tbody></table></div></section><section className="panel tasks-panel"><div className="panel-heading"><div><p className="section-kicker">Tehtävät</p><h2>Omat tehtävät <span className="task-count">4</span></h2></div><button className="more-button" aria-label="More options"><MoreHorizontal size={18} /></button></div><div className="task-list">{["Vahvista materiaalitoimitus", "Lähetä Kallion päivitetty tarjous", "Lisää työmaakuvat", "Hyväksy viikon 41 tunnit"].map((task, index) => <button className="task-row" key={task} onClick={() => setChecked((current) => current.includes(index) ? current.filter((item) => item !== index) : [...current, index])}><span className={checked.includes(index) ? "check checked" : "check"}>{checked.includes(index) && <CheckCircle2 size={18} />}</span><span className={checked.includes(index) ? "task-text done" : "task-text"}>{task}</span><span className={index === 1 ? "task-date urgent" : "task-date"}>{index === 1 ? "Tänään" : index === 3 ? "Huomenna" : "Joulukuu " + (15 + index)}</span></button>)}</div><button className="full-link">Avaa tehtävätaulu <ArrowUpRight size={15} /></button></section></div>
        </div> : <ModuleView section={activeSection} search={search} />}
      </section>
    </main>
  );
}

function StatusBadge({ status }: { status: string }) { return <span className={`status-badge ${status.toLowerCase().replace(" ", "-")}`}><i />{statusLabel(status)}</span> }
function FocusItem({ time, title, meta, color }: { time: string; title: string; meta: string; color: string }) { return <div className="focus-item"><time>{time}</time><div className={`focus-line ${color}`} /><div><b>{title}</b><span>{meta}</span></div></div> }

function ModuleView({ section, search }: { section: string; search: string }) {
  const fallbackRecords: Record<string, string[]> = {
    Customers: ["Kallio & Co.", "Northline Studios", "Mira Salonen", "Helsinki Properties"],
    Quotations: ["Q-1048 · Northline Studios", "Q-1047 · Kallio & Co.", "Q-1046 · Mira Salonen", "Q-1045 · Helsinki Properties"],
    Invoices: ["L-1048 · Kallio & Co. · 4 280 €", "L-1047 · Pohjoinen Kulma Oy · 8 640 €", "L-1046 · Mira Salonen · 2 750 €", "L-1045 · Helsingin Kiinteistöt Oy · 3 250 €"],
    Projects: projects.map((project) => `${project.number} · ${project.name}`),
    Schedule: ["08:30 · Site visit · Kallio residence", "11:00 · Team stand-up", "13:30 · Review quotation Q-1048", "15:00 · Material delivery"],
    "Time tracking": ["Emilia Laine · 34.5 hours", "Mika Korhonen · 38 hours", "Aino Lehto · 32 hours", "Jussi Saarinen · 38 hours"],
    Materials: ["MAT-102 · White oak flooring", "MAT-087 · Matte black fixtures", "MAT-064 · Acoustic wall panels", "MAT-031 · Underfloor heating"],
    Reports: ["Pipeline performance · October", "Project margin report · Q4", "Hours by team · Week 41", "Outstanding invoices · October"],
    Settings: ["Workspace profile", "Team members", "Roles and permissions", "Notifications"],
  };
  const [apiRecords, setApiRecords] = useState<string[] | null>(null);
  const [createOpen, setCreateOpen] = useState(false);
  const [newCustomer, setNewCustomer] = useState({ name: "", email: "", city: "" });
  const [saving, setSaving] = useState(false);
  const [saveError, setSaveError] = useState("");

  useEffect(() => {
    const endpointBySection: Record<string, string> = {
      Customers: "/backend/customers",
      Quotations: "/backend/quotes",
      Projects: "/backend/projects",
      Tasks: "/backend/tasks",
      Materials: "/backend/materials",
    };
    const endpoint = endpointBySection[section];
    if (!endpoint) {
      setApiRecords(null);
      return;
    }

    fetch(endpoint, {
      headers: getAuthHeaders(),
    })
      .then((response) => response.ok ? response.json() : Promise.reject(new Error("Module unavailable")))
      .then((data: unknown) => setApiRecords(toModuleRecords(section, data)))
      .catch(() => setApiRecords(null));
  }, [section]);

  const sectionRecords = apiRecords ?? fallbackRecords[section] ?? [];
  const visibleRecords = sectionRecords.filter((record) => record.toLowerCase().includes(search.toLowerCase()));
  const canCreateCustomer = section === "Customers" || section === "Projects";

  const createCustomer = async (event: React.FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    setSaving(true);
    setSaveError("");
    try {
      const isProject = section === "Projects";
      const response = await fetch(isProject ? "/backend/projects" : "/backend/customers", {
        method: "POST",
        headers: {
          ...getAuthHeaders(),
          "Content-Type": "application/json",
        },
        body: JSON.stringify(isProject ? { name: newCustomer.name, clientName: newCustomer.email || "New client", budget: 0 } : newCustomer),
      });
      if (!response.ok) throw new Error("Customer could not be created");
      const created = await response.json() as { name: string };
      setApiRecords((current) => [...(current ?? sectionRecords), created.name]);
      setNewCustomer({ name: "", email: "", city: "" });
      setCreateOpen(false);
    } catch (error) {
      setSaveError(error instanceof Error ? error.message : "Customer could not be created");
    } finally {
      setSaving(false);
    }
  };

  if (section === "Projects") return <ProjectModuleView search={search} />;
  if (section === "Schedule" || section === "Resources") return <ResourcePlanningModuleView search={search} />;
  if (section === "Time tracking") return <TimeTrackingModuleView search={search} />;
  if (section === "Tasks") return <TaskModuleView search={search} />;
  if (section === "Quotations") return <LiveQuoteModuleView search={search} />;
  if (section === "Invoices") return <InvoiceModuleView search={search} />;
  if (section === "Materials") return <MaterialModuleView search={search} />;

  return <div className="page-content module-page"><div className="module-heading"><div><p className="eyebrow">Työtilan moduuli</p><h1>{label(section)}</h1><p className="subheading">Keskitetty näkymä: {label(section).toLowerCase()}.</p></div><button className="primary-button" onClick={() => canCreateCustomer && setCreateOpen(true)}><Plus size={17} /> Luo uusi</button></div><section className="panel module-panel"><div className="panel-heading"><div><p className="section-kicker">{visibleRecords.length} kohdetta</p><h2>Viimeisimmät: {label(section).toLowerCase()}</h2></div><button className="ghost-button">Vie <ArrowUpRight size={14} /></button></div><div className="module-list">{visibleRecords.map((record, index) => <div className="module-row" key={record}><div className={`module-icon ${["mint", "blue", "violet", "amber"][index % 4]}`}><FileText size={17} /></div><div><b>{record}</b><span>{index === 0 ? "Päivitetty tänään" : `Päivitetty ${index + 1} päivää sitten`}</span></div><StatusBadge status={index === 0 ? "Active" : "Planning"} /><ArrowUpRight size={16} /></div>)}{visibleRecords.length === 0 && <div className="empty-state">Vastaavia tietoja ei löytynyt.</div>}</div></section>{createOpen && <div className="modal-scrim"><form className="create-modal" onSubmit={createCustomer}><div className="panel-heading"><div><p className="section-kicker">Uusi kohde</p><h2>Lisää asiakas</h2></div><button type="button" className="icon-button" onClick={() => setCreateOpen(false)} aria-label="Sulje lomake"><X size={18} /></button></div><label>Yrityksen tai asiakkaan nimi<input required value={newCustomer.name} onChange={(event) => setNewCustomer({ ...newCustomer, name: event.target.value })} /></label><label>Sähköposti<input type="email" value={newCustomer.email} onChange={(event) => setNewCustomer({ ...newCustomer, email: event.target.value })} /></label><label>Kaupunki<input value={newCustomer.city} onChange={(event) => setNewCustomer({ ...newCustomer, city: event.target.value })} /></label>{saveError && <p className="form-error">{saveError}</p>}<div className="modal-actions"><button type="button" className="ghost-button" onClick={() => setCreateOpen(false)}>Peruuta</button><button type="submit" className="primary-button" disabled={saving}>{saving ? "Tallennetaan..." : "Luo asiakas"}</button></div></form></div>}</div>;
}

 type ResourceStatus = "planned" | "dispatch" | "onsite" | "done";
 type ResourceCard = { id: number; title: string; customer: string; address: string; time: string; team: string[]; status: ResourceStatus; priority?: boolean };

 function ResourcePlanningModuleView({ search }: { search: string }) {
  const [cards, setCards] = useState<ResourceCard[]>([
   { id: 1, title: "Ilmalämpöpumpun asennus", customer: "Kallio & Co.", address: "Kallio, Helsinki", time: "08:30–12:30", team: ["MK", "JS"], status: "planned", priority: true },
   { id: 2, title: "Sähkötöiden vikakorjaus", customer: "Pohjoinen Kulma Oy", address: "Pasila, Helsinki", time: "09:00–11:00", team: ["AL"], status: "dispatch" },
   { id: 3, title: "Terassin vesieristys", customer: "Mira Salonen", address: "Espoo, Suvela", time: "10:30–15:30", team: ["RK", "JS"], status: "onsite", priority: true },
   { id: 4, title: "Ilmanvaihdon huolto", customer: "Helsingin Kiinteistöt Oy", address: "Punavuori, Helsinki", time: "12:00–14:00", team: ["MK"], status: "done" },
   { id: 5, title: "Pientalohuollon tarkastus", customer: "Anna Korhonen", address: "Vantaa, Tikkurila", time: "14:30–16:00", team: ["AL", "RK"], status: "planned" },
  ]);
  const [draggedId, setDraggedId] = useState<number | null>(null);
  const [viewMode, setViewMode] = useState<"board" | "crew">("board");

  const columns: Array<{ id: ResourceStatus; title: string; helper: string }> = [
   { id: "planned", title: "Suunniteltu", helper: "Ei vielä lähtötietoa" },
   { id: "dispatch", title: "Lähdössä", helper: "Kuri ja tiimi varmistettu" },
   { id: "onsite", title: "Työmaalla", helper: "Työ on käynnissä" },
   { id: "done", title: "Valmis", helper: "Odottaa valmiin työn hyväksyntää" },
  ];

  const moveCard = (status: ResourceStatus) => {
   if (draggedId === null) return;
   setCards((current) => current.map((card) => card.id === draggedId ? { ...card, status } : card));
   setDraggedId(null);
  };

  const visibleCards = cards.filter((card) => `${card.title} ${card.customer} ${card.address} ${card.team.join(" ")}`.toLowerCase().includes(search.toLowerCase()));

  return <div className="page-content resource-page">
   <div className="module-heading resource-heading">
    <div><p className="eyebrow">Resursointi ja lähetys</p><h1>Aikataulu</h1><p className="subheading">Jaa tiimit, tarkista reitit ja seuraa työmaiden etenemistä.</p></div>
    <div className="resource-actions"><div className="segmented-control"><button className={viewMode === "board" ? "active" : ""} onClick={() => setViewMode("board")}>Taulu</button><button className={viewMode === "crew" ? "active" : ""} onClick={() => setViewMode("crew")}>Tiimit</button></div><button className="primary-button"><Plus size={17} /> Luo työtilaus</button></div>
   </div>
   <section className="resource-toolbar">
    <button className="toolbar-date"><ChevronDown size={14} /> Torstai 4. joulukuuta</button>
    <div className="capacity-summary"><span>Tiimikapasiteetti</span><strong>82 %</strong><div className="capacity-track"><i /></div></div>
    <div className="crew-presence"><div className="mini-avatar">MK</div><div className="mini-avatar">AL</div><div className="mini-avatar">JS</div><div className="mini-avatar">RK</div><span>4 tiimiläistä</span></div>
   </section>
   {viewMode === "board" ? <div className="resource-board">
    {columns.map((column) => {
     const columnCards = visibleCards.filter((card) => card.status === column.id);
     return <section className="resource-column" key={column.id} onDragOver={(event) => event.preventDefault()} onDrop={() => moveCard(column.id)}>
      <div className="resource-column-heading"><div><h2>{column.title}</h2><span>{column.helper}</span></div><b>{columnCards.length}</b></div>
      <div className="resource-card-list">
       {columnCards.map((card) => <article className={card.priority ? "resource-card priority" : "resource-card"} key={card.id} draggable onDragStart={() => setDraggedId(card.id)}>
        <div className="resource-card-top"><span>{card.priority ? "Kiireellinen" : card.status === "onsite" ? "Työmaalla" : "Työtilaus"}</span><MoreHorizontal size={16} /></div>
        <h3>{card.title}</h3><p>{card.customer}</p>
        <div className="resource-card-meta"><span><Clock3 size={13} /> {card.time}</span><span>{card.address}</span></div>
        <div className="resource-card-footer"><div className="crew-stack">{card.team.map((member) => <div className="mini-avatar" key={member}>{member}</div>)}</div><button className="card-action" aria-label="Avaa työtilaus"><ArrowUpRight size={15} /></button></div>
       </article>)}
       {columnCards.length === 0 && <div className="resource-empty">Ei työtilauksia</div>}
      </div>
     </section>;
    })}
   </div> : <div className="crew-board"><section className="panel"><div className="panel-heading"><div><p className="section-kicker">Tiimin työpäivä</p><h2>Kapasiteetti ja työtilaukset</h2></div></div><div className="crew-list">{[ ["MK", "Mika Korhonen", "2 työtilausta", "82 %"], ["AL", "Aino Lehto", "1 työtilaus", "64 %"], ["JS", "Jussi Saarinen", "2 työtilausta", "76 %"], ["RK", "Riikka Koski", "1 työtilaus", "58 %"] ].map((crew) => <div className="crew-row" key={crew[0]}><div className="mini-avatar">{crew[0]}</div><div><b>{crew[1]}</b><span>{crew[2]}</span></div><strong>{crew[3]}</strong></div>)}</div></section></div>}
  </div>;
 }

type ProjectSummaryRecord = { id: number; name: string; clientName: string; status: string; budget: number; progressPercent: number };

function ProjectModuleView({ search }: { search: string }) {
  const [projects, setProjects] = useState<string[]>([]);
  const [projectRecords, setProjectRecords] = useState<ProjectSummaryRecord[]>([]);
  const [createOpen, setCreateOpen] = useState(false);
  const [form, setForm] = useState({ name: "", clientName: "", budget: "" });
  const [saving, setSaving] = useState(false);
  const [saveError, setSaveError] = useState("");

  useEffect(() => {
    fetch("/backend/projects", { headers: getAuthHeaders() })
      .then((response) => response.ok ? response.json() : Promise.reject(new Error("Projects unavailable")))
      .then((data: unknown) => {
        setProjects(toModuleRecords("Projects", data));
        setProjectRecords((data as ProjectSummaryRecord[]) ?? []);
      })
      .catch(() => setProjects([]));
  }, []);

  const visibleProjects = projects.filter((project) => project.toLowerCase().includes(search.toLowerCase()));
  const createProject = async (event: React.FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    setSaving(true);
    setSaveError("");
    try {
      const response = await fetch("/backend/projects", {
        method: "POST",
        headers: { ...getAuthHeaders(), "Content-Type": "application/json" },
        body: JSON.stringify({ ...form, budget: Number(form.budget) }),
      });
      if (!response.ok) throw new Error("Project could not be created");
      const created = await response.json() as { id: number; name: string };
      setProjects((current) => [...current, `PR-${String(created.id).padStart(4, "0")} · ${created.name}`]);
      setForm({ name: "", clientName: "", budget: "" });
      setCreateOpen(false);
    } catch (error) {
      setSaveError(error instanceof Error ? error.message : "Project could not be created");
    } finally {
      setSaving(false);
    }
  };

  const selectedProject = projectRecords[0];
  const selectedName = selectedProject?.name ?? "Ilmalämpöpumpun asennus";
  const selectedClient = selectedProject?.clientName ?? "Kallio & Co.";
  const selectedBudget = Number(selectedProject?.budget ?? 18400);
  const selectedProgress = Number(selectedProject?.progressPercent ?? 72);

  return <div className="page-content module-page"><div className="project-toolbar"><div><p className="eyebrow">Työ 36 · Aktiivinen</p><h1>{selectedName}</h1><p className="subheading">{selectedClient} · Kallio, Helsinki</p></div><div className="project-toolbar-actions"><button className="ghost-button">Muokkaa</button><button className="ghost-button">Lisää tarjous</button><button className="primary-button" onClick={() => setCreateOpen(true)}><Plus size={17} /> Luo työ</button></div></div><nav className="project-tabs" aria-label="Projektin välilehdet"><button className="active">Yhteenveto</button><button>Tiedot</button><button>Materiaalit</button><button>Tuntikirjaus</button><button>Laskut <b>2</b></button><button>Dokumentit</button></nav><div className="project-detail-grid"><section className="panel project-info-panel"><p className="section-kicker">Asiakastiedot</p><h2>{selectedClient}</h2><dl><div><dt>Y-tunnus</dt><dd>2987456-2</dd></div><div><dt>Sähköposti</dt><dd>asiakas@example.fi</dd></div><div><dt>Puhelin</dt><dd>050 551 5474</dd></div><div><dt>Osoite</dt><dd>Kallio, Helsinki</dd></div></dl></section><section className="panel project-summary-panel"><p className="section-kicker">Työyhteenveto</p><h2>Projektin tila</h2><div className="project-progress"><span>Aktiivinen</span><strong>{selectedProgress} %</strong><div><i style={{ width: `${selectedProgress}%` }} /></div></div><dl><div><dt>Budjetti</dt><dd>{selectedBudget.toLocaleString("fi-FI")} €</dd></div><div><dt>Toteutunut</dt><dd>{(selectedBudget * .72).toLocaleString("fi-FI")} €</dd></div><div><dt>Jäljellä</dt><dd>{(selectedBudget * .28).toLocaleString("fi-FI")} €</dd></div></dl></section><section className="panel project-schedule-panel"><p className="section-kicker">Seuraava työvaihe</p><h2>Asennus ja käyttöönotto</h2><div className="project-event"><time>8.12.</time><div><b>08:30–12:30</b><span>Mika & Jussi · 2 työntekijää</span></div></div><button className="full-link">Avaa aikataulu <ArrowUpRight size={15} /></button></section></div><div className="module-heading"><div><p className="eyebrow">Työlistat</p><h2>Viimeisimmät työt</h2></div></div><section className="panel module-panel"><div className="panel-heading"><div><p className="section-kicker">{visibleProjects.length} työtä</p><h2>Viimeisimmät työt</h2></div><button className="ghost-button">Export <ArrowUpRight size={14} /></button></div><div className="module-list">{visibleProjects.map((project, index) => <div className="module-row" key={project}><div className={`module-icon ${["mint", "blue", "violet", "amber"][index % 4]}`}><FolderKanban size={17} /></div><div><b>{project}</b><span>{index === 0 ? "Updated today" : `Updated ${index + 1} days ago`}</span></div><StatusBadge status={index === 0 ? "Active" : "Planning"} /><ArrowUpRight size={16} /></div>)}</div></section>{createOpen && <div className="modal-scrim"><form className="create-modal" onSubmit={createProject}><div className="panel-heading"><div><p className="section-kicker">Uusi työ</p><h2>Lisää projekti</h2></div><button type="button" className="icon-button" onClick={() => setCreateOpen(false)} aria-label="Close form"><X size={18} /></button></div><label>Työn nimi<input required value={form.name} onChange={(event) => setForm({ ...form, name: event.target.value })} /></label><label>Client name<input required value={form.clientName} onChange={(event) => setForm({ ...form, clientName: event.target.value })} /></label><label>Budjetti (€)<input required type="number" min="0" step="0.01" value={form.budget} onChange={(event) => setForm({ ...form, budget: event.target.value })} /></label>{saveError && <p className="form-error">{saveError}</p>}<div className="modal-actions"><button type="button" className="ghost-button" onClick={() => setCreateOpen(false)}>Cancel</button><button type="submit" className="primary-button" disabled={saving}>{saving ? "Saving..." : "Create project"}</button></div></form></div>}</div>;
}

type ProjectOption = { id: number; name: string; clientName: string };
type WorkTypeOption = { id: number; name: string; hourlyRate: number };
type TimesheetRecord = { id: number; projectId: number; workTypeId: number; workDate: string; startTime: string; endTime: string; totalHours: number; status: string; description?: string };
type Profitability = { projectId: number; budget: number; actualHours: number; laborRevenue: number; laborCost: number; grossProfit: number; remainingBudget: number };

function TimeTrackingModuleView({ search }: { search: string }) {
  const [projects, setProjects] = useState<ProjectOption[]>([]);
  const [workTypes, setWorkTypes] = useState<WorkTypeOption[]>([]);
  const [entries, setEntries] = useState<TimesheetRecord[]>([]);
  const [profitability, setProfitability] = useState<Profitability | null>(null);
  const [form, setForm] = useState({ projectId: "", workTypeId: "", workDate: new Date().toISOString().slice(0, 10), startTime: "08:00", endTime: "16:00", breakMinutes: "30", description: "" });
  const [saving, setSaving] = useState(false);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");

  const loadProjectData = async (projectId: string) => {
    if (!projectId) return;
    const headers = getAuthHeaders();
    try {
      const [timesheetResponse, profitabilityResponse] = await Promise.all([
        fetch(`/backend/timesheets/project/${projectId}`, { headers }),
        fetch(`/backend/projects/${projectId}/profitability`, { headers }),
      ]);
      if (!timesheetResponse.ok || !profitabilityResponse.ok) throw new Error("Projektin toteumatietoja ei voitu ladata");
      setEntries(await timesheetResponse.json() as TimesheetRecord[]);
      setProfitability(await profitabilityResponse.json() as Profitability);
    } catch (loadError) {
      setError(loadError instanceof Error ? loadError.message : "Tietojen lataus epäonnistui");
    }
  };

  useEffect(() => {
    Promise.all([
      fetch("/backend/projects", { headers: getAuthHeaders() }).then((response) => response.json()),
      fetch("/backend/worktypes", { headers: getAuthHeaders() }).then((response) => response.json()),
    ]).then(([projectData, workTypeData]) => {
      const projectOptions = (projectData as Array<Record<string, unknown>>).map((project) => ({ id: Number(project.id), name: String(project.name), clientName: String(project.clientName ?? "") }));
      const workTypeOptions = (workTypeData as Array<Record<string, unknown>>).map((workType) => ({ id: Number(workType.id), name: String(workType.name), hourlyRate: Number(workType.hourlyRate ?? 0) }));
      setProjects(projectOptions);
      setWorkTypes(workTypeOptions);
      setForm((current) => ({ ...current, projectId: current.projectId || String(projectOptions[0]?.id ?? ""), workTypeId: current.workTypeId || String(workTypeOptions[0]?.id ?? "") }));
      setLoading(false);
    }).catch(() => { setError("Projektien ja työlajien lataus epäonnistui"); setLoading(false); });
  }, []);

  useEffect(() => { void loadProjectData(form.projectId); }, [form.projectId]);

  const createTimesheet = async (event: React.FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    setSaving(true);
    setError("");
    try {
      const response = await fetch("/backend/timesheets", {
        method: "POST",
        headers: { ...getAuthHeaders(), "Content-Type": "application/json" },
        body: JSON.stringify({ ...form, userId: 1, projectId: Number(form.projectId), workTypeId: Number(form.workTypeId), breakMinutes: Number(form.breakMinutes) }),
      });
      if (!response.ok) throw new Error("Tuntikirjausta ei voitu tallentaa");
      setForm((current) => ({ ...current, description: "" }));
      await loadProjectData(form.projectId);
    } catch (saveError) {
      setError(saveError instanceof Error ? saveError.message : "Tallennus epäonnistui");
    } finally {
      setSaving(false);
    }
  };

  const visibleEntries = entries.filter((entry) => `${entry.description ?? ""} ${entry.workDate}`.toLowerCase().includes(search.toLowerCase()));
  const money = (value: number | undefined) => `${(value ?? 0).toLocaleString("fi-FI", { minimumFractionDigits: 2, maximumFractionDigits: 2 })} €`;
  const selectedProject = projects.find((project) => String(project.id) === form.projectId);

  if (loading) return <div className="page-content"><div className="panel empty-state">Ladataan tuntikirjausta...</div></div>;

  return <div className="page-content module-page">
    <div className="module-heading"><div><p className="eyebrow">Operatiivinen työ</p><h1>Tuntikirjaus</h1><p className="subheading">Kirjaa työaika ja seuraa projektin kannattavuutta samassa näkymässä.</p></div></div>
    {error && <p className="form-error">{error}</p>}
    <div className="time-grid">
      <section className="panel time-entry-panel"><div className="panel-heading"><div><p className="section-kicker">Uusi kirjaus</p><h2>Kirjaa työaika</h2></div><Clock3 size={20} color="var(--mint)" /></div>
        <form onSubmit={createTimesheet}>
          <label>Projekti<select required value={form.projectId} onChange={(event) => setForm({ ...form, projectId: event.target.value })}>{projects.map((project) => <option key={project.id} value={project.id}>{project.name} · {project.clientName}</option>)}</select></label>
          <label>Työlaji<select required value={form.workTypeId} onChange={(event) => setForm({ ...form, workTypeId: event.target.value })}>{workTypes.map((workType) => <option key={workType.id} value={workType.id}>{workType.name} · {money(workType.hourlyRate)}/h</option>)}</select></label>
          <div className="form-grid"><label>Päivä<input required type="date" value={form.workDate} onChange={(event) => setForm({ ...form, workDate: event.target.value })} /></label><label>Tauko (min)<input type="number" min="0" value={form.breakMinutes} onChange={(event) => setForm({ ...form, breakMinutes: event.target.value })} /></label></div>
          <div className="form-grid"><label>Alku<input required type="time" value={form.startTime} onChange={(event) => setForm({ ...form, startTime: event.target.value })} /></label><label>Loppu<input required type="time" value={form.endTime} onChange={(event) => setForm({ ...form, endTime: event.target.value })} /></label></div>
          <label>Kuvaus<input value={form.description} placeholder="Mitä työmaalla tehtiin?" onChange={(event) => setForm({ ...form, description: event.target.value })} /></label>
          <button className="primary-button" type="submit" disabled={saving}>{saving ? "Tallennetaan..." : "Tallenna tuntikirjaus"}</button>
        </form>
      </section>
      <section className="panel profitability-panel"><div className="panel-heading"><div><p className="section-kicker">Projektin seuranta</p><h2>{selectedProject?.name ?? "Valitse projekti"}</h2></div><FolderKanban size={20} color="var(--blue)" /></div>
        <div className="profitability-grid"><div><span>Toteutuneet tunnit</span><strong>{(profitability?.actualHours ?? 0).toLocaleString("fi-FI")} h</strong></div><div><span>Työmyynti</span><strong>{money(profitability?.laborRevenue)}</strong></div><div><span>Työkustannus</span><strong>{money(profitability?.laborCost)}</strong></div><div><span>Bruttokate</span><strong className="profit-value">{money(profitability?.grossProfit)}</strong></div></div>
        <div className="budget-row"><span>Budjetti jäljellä</span><b>{money(profitability?.remainingBudget)}</b></div>
      </section>
    </div>
    <section className="panel module-panel"><div className="panel-heading"><div><p className="section-kicker">{visibleEntries.length} kirjausta</p><h2>Projektin tuntikirjaukset</h2></div></div><div className="module-list">{visibleEntries.map((entry, index) => <div className="module-row" key={entry.id}><div className={`module-icon ${["mint", "blue", "violet", "amber"][index % 4]}`}><Clock3 size={17} /></div><div><b>{entry.description || "Työaika"}</b><span>{entry.workDate} · {entry.startTime}–{entry.endTime} · {entry.totalHours} h</span></div><StatusBadge status={entry.status === "SUBMITTED" ? "Planning" : entry.status} /><ArrowUpRight size={16} /></div>)}{visibleEntries.length === 0 && <div className="empty-state">Valitulle projektille ei ole vielä tuntikirjauksia.</div>}</div></section>
  </div>;
}

function TaskModuleView({ search }: { search: string }) {
  const [tasks, setTasks] = useState<string[]>([]);
  const [createOpen, setCreateOpen] = useState(false);
  const [form, setForm] = useState({ title: "", projectId: "1", priority: "NORMAL", dueDate: "" });
  const [saving, setSaving] = useState(false);
  const [saveError, setSaveError] = useState("");

  useEffect(() => {
    fetch("/backend/tasks", { headers: getAuthHeaders() })
      .then((response) => response.ok ? response.json() : Promise.reject(new Error("Tasks unavailable")))
      .then((data: unknown) => setTasks(toModuleRecords("Tasks", data)))
      .catch(() => setTasks([]));
  }, []);

  const visibleTasks = tasks.filter((task) => task.toLowerCase().includes(search.toLowerCase()));
  const createTask = async (event: React.FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    setSaving(true);
    setSaveError("");
    try {
      const response = await fetch("/backend/tasks", {
        method: "POST",
        headers: { ...getAuthHeaders(), "Content-Type": "application/json" },
        body: JSON.stringify({ title: form.title, projectId: Number(form.projectId), assigneeId: 1, priority: form.priority, dueDate: form.dueDate || new Date().toISOString().slice(0, 10) }),
      });
      if (!response.ok) throw new Error("Task could not be created");
      const created = await response.json() as { title: string };
      setTasks((current) => [...current, created.title]);
      setForm({ title: "", projectId: "1", priority: "NORMAL", dueDate: "" });
      setCreateOpen(false);
    } catch (error) {
      setSaveError(error instanceof Error ? error.message : "Task could not be created");
    } finally {
      setSaving(false);
    }
  };

  return <div className="page-content module-page"><div className="module-heading"><div><p className="eyebrow">Kenttätyö</p><h1>Tehtävät</h1><p className="subheading">Pidä tiimi tietoisena seuraavista työmaatehtävistä.</p></div><button className="primary-button" onClick={() => setCreateOpen(true)}><Plus size={17} /> Luo tehtävä</button></div><section className="panel module-panel"><div className="panel-heading"><div><p className="section-kicker">{visibleTasks.length} tehtävää</p><h2>Viimeisimmät tehtävät</h2></div><button className="ghost-button">Export <ArrowUpRight size={14} /></button></div><div className="module-list">{visibleTasks.map((task, index) => <div className="module-row" key={task}><div className={`module-icon ${["mint", "blue", "violet", "amber"][index % 4]}`}><CheckCircle2 size={17} /></div><div><b>{task}</b><span>{index === 0 ? "Due today" : `Due in ${index + 1} days`}</span></div><StatusBadge status={index === 0 ? "Active" : "Planning"} /><ArrowUpRight size={16} /></div>)}</div></section>{createOpen && <div className="modal-scrim"><form className="create-modal" onSubmit={createTask}><div className="panel-heading"><div><p className="section-kicker">Uusi tehtävä</p><h2>Lisää tehtävä</h2></div><button type="button" className="icon-button" onClick={() => setCreateOpen(false)} aria-label="Close form"><X size={18} /></button></div><label>Tehtävän nimi<input required value={form.title} onChange={(event) => setForm({ ...form, title: event.target.value })} /></label><label>Projekti<select value={form.projectId} onChange={(event) => setForm({ ...form, projectId: event.target.value })}><option value="1">Ilmalämpöpumpun asennus</option><option value="2">Sähkötöiden vikakorjaus</option><option value="3">Terassin vesieristys</option></select></label><label>Tärkeys<select value={form.priority} onChange={(event) => setForm({ ...form, priority: event.target.value })}><option value="NORMAL">Normaali</option><option value="HIGH">Tärkeä</option><option value="URGENT">Kiireellinen</option></select></label><label>Due date<input type="date" value={form.dueDate} onChange={(event) => setForm({ ...form, dueDate: event.target.value })} /></label>{saveError && <p className="form-error">{saveError}</p>}<div className="modal-actions"><button type="button" className="ghost-button" onClick={() => setCreateOpen(false)}>Cancel</button><button type="submit" className="primary-button" disabled={saving}>{saving ? "Saving..." : "Create task"}</button></div></form></div>}</div>;
}

// eslint-disable-next-line @typescript-eslint/no-unused-vars
function QuoteModuleView({ search }: { search: string }) {
  const [quotes, setQuotes] = useState<QuoteRecord[]>([]);
  const [createOpen, setCreateOpen] = useState(false);
  const [form, setForm] = useState({ clientName: "", description: "", productCode: "A-100", quantity: "1", laborHours: "0", margin: "20" });
  const [saving, setSaving] = useState(false);
  const [saveError, setSaveError] = useState("");
  const [convertingId, setConvertingId] = useState<number | null>(null);

  const loadQuotes = () => fetch("/backend/quotes", { headers: getAuthHeaders() })
    .then((response) => response.ok ? response.json() : Promise.reject(new Error("Tarjouksia ei voitu ladata")))
    .then((data: QuoteRecord[]) => setQuotes(data));

  useEffect(() => {
    loadQuotes().catch(() => setQuotes([]));
  }, []);

  const visibleQuotes = quotes.filter((quote) => `${quote.quoteNumber} ${quote.title}`.toLowerCase().includes(search.toLowerCase()));
  const calculateQuote = async (event: React.FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    setSaving(true);
    setSaveError("");
    const params = new URLSearchParams({ tenantId: "1", clientName: form.clientName, projectDescription: form.description, productCode: form.productCode, quantity: form.quantity, laborHours: form.laborHours, targetMarginPercent: form.margin });
    try {
      const response = await fetch(`/backend/quotes/calculate?${params.toString()}`, { method: "POST", headers: getAuthHeaders() });
      if (!response.ok) throw new Error("Quote could not be calculated");
      await loadQuotes();
      setForm({ clientName: "", description: "", productCode: "A-100", quantity: "1", laborHours: "0", margin: "20" });
      setCreateOpen(false);
    } catch (error) {
      setSaveError(error instanceof Error ? error.message : "Quote could not be calculated");
    } finally {
      setSaving(false);
    }
  };


  const convertToProject = async (quote: QuoteRecord) => {
    setConvertingId(quote.id);
    setSaveError("");
    try {
      const response = await fetch(`/backend/quotes/${quote.id}/convert-to-project`, {
        method: "POST",
        headers: { ...getAuthHeaders(), "Content-Type": "application/json" },
        body: JSON.stringify({ name: quote.title }),
      });
      if (!response.ok) throw new Error("Tarjousta ei voitu muuntaa projektiksi");
      await loadQuotes();
    } catch (error) {
      setSaveError(error instanceof Error ? error.message : "Projektin luonti epäonnistui");
    } finally {
      setConvertingId(null);
    }
  };
  return <div className="page-content module-page"><div className="module-heading"><div><p className="eyebrow">Sales module</p><h1>Quotations</h1><p className="subheading">Turn material and labor inputs into a ready-to-send quote.</p></div><button className="primary-button" onClick={() => setCreateOpen(true)}><Plus size={17} /> Calculate quote</button></div><section className="panel module-panel"><div className="panel-heading"><div><p className="section-kicker">{visibleQuotes.length} items</p><h2>Recent quotations</h2></div><button className="ghost-button">Export <ArrowUpRight size={14} /></button></div><div className="module-list">{visibleQuotes.map((quote, index) => <div className="module-row" key={quote}><div className={`module-icon ${["mint", "blue", "violet", "amber"][index % 4]}`}><FileText size={17} /></div><div><b>{quote}</b><span>{index === 0 ? "Created today" : `Updated ${index + 1} days ago`}</span></div><StatusBadge status={index === 0 ? "Draft" : "Accepted"} /><ArrowUpRight size={16} /></div>)}</div></section>{createOpen && <div className="modal-scrim"><form className="create-modal" onSubmit={calculateQuote}><div className="panel-heading"><div><p className="section-kicker">New calculation</p><h2>Calculate quote</h2></div><button type="button" className="icon-button" onClick={() => setCreateOpen(false)} aria-label="Close form"><X size={18} /></button></div><label>Client name<input required value={form.clientName} onChange={(event) => setForm({ ...form, clientName: event.target.value })} /></label><label>Project description<input required value={form.description} onChange={(event) => setForm({ ...form, description: event.target.value })} /></label><label>Product<select value={form.productCode} onChange={(event) => setForm({ ...form, productCode: event.target.value })}><option value="A-100">Wall Panel 1200x3000</option><option value="A-200">Roof Insulation 150 mm</option></select></label><div className="form-grid"><label>Quantity<input required type="number" min="1" value={form.quantity} onChange={(event) => setForm({ ...form, quantity: event.target.value })} /></label><label>Labor hours<input required type="number" min="0" value={form.laborHours} onChange={(event) => setForm({ ...form, laborHours: event.target.value })} /></label></div><label>Target margin %<input required type="number" min="0" value={form.margin} onChange={(event) => setForm({ ...form, margin: event.target.value })} /></label>{saveError && <p className="form-error">{saveError}</p>}<div className="modal-actions"><button type="button" className="ghost-button" onClick={() => setCreateOpen(false)}>Cancel</button><button type="submit" className="primary-button" disabled={saving}>{saving ? "Calculating..." : "Calculate quote"}</button></div></form></div>}</div>;
  return <div className="page-content module-page"><div className="module-heading"><div><p className="eyebrow">Myynti</p><h1>Tarjoukset</h1><p className="subheading">Hyväksy tarjous ja siirrä se suoraan projektinhallintaan.</p></div><button className="primary-button" onClick={() => setCreateOpen(true)}><Plus size={17} /> Laske tarjous</button></div><section className="panel module-panel"><div className="panel-heading"><div><p className="section-kicker">{visibleQuotes.length} tarjousta</p><h2>Viimeisimmät tarjoukset</h2></div><button className="ghost-button">Vie <ArrowUpRight size={14} /></button></div><div className="module-list">{visibleQuotes.map((quote, index) => <div className="module-row" key={quote.id}><div className={`module-icon ${["mint", "blue", "violet", "amber"][index % 4]}`}><FileText size={17} /></div><div><b>{quote.quoteNumber} · {quote.title}</b><span>{quote.totalAmount.toLocaleString("fi-FI")} € · voimassa {quote.validityDate}</span></div><StatusBadge status={quote.status} />{quote.status === "ACCEPTED" && <button className="ghost-button compact-action" onClick={() => void convertToProject(quote)} disabled={convertingId === quote.id}>{convertingId === quote.id ? "Luodaan..." : "Luo projekti"}</button>}<ArrowUpRight size={16} /></div>)}</div>{saveError && <p className="form-error">{saveError}</p>}</section>{createOpen && <div className="modal-scrim"><form className="create-modal" onSubmit={calculateQuote}><div className="panel-heading"><div><p className="section-kicker">Uusi laskelma</p><h2>Laske tarjous</h2></div><button type="button" className="icon-button" onClick={() => setCreateOpen(false)} aria-label="Sulje lomake"><X size={18} /></button></div><label>Asiakas<input required value={form.clientName} onChange={(event) => setForm({ ...form, clientName: event.target.value })} /></label><label>Projektin kuvaus<input required value={form.description} onChange={(event) => setForm({ ...form, description: event.target.value })} /></label><label>Tuote<select value={form.productCode} onChange={(event) => setForm({ ...form, productCode: event.target.value })}><option value="A-100">Wall Panel 1200x3000</option><option value="A-200">Roof Insulation 150 mm</option></select></label><div className="form-grid"><label>Määrä<input required type="number" min="1" value={form.quantity} onChange={(event) => setForm({ ...form, quantity: event.target.value })} /></label><label>Työtunnit<input required type="number" min="0" value={form.laborHours} onChange={(event) => setForm({ ...form, laborHours: event.target.value })} /></label></div><label>Marginaali<input required type="number" min="0" value={form.margin} onChange={(event) => setForm({ ...form, margin: event.target.value })} /></label>{saveError && <p className="form-error">{saveError}</p>}<div className="modal-actions"><button type="button" className="ghost-button" onClick={() => setCreateOpen(false)}>Peruuta</button><button type="submit" className="primary-button" disabled={saving}>{saving ? "Lasketaan..." : "Laske tarjous"}</button></div></form></div>}</div>;

}

function InvoiceModuleView({ search }: { search: string }) {
  const [filter, setFilter] = useState<"ALL" | "DRAFT" | "SENT" | "OVERDUE" | "PAID">("ALL");
  const [selected, setSelected] = useState<number>(1);
  const [invoices, setInvoices] = useState([
    { id: 1, number: "L-1048", customer: "Kallio & Co.", project: "Ilmalämpöpumpun asennus", date: "4.12.2026", due: "18.12.2026", amount: 4280, status: "SENT" },
    { id: 2, number: "L-1047", customer: "Pohjoinen Kulma Oy", project: "Sähkötöiden vikakorjaus", date: "1.12.2026", due: "15.12.2026", amount: 8640, status: "OVERDUE" },
    { id: 3, number: "L-1046", customer: "Mira Salonen", project: "Terassin vesieristys", date: "29.11.2026", due: "13.12.2026", amount: 2750, status: "PAID" },
    { id: 4, number: "L-1045", customer: "Helsingin Kiinteistöt Oy", project: "Toimistokiinteistön huolto", date: "3.12.2026", due: "17.12.2026", amount: 3250, status: "DRAFT" },
  ]);
  const statusLabels = { DRAFT: "Luonnos", SENT: "Lähetetty", OVERDUE: "Erääntynyt", PAID: "Maksettu" };
  const visibleInvoices = invoices.filter((invoice) => (filter === "ALL" || invoice.status === filter) && `${invoice.number} ${invoice.customer} ${invoice.project}`.toLowerCase().includes(search.toLowerCase()));
  const current = visibleInvoices.find((invoice) => invoice.id === selected) ?? visibleInvoices[0];
  const paidTotal = invoices.filter((invoice) => invoice.status === "PAID").reduce((sum, invoice) => sum + invoice.amount, 0);
  const openTotal = invoices.filter((invoice) => invoice.status !== "PAID").reduce((sum, invoice) => sum + invoice.amount, 0);

  return <div className="page-content module-page invoice-page">
    <div className="module-heading"><div><p className="eyebrow">Suomalainen laskutus</p><h1>Laskut</h1><p className="subheading">Seuraa laskuja, eräpäiviä ja maksuvirtaa yhdestä näkymästä.</p></div><div className="quick-create"><button className="ghost-button">Vie raportti</button><button className="primary-button"><Plus size={17} /> Luo lasku</button></div></div>
    <div className="invoice-summary"><button className="summary-card" onClick={() => setFilter("ALL")}><span>Kaikki avoinna</span><strong>{openTotal.toLocaleString("fi-FI")} €</strong><small>{invoices.filter((invoice) => invoice.status !== "PAID").length} laskua</small></button><button className="summary-card" onClick={() => setFilter("OVERDUE")}><span>Erääntyneet</span><strong>{invoices.filter((invoice) => invoice.status === "OVERDUE").reduce((sum, invoice) => sum + invoice.amount, 0).toLocaleString("fi-FI")} €</strong><small>Vaatii muistutuksen</small></button><button className="summary-card" onClick={() => setFilter("PAID")}><span>Maksetut</span><strong>{paidTotal.toLocaleString("fi-FI")} €</strong><small>Tässä kuussa</small></button></div>
    <div className="invoice-toolbar"><div className="invoice-filters"><button className={filter === "ALL" ? "active" : ""} onClick={() => setFilter("ALL")}>Kaikki</button><button className={filter === "DRAFT" ? "active" : ""} onClick={() => setFilter("DRAFT")}>Luonnokset</button><button className={filter === "SENT" ? "active" : ""} onClick={() => setFilter("SENT")}>Lähetetyt</button><button className={filter === "OVERDUE" ? "active" : ""} onClick={() => setFilter("OVERDUE")}>Erääntyneet</button><button className={filter === "PAID" ? "active" : ""} onClick={() => setFilter("PAID")}>Maksetut</button></div><button className="ghost-button">Viimeiset 30 pv <ChevronDown size={14} /></button></div>
    <div className="invoice-layout"><section className="panel invoice-list-panel"><div className="invoice-table-head"><span>Lasku</span><span>Asiakas</span><span>Eräpäivä</span><span>Summa</span></div>{visibleInvoices.map((invoice) => <button className={current?.id === invoice.id ? "invoice-row active" : "invoice-row"} key={invoice.id} onClick={() => setSelected(invoice.id)}><div><b>{invoice.number}</b><span>{invoice.project}</span></div><div><b>{invoice.customer}</b><span className={`invoice-status ${invoice.status.toLowerCase()}`}>{statusLabels[invoice.status as keyof typeof statusLabels]}</span></div><span>{invoice.due}</span><strong>{invoice.amount.toLocaleString("fi-FI")} €</strong></button>)}</section><aside className="panel invoice-detail-panel">{current ? <><div className="invoice-detail-head"><div><p className="section-kicker">Lasku {current.number}</p><h2>{current.customer}</h2></div><span className={`invoice-status ${current.status.toLowerCase()}`}>{statusLabels[current.status as keyof typeof statusLabels]}</span></div><div className="invoice-detail-amount"><span>Maksettava</span><strong>{current.amount.toLocaleString("fi-FI")} €</strong><small>sis. alv 25,5 %</small></div><dl><div><dt>Laskupäivä</dt><dd>{current.date}</dd></div><div><dt>Eräpäivä</dt><dd>{current.due}</dd></div><div><dt>Maksettava tilille</dt><dd>FI00 0000 0000 0000</dd></div><div><dt>Viitenumero</dt><dd>{current.number.replace("L-", "")}</dd></div></dl><div className="invoice-detail-actions"><button className="ghost-button">Lataa PDF</button><button className="primary-button" onClick={() => setInvoices((items) => items.map((invoice) => invoice.id === current.id ? { ...invoice, status: "PAID" } : invoice))}>Merkitse maksetuksi</button></div></> : <div className="empty-state">Ei laskuja suodattimella.</div>}</aside></div>
  </div>;
}

function LiveQuoteModuleView({ search }: { search: string }) {
  const [quotes, setQuotes] = useState<QuoteRecord[]>([]);
  const [error, setError] = useState("");

  const loadQuotes = () => fetch("/backend/quotes", { headers: getAuthHeaders() })
    .then((response) => response.ok ? response.json() : Promise.reject(new Error("Tarjouksia ei voitu ladata")))
    .then((data: QuoteRecord[]) => setQuotes(data));

  useEffect(() => { loadQuotes().catch(() => setError("Tarjousten lataus epäonnistui")); }, []);

  const convertToProject = async (quote: QuoteRecord) => {
    setError("");
    try {
      const response = await fetch(`/backend/quotes/${quote.id}/convert-to-project`, {
        method: "POST",
        headers: { ...getAuthHeaders(), "Content-Type": "application/json" },
        body: JSON.stringify({ name: quote.title }),
      });
      if (!response.ok) throw new Error("Vain hyväksytty tarjous voidaan muuntaa projektiksi");
      await loadQuotes();
    } catch (conversionError) {
      setError(conversionError instanceof Error ? conversionError.message : "Projektin luonti epäonnistui");
    }
  };

  const visibleQuotes = quotes.filter((quote) => `${quote.quoteNumber} ${quote.title}`.toLowerCase().includes(search.toLowerCase()));
  return <div className="page-content module-page"><div className="module-heading"><div><p className="eyebrow">Myynti</p><h1>Tarjoukset</h1><p className="subheading">Muunna hyväksytty tarjous projektiksi yhdellä painikkeella.</p></div></div><section className="panel module-panel"><div className="panel-heading"><div><p className="section-kicker">{visibleQuotes.length} tarjousta</p><h2>Tarjoukset</h2></div></div>{error && <p className="form-error">{error}</p>}<div className="module-list">{visibleQuotes.map((quote, index) => <div className="module-row" key={quote.id}><div className={`module-icon ${["mint", "blue", "violet", "amber"][index % 4]}`}><FileText size={17} /></div><div><b>{quote.quoteNumber} · {quote.title}</b><span>{Number(quote.totalAmount).toLocaleString("fi-FI")} € · voimassa {quote.validityDate}</span></div><StatusBadge status={quote.status} />{quote.status === "ACCEPTED" && <button className="ghost-button compact-action" onClick={() => void convertToProject(quote)}>Luo projekti</button>}<ArrowUpRight size={16} /></div>)}{visibleQuotes.length === 0 && <div className="empty-state">Tarjouksia ei löytynyt.</div>}</div></section></div>;
}

function MaterialModuleView({ search }: { search: string }) {
  const [materials, setMaterials] = useState<string[]>([]);
  const [createOpen, setCreateOpen] = useState(false);
  const [form, setForm] = useState({ name: "", sku: "", category: "", salesPrice: "", stockQuantity: "", reorderPoint: "" });
  const [saving, setSaving] = useState(false);
  const [saveError, setSaveError] = useState("");

  useEffect(() => {
    fetch("/backend/materials", { headers: getAuthHeaders() })
      .then((response) => response.ok ? response.json() : Promise.reject(new Error("Materials unavailable")))
      .then((data: unknown) => setMaterials(toModuleRecords("Materials", data)))
      .catch(() => setMaterials([]));
  }, []);

  const visibleMaterials = materials.filter((material) => material.toLowerCase().includes(search.toLowerCase()));
  const createMaterial = async (event: React.FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    setSaving(true);
    setSaveError("");
    try {
      const response = await fetch("/backend/materials", {
        method: "POST",
        headers: { ...getAuthHeaders(), "Content-Type": "application/json" },
        body: JSON.stringify({ ...form, purchasePrice: Number(form.salesPrice || 0) * 0.65, salesPrice: Number(form.salesPrice), vat: 24, stockQuantity: Number(form.stockQuantity || 0), reorderPoint: Number(form.reorderPoint || 0) }),
      });
      if (!response.ok) throw new Error("Material could not be created");
      const created = await response.json() as { sku: string; name: string };
      setMaterials((current) => [...current, `${created.sku} · ${created.name}`]);
      setForm({ name: "", sku: "", category: "", salesPrice: "", stockQuantity: "", reorderPoint: "" });
      setCreateOpen(false);
    } catch (error) {
      setSaveError(error instanceof Error ? error.message : "Material could not be created");
    } finally {
      setSaving(false);
    }
  };

  return <div className="page-content module-page"><div className="module-heading"><div><p className="eyebrow">Inventory module</p><h1>Materials</h1><p className="subheading">Keep stock, pricing, and reorder points under control.</p></div><button className="primary-button" onClick={() => setCreateOpen(true)}><Plus size={17} /> Add material</button></div><section className="panel module-panel"><div className="panel-heading"><div><p className="section-kicker">{visibleMaterials.length} items</p><h2>Material catalog</h2></div><button className="ghost-button">Export <ArrowUpRight size={14} /></button></div><div className="module-list">{visibleMaterials.map((material, index) => <div className="module-row" key={material}><div className={`module-icon ${["mint", "blue", "violet", "amber"][index % 4]}`}><Package size={17} /></div><div><b>{material}</b><span>{index === 0 ? "Stock checked today" : `Stock checked ${index + 1} days ago`}</span></div><StatusBadge status={index === 1 ? "At risk" : "Active"} /><ArrowUpRight size={16} /></div>)}</div></section>{createOpen && <div className="modal-scrim"><form className="create-modal" onSubmit={createMaterial}><div className="panel-heading"><div><p className="section-kicker">New inventory item</p><h2>Add material</h2></div><button type="button" className="icon-button" onClick={() => setCreateOpen(false)} aria-label="Close form"><X size={18} /></button></div><label>Material name<input required value={form.name} onChange={(event) => setForm({ ...form, name: event.target.value })} /></label><label>SKU<input required value={form.sku} onChange={(event) => setForm({ ...form, sku: event.target.value })} /></label><label>Category<input value={form.category} onChange={(event) => setForm({ ...form, category: event.target.value })} /></label><div className="form-grid"><label>Sales price<input required type="number" min="0" step="0.01" value={form.salesPrice} onChange={(event) => setForm({ ...form, salesPrice: event.target.value })} /></label><label>Stock quantity<input required type="number" min="0" step="0.01" value={form.stockQuantity} onChange={(event) => setForm({ ...form, stockQuantity: event.target.value })} /></label></div><label>Reorder point<input required type="number" min="0" step="0.01" value={form.reorderPoint} onChange={(event) => setForm({ ...form, reorderPoint: event.target.value })} /></label>{saveError && <p className="form-error">{saveError}</p>}<div className="modal-actions"><button type="button" className="ghost-button" onClick={() => setCreateOpen(false)}>Cancel</button><button type="submit" className="primary-button" disabled={saving}>{saving ? "Saving..." : "Add material"}</button></div></form></div>}</div>;
}

function toModuleRecords(section: string, data: unknown): string[] {
  if (!Array.isArray(data)) return [];
  return data.map((item) => {
    if (!item || typeof item !== "object") return String(item);
    const record = item as Record<string, unknown>;
    if (section === "Customers") return String(record.name ?? "Unnamed customer");
    if (section === "Quotations") return `${String(record.quoteNumber ?? "Quote")} · ${String(record.title ?? "Untitled")}`;
    if (section === "Projects") return `PR-${String(record.id ?? "0000").padStart(4, "0")} · ${String(record.name ?? "Untitled project")}`;
    if (section === "Tasks") return String(record.title ?? "Untitled task");
    if (section === "Materials") return `${String(record.sku ?? "Material")} · ${String(record.name ?? "Unnamed material")}`;
    return String(record.name ?? record.title ?? "Workspace record");
  });
}
