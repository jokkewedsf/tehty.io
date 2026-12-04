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
  { number: "PR-2408", name: "Kallion asuntoremontti", customer: "Kallio & Co.", status: "Active", progress: 72, color: "mint", team: "MK" },
  { number: "PR-2411", name: "Lauttasaaren toimistourakka", customer: "Northline Studios", status: "Planning", progress: 34, color: "blue", team: "AL" },
  { number: "PR-2397", name: "Harjun terassin uusinta", customer: "Mira Salonen", status: "At risk", progress: 58, color: "amber", team: "JS" },
  { number: "PR-2389", name: "Hietalahden ilmanvaihtoremontti", customer: "Helsinki Properties", status: "Completed", progress: 100, color: "purple", team: "RK" },
];

const navItems = [
  { label: "Overview", icon: LayoutDashboard },
  { label: "Customers", icon: Users },
  { label: "Quotations", icon: FileText, count: "4" },
  { label: "Projects", icon: FolderKanban, active: true },
  { label: "Tasks", icon: CheckCircle2 },
  { label: "Schedule", icon: CalendarDays },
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

const sectionLabels: Record<string, string> = { Overview: "Yleiskatsaus", Customers: "Asiakkaat", Quotations: "Tarjoukset", Projects: "Projektit", Tasks: "Tehtävät", Schedule: "Aikataulu", "Time tracking": "Tuntikirjaus", Materials: "Materiaalit", Reports: "Raportit", Settings: "Asetukset" };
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

    try {
      const response = await fetch("/backend/auth/login", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ email: loginForm.email, password: loginForm.password }),
      });

      if (!response.ok) {
        throw new Error("Virheellinen sähköposti tai salasana");
      }

      const payload = await response.json() as { email?: string; tenantId?: number; token?: string };
      const session: AuthSession = {
        email: payload.email ?? loginForm.email,
        password: loginForm.password,
        tenantId: String(payload.tenantId ?? loginForm.tenantId ?? "1"),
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
            <div className="brand-mark">W</div>
            <h1>WorkFlow Hub</h1>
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
          <div className="brand-mark">W</div>
          <div><strong>WorkFlow</strong><span>HUB</span></div>
          <button className="icon-button mobile-close" onClick={() => setSidebarOpen(false)} aria-label="Close navigation"><X size={18} /></button>
        </div>
        <div className="workspace-switcher"><div className="workspace-avatar">N</div><div><small>Workspace</small><b>Nordic Build Oy</b></div><ChevronDown size={15} /></div>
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
          <div className="welcome-row"><div><p className="eyebrow">Maanantai 14. lokakuuta 2024</p><h1>Hyvää huomenta, Emilia <span>✦</span></h1><p className="subheading">Tässä tämän päivän tärkeimmät asiat.</p></div><button className="primary-button"><Plus size={17} /> Luo uusi <ChevronDown size={15} /></button></div>
          <div className="stats-grid"><StatCard label="Avoimet projektit" value={String(dashboard.openProjectCount)} change={`${dashboard.projectCount} projektia työtilassa`} icon={<FolderKanban size={18} />} accent="mint" /><StatCard label="Asiakkaat" value={String(dashboard.customerCount)} change="Tiedot työtilasta" icon={<Users size={18} />} accent="blue" /><StatCard label="Avoimet tehtävät" value={String(dashboard.taskCount)} change="Tiimisi tehtävät" icon={<Clock3 size={18} />} accent="violet" /><StatCard label="Tarjoukset" value={String(dashboard.quoteCount)} change="Tiedot työtilasta" icon={<FileText size={18} />} accent="amber" /> </div>
          <div className="dashboard-grid"><section className="panel pipeline-panel"><div className="panel-heading"><div><p className="section-kicker">Sales pulse</p><h2>Pipeline overview</h2></div><button className="ghost-button">This quarter <ChevronDown size={14} /></button></div><div className="pipeline-value">€284,600 <span>+18.4%</span></div><div className="chart" aria-label="Pipeline trend"><div className="chart-grid"><i /><i /><i /><i /></div><svg viewBox="0 0 700 190" preserveAspectRatio="none"><defs><linearGradient id="chartFill" x1="0" x2="0" y1="0" y2="1"><stop offset="0" stopColor="#4b9c87" stopOpacity=".28" /><stop offset="1" stopColor="#4b9c87" stopOpacity="0" /></linearGradient></defs><path d="M0 160 C65 148, 62 132, 120 140 S185 111, 238 120 S298 80, 350 100 S420 82, 465 88 S520 46, 580 67 S640 40, 700 24 L700 190 L0 190Z" fill="url(#chartFill)" /><path d="M0 160 C65 148, 62 132, 120 140 S185 111, 238 120 S298 80, 350 100 S420 82, 465 88 S520 46, 580 67 S640 40, 700 24" fill="none" stroke="#4b9c87" strokeWidth="3" /></svg></div><div className="chart-labels"><span>Jul</span><span>Aug</span><span>Sep</span><span>Oct</span><span>Nov</span><span>Dec</span></div></section><section className="panel week-panel"><div className="panel-heading"><div><p className="section-kicker">Your week</p><h2>Today&apos;s focus</h2></div><button className="more-button" aria-label="More options"><MoreHorizontal size={18} /></button></div><div className="focus-list"><FocusItem time="08:30" title="Site visit · Kallio residence" meta="Kallio & Co. · 2h" color="mint" /><FocusItem time="11:00" title="Team stand-up" meta="Meeting room A · 30m" color="blue" /><FocusItem time="13:30" title="Review quotation Q-1048" meta="Northline Studios · 1h" color="violet" /><FocusItem time="15:00" title="Material delivery" meta="Harju terrace · 45m" color="amber" /></div><button className="full-link">Open calendar <ArrowUpRight size={15} /></button></section></div>
          <div className="lower-grid"><section className="panel projects-panel"><div className="panel-heading"><div><p className="section-kicker">Delivery</p><h2>Active projects</h2></div><button className="ghost-button">View all <ArrowUpRight size={14} /></button></div><div className="table-wrap"><table><thead><tr><th>Project</th><th>Customer</th><th>Status</th><th>Progress</th><th>Lead</th></tr></thead><tbody>{visibleProjects.map((project) => <tr key={project.number}><td><b>{project.name}</b><span>{project.number}</span></td><td>{project.customer}</td><td><StatusBadge status={project.status} /></td><td><div className="progress-cell"><div className="progress-track"><i className={project.color} style={{ width: `${project.progress}%` }} /></div><span>{project.progress}%</span></div></td><td><div className="mini-avatar">{project.team}</div></td></tr>)}</tbody></table></div></section><section className="panel tasks-panel"><div className="panel-heading"><div><p className="section-kicker">To do</p><h2>My tasks <span className="task-count">4</span></h2></div><button className="more-button" aria-label="More options"><MoreHorizontal size={18} /></button></div><div className="task-list">{["Confirm tile delivery window", "Send revised Kallio quote", "Upload site progress photos", "Approve hours for week 41"].map((task, index) => <button className="task-row" key={task} onClick={() => setChecked((current) => current.includes(index) ? current.filter((item) => item !== index) : [...current, index])}><span className={checked.includes(index) ? "check checked" : "check"}>{checked.includes(index) && <CheckCircle2 size={18} />}</span><span className={checked.includes(index) ? "task-text done" : "task-text"}>{task}</span><span className={index === 1 ? "task-date urgent" : "task-date"}>{index === 1 ? "Today" : index === 3 ? "Tomorrow" : "Oct " + (15 + index)}</span></button>)}</div><button className="full-link">Open task board <ArrowUpRight size={15} /></button></section></div>
        </div> : <ModuleView section={activeSection} search={search} />}
      </section>
    </main>
  );
}

function StatCard({ label, value, change, icon, accent }: { label: string; value: string; change: string; icon: React.ReactNode; accent: string }) { return <div className="stat-card"><div className={`stat-icon ${accent}`}>{icon}</div><p>{label}</p><strong>{value}</strong><span>{change}</span></div> }
function StatusBadge({ status }: { status: string }) { return <span className={`status-badge ${status.toLowerCase().replace(" ", "-")}`}><i />{statusLabel(status)}</span> }
function FocusItem({ time, title, meta, color }: { time: string; title: string; meta: string; color: string }) { return <div className="focus-item"><time>{time}</time><div className={`focus-line ${color}`} /><div><b>{title}</b><span>{meta}</span></div></div> }

function ModuleView({ section, search }: { section: string; search: string }) {
  const fallbackRecords: Record<string, string[]> = {
    Customers: ["Kallio & Co.", "Northline Studios", "Mira Salonen", "Helsinki Properties"],
    Quotations: ["Q-1048 · Northline Studios", "Q-1047 · Kallio & Co.", "Q-1046 · Mira Salonen", "Q-1045 · Helsinki Properties"],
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
  if (section === "Time tracking") return <TimeTrackingModuleView search={search} />;
  if (section === "Tasks") return <TaskModuleView search={search} />;
  if (section === "Quotations") return <LiveQuoteModuleView search={search} />;
  if (section === "Materials") return <MaterialModuleView search={search} />;

  return <div className="page-content module-page"><div className="module-heading"><div><p className="eyebrow">Työtilan moduuli</p><h1>{label(section)}</h1><p className="subheading">Keskitetty näkymä: {label(section).toLowerCase()}.</p></div><button className="primary-button" onClick={() => canCreateCustomer && setCreateOpen(true)}><Plus size={17} /> Luo uusi</button></div><section className="panel module-panel"><div className="panel-heading"><div><p className="section-kicker">{visibleRecords.length} kohdetta</p><h2>Viimeisimmät: {label(section).toLowerCase()}</h2></div><button className="ghost-button">Vie <ArrowUpRight size={14} /></button></div><div className="module-list">{visibleRecords.map((record, index) => <div className="module-row" key={record}><div className={`module-icon ${["mint", "blue", "violet", "amber"][index % 4]}`}><FileText size={17} /></div><div><b>{record}</b><span>{index === 0 ? "Päivitetty tänään" : `Päivitetty ${index + 1} päivää sitten`}</span></div><StatusBadge status={index === 0 ? "Active" : "Planning"} /><ArrowUpRight size={16} /></div>)}{visibleRecords.length === 0 && <div className="empty-state">Vastaavia tietoja ei löytynyt.</div>}</div></section>{createOpen && <div className="modal-scrim"><form className="create-modal" onSubmit={createCustomer}><div className="panel-heading"><div><p className="section-kicker">Uusi kohde</p><h2>Lisää asiakas</h2></div><button type="button" className="icon-button" onClick={() => setCreateOpen(false)} aria-label="Sulje lomake"><X size={18} /></button></div><label>Yrityksen tai asiakkaan nimi<input required value={newCustomer.name} onChange={(event) => setNewCustomer({ ...newCustomer, name: event.target.value })} /></label><label>Sähköposti<input type="email" value={newCustomer.email} onChange={(event) => setNewCustomer({ ...newCustomer, email: event.target.value })} /></label><label>Kaupunki<input value={newCustomer.city} onChange={(event) => setNewCustomer({ ...newCustomer, city: event.target.value })} /></label>{saveError && <p className="form-error">{saveError}</p>}<div className="modal-actions"><button type="button" className="ghost-button" onClick={() => setCreateOpen(false)}>Peruuta</button><button type="submit" className="primary-button" disabled={saving}>{saving ? "Tallennetaan..." : "Luo asiakas"}</button></div></form></div>}</div>;
}

function ProjectModuleView({ search }: { search: string }) {
  const [projects, setProjects] = useState<string[]>([]);
  const [createOpen, setCreateOpen] = useState(false);
  const [form, setForm] = useState({ name: "", clientName: "", budget: "" });
  const [saving, setSaving] = useState(false);
  const [saveError, setSaveError] = useState("");

  useEffect(() => {
    fetch("/backend/projects", { headers: getAuthHeaders() })
      .then((response) => response.ok ? response.json() : Promise.reject(new Error("Projects unavailable")))
      .then((data: unknown) => setProjects(toModuleRecords("Projects", data)))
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

  return <div className="page-content module-page"><div className="module-heading"><div><p className="eyebrow">Workspace module</p><h1>Projects</h1><p className="subheading">Track delivery, budgets, and active work.</p></div><button className="primary-button" onClick={() => setCreateOpen(true)}><Plus size={17} /> Create project</button></div><section className="panel module-panel"><div className="panel-heading"><div><p className="section-kicker">{visibleProjects.length} items</p><h2>Recent projects</h2></div><button className="ghost-button">Export <ArrowUpRight size={14} /></button></div><div className="module-list">{visibleProjects.map((project, index) => <div className="module-row" key={project}><div className={`module-icon ${["mint", "blue", "violet", "amber"][index % 4]}`}><FolderKanban size={17} /></div><div><b>{project}</b><span>{index === 0 ? "Updated today" : `Updated ${index + 1} days ago`}</span></div><StatusBadge status={index === 0 ? "Active" : "Planning"} /><ArrowUpRight size={16} /></div>)}</div></section>{createOpen && <div className="modal-scrim"><form className="create-modal" onSubmit={createProject}><div className="panel-heading"><div><p className="section-kicker">New record</p><h2>Add project</h2></div><button type="button" className="icon-button" onClick={() => setCreateOpen(false)} aria-label="Close form"><X size={18} /></button></div><label>Project name<input required value={form.name} onChange={(event) => setForm({ ...form, name: event.target.value })} /></label><label>Client name<input required value={form.clientName} onChange={(event) => setForm({ ...form, clientName: event.target.value })} /></label><label>Budget<input required type="number" min="0" step="0.01" value={form.budget} onChange={(event) => setForm({ ...form, budget: event.target.value })} /></label>{saveError && <p className="form-error">{saveError}</p>}<div className="modal-actions"><button type="button" className="ghost-button" onClick={() => setCreateOpen(false)}>Cancel</button><button type="submit" className="primary-button" disabled={saving}>{saving ? "Saving..." : "Create project"}</button></div></form></div>}</div>;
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

  return <div className="page-content module-page"><div className="module-heading"><div><p className="eyebrow">Workspace module</p><h1>Tasks</h1><p className="subheading">Keep the team moving with clear next actions.</p></div><button className="primary-button" onClick={() => setCreateOpen(true)}><Plus size={17} /> Create task</button></div><section className="panel module-panel"><div className="panel-heading"><div><p className="section-kicker">{visibleTasks.length} items</p><h2>Recent tasks</h2></div><button className="ghost-button">Export <ArrowUpRight size={14} /></button></div><div className="module-list">{visibleTasks.map((task, index) => <div className="module-row" key={task}><div className={`module-icon ${["mint", "blue", "violet", "amber"][index % 4]}`}><CheckCircle2 size={17} /></div><div><b>{task}</b><span>{index === 0 ? "Due today" : `Due in ${index + 1} days`}</span></div><StatusBadge status={index === 0 ? "Active" : "Planning"} /><ArrowUpRight size={16} /></div>)}</div></section>{createOpen && <div className="modal-scrim"><form className="create-modal" onSubmit={createTask}><div className="panel-heading"><div><p className="section-kicker">New record</p><h2>Add task</h2></div><button type="button" className="icon-button" onClick={() => setCreateOpen(false)} aria-label="Close form"><X size={18} /></button></div><label>Task title<input required value={form.title} onChange={(event) => setForm({ ...form, title: event.target.value })} /></label><label>Project<select value={form.projectId} onChange={(event) => setForm({ ...form, projectId: event.target.value })}><option value="1">Kallio residence renovation</option><option value="2">Lauttasaari office fit-out</option><option value="3">Harju terrace rebuild</option></select></label><label>Priority<select value={form.priority} onChange={(event) => setForm({ ...form, priority: event.target.value })}><option value="NORMAL">Normal</option><option value="HIGH">High</option><option value="URGENT">Urgent</option></select></label><label>Due date<input type="date" value={form.dueDate} onChange={(event) => setForm({ ...form, dueDate: event.target.value })} /></label>{saveError && <p className="form-error">{saveError}</p>}<div className="modal-actions"><button type="button" className="ghost-button" onClick={() => setCreateOpen(false)}>Cancel</button><button type="submit" className="primary-button" disabled={saving}>{saving ? "Saving..." : "Create task"}</button></div></form></div>}</div>;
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
