"use client";

import { ConstructionPanel } from "./construction-panel";
import { BankImport } from "./bank-import";
import { fiDate, fiNumber } from "@/lib/format";
import { FormEvent, useEffect, useState } from "react";
import { MoreHorizontal, SlidersHorizontal } from "lucide-react";
import { JobSiteLine, SitesCard } from "./contracts-view";
import { JobResourcesCard } from "./resources-view";
import { PriceRulesCard } from "./price-rules-card";
import { StockLocationSelect } from "./stock-view";
import { DELIVERY_NAMES, LANGUAGE_NAMES } from "@/lib/invoice-language";
import { JobViewEditor, arrangeTiles, infoCardsOf, useJobView } from "./job-view";
import { AlertCircle, AlertTriangle, ArrowLeft, ArrowUpRight, BookOpen, Calculator, CalendarCheck, ClipboardCheck, ChevronDown, ChevronUp, Clock, FileText, FolderOpen, HardHat, Info, Landmark, Layers, ListChecks, Map as MapIcon, MapPin, Pencil, PenLine, Phone, Plus, Receipt, ShoppingCart, TrendingUp } from "lucide-react";
import { request } from "@/lib/api";
import { downloadInvoicePdf, downloadQuotePdf } from "@/lib/pdf";
import { DEMO_IBAN_NOTE, invoiceSheet, isDemoIban, lineRow, quoteSheet, sellerFromCompany, sellerFromInvoice } from "@/lib/payments";
import { labelStatus } from "@/lib/labels";
import { VAT_LABEL, formatEuro, formatViite, householdCredit, money, todayIso } from "@/lib/money";
import type { BudgetLineOption, Company, Customer, HubSummary, Invoice, JobContact, JobMaterial, Material, Project, Quote, Site, Task, Timesheet, WorkType } from "@/lib/types";
import { weekdayShort, type Technician } from "@/lib/schedule";
import { useData } from "@/lib/use-data";
import { Editor, Field, StateMessage, StatusBadge } from "./ui";
import { BudgetLineSelect, CostPanel, RebookSelect, readBudgetLine } from "./cost-panel";
import { BillingPanel } from "./billing-panel";
import { WorkTypesPanel } from "./work-types-panel";
import { AddressPanel } from "./address-panel";
import { FormsPanel } from "./forms-panel";
import { OrdersPanel } from "./orders-panel";
import { SurveyCard } from "./survey-card";
import { CustomerFields, customerBody } from "./customer-form";
import { CustomerContactsEditor } from "./customer-contacts";
import { JobEditFields, jobBody } from "./job-form";
import { CustomerPortalButtons } from "./portal-settings";
import { InvoiceDraftEditor, NewInvoiceDialog } from "./invoice-editor";
import type { CompanySettings } from "@/lib/company-settings";
import { JobReportPanel } from "./job-report";
import { MessagesCard } from "./messages-card";
import { BillingStatusCard, ComplaintsPanel, ContactsCard, DiaryPanel, EconomyPanel, FilesPanel, HubTile, SignoffsPanel, SubJobsPanel, TasksPanel } from "./job-hub";

export { DispatchSchedule as Schedule } from "./schedule-view";

function useSave(reload: () => Promise<void>) {
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  const run = async (action: () => Promise<void>) => {
    setSaving(true);
    setError("");
    try {
      await action();
      await reload();
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : "Tallennus epäonnistui");
    } finally {
      setSaving(false);
    }
  };
  return { saving, error, setError, run };
}

function Breakdown({ labour, material, marginPercent, vat, total, customerType }: { labour: number; material: number; marginPercent: number; vat: number; total: number; customerType: string | null }) {
  const margin = money((labour + material) * (marginPercent / 100));
  const credit = householdCredit(labour, customerType === "PRIVATE");
  return (
    <div>
      <div className="kv"><span>Työ, veroton</span><b>{formatEuro(labour)}</b></div>
      <div className="kv"><span>Materiaalit, veroton</span><b>{formatEuro(material)}</b></div>
      {margin > 0 && <div className="kv"><span>Kate {marginPercent} %</span><b>{formatEuro(margin)}</b></div>}
      <div className="kv"><span>ALV {VAT_LABEL}</span><b>{formatEuro(vat)}</b></div>
      <div className="kv"><span>Yhteensä</span><b>{formatEuro(total)}</b></div>
      <p className="subheading credit-note">
        {credit.applies
          ? `Kotitalousvähennysarvio ${formatEuro(credit.estimate)}. 40 % työn osuudesta sis. alv (${formatEuro(credit.labourGross)}) on ${formatEuro(credit.raw)}, josta on vähennetty 150 €:n omavastuu. Katto on 2 100 € / henkilö / vuosi (2026). Omavastuu vähennetään vain kerran vuodessa, joten tämä on arvio tästä tositteesta, ei veropäätös.`
          : "Kotitalousvähennys lasketaan vain yksityisasiakkaan työn osuudesta. Yritysasiakkaalle arviota ei näytetä."}
      </p>
    </div>
  );
}

export function Overview({ onOpen, userName, isAdmin, children }: { onOpen: (section: string) => void; userName: string; isAdmin: boolean; children?: React.ReactNode }) {
  const dashboard = useData<import("@/lib/types").DashboardSummary>("/dashboard");
  const projects = useData<Project[]>("/projects");
  const tasks = useData<Task[]>("/tasks");
  const invoices = useData<Invoice[]>(isAdmin ? "/invoices" : null);
  const openTasks = (tasks.data ?? []).filter((task) => task.status !== "COMPLETED" && task.status !== "CANCELLED").length;
  const overdue = (invoices.data ?? []).filter((invoice) => invoice.status === "OVERDUE");
  const overdueSum = overdue.reduce((sum, invoice) => sum + invoice.total, 0);
  const todayIso = new Date().toISOString().slice(0, 10);
  const todays = (projects.data ?? []).filter((item) => item.scheduledStart?.startsWith(todayIso))
    .sort((x, y) => (x.scheduledStart ?? "").localeCompare(y.scheduledStart ?? ""));
  return (
    <div className="page-content">
      <div className="welcome-row">
        <div>
          <p className="eyebrow">{dashboard.data ? `${dashboard.data.companyName} · Y-tunnus ${dashboard.data.businessId}` : "\u00a0"}</p>
          <h1>Hei {userName.split(" ")[0]}</h1>
          <p className="subheading home-date">{new Date().toLocaleDateString("fi-FI", { weekday: "long", day: "numeric", month: "long" })}</p>
        </div>
        <div className="quick-create">
          {isAdmin && <button className="primary-button" type="button" onClick={() => onOpen("Tarjoukset")}><Plus size={16} /> Uusi tarjous</button>}
          <button className={isAdmin ? "ghost-button" : "primary-button"} type="button" onClick={() => onOpen(isAdmin ? "Työt" : "Oma päivä")}>{isAdmin ? <><Plus size={15} /> Uusi työ</> : "Oma päivä"}</button>
        </div>
      </div>
      <StateMessage loading={dashboard.loading} error={dashboard.error} onRetry={() => void dashboard.reload()} />
      {children}
      <div className="jobber-summary">
        <button className="summary-card" type="button" onClick={() => onOpen("Työt")}><CalendarCheck className="card-icon" size={22} /><span>Käynnissä tänään</span><strong>{dashboard.data?.todayJobCount ?? (projects.data ?? []).filter((item) => item.status === "ACTIVE").length}</strong><small>Aktiiviset työmaat</small></button>
        {isAdmin ? (
          <>
            <button className="summary-card" type="button" onClick={() => onOpen("Tunnit")}><Clock className="card-icon" size={22} /><span>Tunnit ilman laskua</span><strong>{dashboard.data?.unbilledHours != null ? fiNumber(dashboard.data.unbilledHours, 1) : "–"} h</strong><small>Ei vielä laskutettu</small></button>
            <button className="summary-card" type="button" onClick={() => onOpen("Tarjoukset")}><FileText className="card-icon" size={22} /><span>Avoimet tarjoukset</span><strong>{dashboard.data?.openQuoteCount ?? "–"}</strong><small>Luonnos tai lähetetty</small></button>
            <button className="summary-card" type="button" onClick={() => onOpen("Laskut")}><AlertCircle className="card-icon bad" size={22} /><span>Erääntyneet</span><strong>{formatEuro(overdueSum)}</strong><small>{overdue.length} laskua</small></button>
          </>
        ) : (
          <>
            <button className="summary-card" type="button" onClick={() => onOpen("Tehtävät")}><ListChecks className="card-icon" size={22} /><span>Avoimet tehtävät</span><strong>{openTasks}</strong><small>Aloittamatta tai käynnissä</small></button>
          </>
        )}
      </div>
      <div className="lower-grid">
        <section className="panel">
          <div className="panel-heading"><div><p className="section-kicker">{new Date().toLocaleDateString("fi-FI", { weekday: "long", day: "numeric", month: "numeric" })}</p><h2>Tänään työmailla</h2></div>
            <button className="ghost-button small-button" type="button" onClick={() => onOpen("Aikataulu")}>Kalenteri</button></div>
          {todays.length === 0 && !projects.loading && <p className="empty-state">Ei ajoitettuja käyntejä tänään.</p>}
          <div className="today-list">
            {todays.map((project) => (
              <button className="today-row" type="button" key={project.id} onClick={() => onOpen("Työt")}>
                <span className="today-time">{project.scheduledStart?.slice(11, 16)}<small>{project.scheduledEnd?.slice(11, 16)}</small></span>
                <span className="today-main"><b>{project.name}</b><small><MapPin size={13} /> {project.siteAddress || project.clientName}</small></span>
                <StatusBadge status={project.status} />
              </button>
            ))}
          </div>
          <div className="panel-heading jobs-heading"><div><p className="section-kicker">Työmaalla</p><h2>Käynnissä olevat työt</h2></div></div>
          <StateMessage loading={projects.loading} error={projects.error} empty={(projects.data ?? []).length === 0} onRetry={() => void projects.reload()} />
          <div className="progress-list">
            {(projects.data ?? []).filter((project) => project.status !== "COMPLETED").map((project) => (
              <button className="progress-row" type="button" key={project.id} onClick={() => onOpen("Työt")}>
                <span><b>{project.name}</b><small>{project.code} · {project.clientName}</small></span>
                <span className="progress-meter"><i style={{ width: `${Math.min(100, project.progressPercent)}%` }} /></span>
                <em>{project.progressPercent} %</em>
              </button>
            ))}
          </div>
        </section>
        <section className="panel">
          <div className="panel-heading"><div><p className="section-kicker">Tehtävät</p><h2>Seuraavat työt</h2></div></div>
          <StateMessage loading={tasks.loading} error={tasks.error} empty={(tasks.data ?? []).length === 0} onRetry={() => void tasks.reload()} />
          <div className="task-list">
            {(tasks.data ?? []).slice(0, 5).map((task) => (
              <div className="task-row" key={task.id}><span className="task-text">{task.title}</span><span className="task-date">{fiDate(task.dueDate)}</span></div>
            ))}
          </div>
        </section>
      </div>
    </div>
  );
}

export function Customers({ search, isOffice = true }: { search: string; isOffice?: boolean }) {
  const query = useData<Customer[]>("/customers");
  // Open jobs and unpaid invoices per customer, so the list shows who needs attention.
  const jobs = useData<Project[]>("/projects");
  const invoices = useData<Invoice[]>(isOffice ? "/invoices" : null);
  const today = todayIso();
  const openJobs = (id: number) => (jobs.data ?? []).filter((job) => job.customerId === id && job.status !== "COMPLETED" && job.status !== "CANCELLED").length;
  const unpaid = (id: number) => (invoices.data ?? []).filter((invoice) => invoice.customerId === id && invoice.status !== "PAID" && invoice.status !== "DRAFT" && invoice.status !== "CREDITED");
  const isLate = (id: number) => unpaid(id).some((invoice) => invoice.status === "OVERDUE" || invoice.dueDate < today);
  const [filter, setFilter] = useState<"all" | "jobs" | "late">("all");
  const matching = (query.data ?? []).filter((item) => `${item.name} ${item.city ?? ""}`.toLowerCase().includes(search.toLowerCase()));
  const rows = matching.filter((item) => filter === "all" || (filter === "jobs" ? openJobs(item.id) > 0 : isLate(item.id)));
  const [selected, setSelected] = useState<Customer | null>(null);
  const [editing, setEditing] = useState<Customer | "new" | null>(null);
  const save = useSave(query.reload);
  const draft = editing === "new" ? null : editing;
  return (
    <ModuleFrame title="Asiakkaat" kicker="Kenttäpalvelu" text="Yritykset ja kotitaloudet, joille työt tehdään." action="Uusi asiakas" onAction={() => setEditing("new")}>
      <StateMessage loading={query.loading} error={query.error} empty={!query.loading && matching.length === 0} onRetry={() => void query.reload()} />
      <div className="invoice-filters" role="group" aria-label="Näytä asiakkaat">
        {([["all", "Kaikki", matching.length], ["jobs", "Avoimia töitä", matching.filter((c) => openJobs(c.id) > 0).length],
          ...(isOffice ? [["late", "Erääntyneitä laskuja", matching.filter((c) => isLate(c.id)).length] as const] : [])] as const).map(([id, label, count]) => (
          <button key={id} type="button" className={filter === id ? "active" : ""} aria-pressed={filter === id} onClick={() => setFilter(id)}>{label} <small>{count}</small></button>
        ))}
      </div>
      <div className="split">
        <section className="panel module-panel">
          <div className="module-list">
            {rows.map((customer) => (
              <button className="module-row row-button" type="button" key={customer.id} onClick={() => setSelected(customer)}>
                <div><b>{customer.name}</b><span>{[customer.city || "Ei kaupunkia", labelStatus(customer.type),
                  openJobs(customer.id) ? `${openJobs(customer.id)} ${openJobs(customer.id) === 1 ? "avoin työ" : "avointa työtä"}` : null].filter(Boolean).join(" · ")}</span></div>
                {(() => {
                  const open = unpaid(customer.id);
                  if (open.length === 0) return customer.status !== "ACTIVE" ? <StatusBadge status={customer.status} /> : null;
                  const late = isLate(customer.id);
                  return <span className={late ? "money-chip late" : "money-chip"} title={late ? "Erääntyneitä laskuja" : "Avoimia laskuja"}>
                    {formatEuro(open.reduce((sum, invoice) => sum + invoice.total, 0))} {late ? "erääntynyt" : "auki"}</span>;
                })()}
                <ArrowUpRight size={16} />
              </button>
            ))}
            {rows.length === 0 && matching.length > 0 && <p className="empty-hint">Ei asiakkaita tällä suodattimella.</p>}
          </div>
        </section>
        <aside className="panel">
          {selected ? <><CustomerDetail customer={selected} onEdit={() => setEditing(selected)} /><SitesCard key={selected.id} customerId={selected.id} canEdit={isOffice} />{isOffice && <PriceRulesCard key={`p-${selected.id}`} customerId={selected.id} />}</> : <div className="empty-state">Valitse asiakas nähdäksesi tiedot.</div>}
        </aside>
      </div>
      {editing && (
        <Editor title={draft ? "Muokkaa asiakasta" : "Uusi asiakas"} kicker="Asiakas" onClose={() => { setEditing(null); save.setError(""); }} saving={save.saving} error={save.error} submitLabel={draft ? "Tallenna" : "Luo asiakas"} onSubmit={(event) => {
          const body = customerBody(readForm(event));
          void save.run(async () => {
            const saved = await request<Customer>(draft ? "PUT" : "POST", draft ? `/customers/${draft.id}` : "/customers", body);
            setEditing(null);
            setSelected(saved);
          });
        }}>
          <CustomerFields draft={draft} canLookup />
        </Editor>
      )}
    </ModuleFrame>
  );
}

function CustomerDetail({ customer, onEdit }: { customer: Customer; onEdit: () => void }) {
  const b = customer.billing;
  const address = (lines: (string | null | undefined)[]) => lines.filter(Boolean).join(", ");
  // Older cards may have the postal code and town in the street address already.
  const town = (street: string | null | undefined, postal: string | null | undefined, city: string | null | undefined) =>
    street && city && street.includes(city) ? null : [postal, city].filter(Boolean).join(" ");
  const billingAddress = address([b?.billingAttention, customer.address, b?.billingAddress2, town(customer.address, customer.postalCode, customer.city),
    customer.country && customer.country !== "FI" ? customer.country : null]);
  const deliveryAddress = customer.deliveryAddress ? address([b?.deliveryAttention, customer.deliveryAddress, b?.deliveryAddress2,
    town(customer.deliveryAddress, customer.deliveryPostalCode, customer.deliveryCity), b?.deliveryCountry && b.deliveryCountry !== "FI" ? b.deliveryCountry : null]) : null;
  return (
    <>
      <p className="section-kicker">Asiakas</p>
      <h2>{customer.name}</h2>
      <div className="kv"><span>Tyyppi</span><b>{labelStatus(customer.type)}</b></div>
      <div className="kv"><span>Y-tunnus</span><b>{customer.businessId || "—"}</b></div>
      <div className="kv"><span>Sähköposti</span><b>{customer.email || "—"}</b></div>
      <div className="kv"><span>Puhelin</span><b>{customer.phone || "—"}</b></div>
      <div className="kv"><span>Laskutusosoite</span><b>{billingAddress || "—"}</b></div>
      {deliveryAddress && <div className="kv"><span>Toimitusosoite</span><b>{deliveryAddress}</b></div>}

      <h3 className="detail-subhead">Yhteyshenkilöt</h3>
      <CustomerContactsEditor customerId={customer.id} />

      <h3 className="detail-subhead">Laskutus</h3>
      {b?.invoiceEmail && <div className="kv"><span>Laskutussähköposti</span><b>{b.invoiceEmail}</b></div>}
      {customer.einvoiceAddress && <div className="kv"><span>Verkkolasku</span><b>{customer.einvoiceAddress}{customer.einvoiceOperator ? ` / ${customer.einvoiceOperator}` : ""}{b?.einvoiceOperatorName ? ` (${b.einvoiceOperatorName})` : ""}</b></div>}
      {b?.vatMode === "REVERSE_CHARGE" && <div className="kv"><span>ALV</span><b>Käännetty verovelvollisuus</b></div>}
      {customer.invoiceDelivery && <div className="kv"><span>Lähetystapa</span><b>{({ EMAIL: "Sähköposti", EINVOICE: "Verkkolasku", PAPER: "Paperilasku" } as Record<string, string>)[customer.invoiceDelivery] ?? customer.invoiceDelivery}</b></div>}
      {customer.paymentTermDays != null && <div className="kv"><span>Maksuehto</span><b>{customer.paymentTermDays} pv netto</b></div>}
      {b?.unitPricesWithVat && <div className="kv"><span>Yksikköhinnat</span><b>Verolliset</b></div>}
      {(b?.deliveryMethod || b?.deliveryTerms) && <div className="kv"><span>Toimitus</span><b>{[b?.deliveryMethod, b?.deliveryTerms].filter(Boolean).join(" · ")}</b></div>}
      {customer.purchaseMarginPercent != null && <div className="kv"><span>Ostolaskujen kate</span><b>{String(customer.purchaseMarginPercent).replace(".", ",")} % {b?.marginMethod === "MARGIN" ? "myyntihinnasta" : "lisä ostohintaan"}</b></div>}
      {(b?.accountingId || b?.organisationId) && <div className="kv"><span>Tunnisteet</span><b>{[b?.accountingId && `kirjanpito ${b.accountingId}`, b?.organisationId && `organisaatio ${b.organisationId}`].filter(Boolean).join(" · ")}</b></div>}
      {customer.notes && <div className="kv"><span>Muistiinpanot</span><b>{customer.notes}</b></div>}
      <CustomerPortalButtons customerId={customer.id} hasEmail={Boolean(customer.email || b?.invoiceEmail)} />
      <button className="ghost-button" type="button" onClick={onEdit}>Muokkaa</button>
    </>
  );
}

type JobTab = "active" | "hold" | "done" | "invoice" | "all";
const JOB_TABS: Record<Exclude<JobTab, "invoice" | "all">, string[]> = { active: ["ACTIVE", "PLANNING", "LEAD"], hold: ["ON_HOLD"], done: ["COMPLETED", "CANCELLED"] };
const JOB_TAB_LABEL: Record<JobTab, string> = { active: "Aktiiviset", hold: "Pidossa", done: "Valmiit", invoice: "Laskutettava", all: "Kaikki" };

export function Jobs({ search, focusId = null, isAdmin = false, role = "OWNER", userName = "" }: { search: string; focusId?: number | null; isAdmin?: boolean; role?: string; userName?: string }) {
  const query = useData<Project[]>("/projects");
  const toInvoice = useData<number[]>(isAdmin ? "/projects/to-invoice" : null);
  const jobSettings = useData<CompanySettings>("/company/settings");
  const divisions = jobSettings.data?.jobs.divisions ?? [];
  const categories = jobSettings.data?.calendar.categories ?? [];
  const colorOf = (name: string | null | undefined) => categories.find((c) => c.name === name)?.color;
  // Käyttöoikeudet: the company may leave new jobs to the office.
  const canCreate = role !== "READ_ONLY" && (role !== "TECHNICIAN" || (jobSettings.data?.permissions?.techCreateJobs ?? true));
  const [division, setDivision] = useState("");
  const [tab, setTab] = useState<JobTab>("active");
  const matching = (query.data ?? []).filter((item) => (!division || item.division === division)
    && `${item.code} ${item.name} ${item.clientName}`.toLowerCase().includes(search.toLowerCase()));
  const billable = new Set(toInvoice.data ?? []);
  const inTab = (item: Project, which: JobTab) => which === "all" ? true : which === "invoice" ? billable.has(item.id) : JOB_TABS[which].includes(item.status);
  const rows = matching.filter((item) => inTab(item, tab));
  const [selectedId, setSelectedId] = useState<number | null>(focusId);
  useEffect(() => {
    if (focusId) setSelectedId(focusId);
  }, [focusId]);
  const [creating, setCreating] = useState(false);
  const newJobSites = useData<Site[]>(creating ? "/sites" : null);
  const save = useSave(query.reload);
  const selected = rows.find((item) => item.id === selectedId) ?? query.data?.find((item) => item.id === selectedId) ?? null;
  return (
    <ModuleFrame title="Työt" kicker="Työmääräys" text="Tunnit ja materiaalit kirjataan työlle, ja niistä syntyy lasku." action={canCreate ? "Uusi työ" : ""} onAction={() => setCreating(true)} compact={Boolean(selected)}>
      {selected ? (
        <>
          <button className="back-link" type="button" onClick={() => setSelectedId(null)}><ArrowLeft size={16} /> Kaikki työt</button>
          <JobDetail key={selected.id} project={selected} isAdmin={isAdmin} role={role} userName={userName} onOpenJob={setSelectedId} onChanged={() => void query.reload()} />
        </>
      ) : (
        <>
          {divisions.length > 0 && (
            <label className="hours-person">Toimiala
              <select value={division} onChange={(e) => setDivision(e.target.value)}>
                <option value="">Kaikki</option>
                {divisions.map((d) => <option key={d} value={d}>{d}</option>)}
              </select>
            </label>
          )}
          <div className="job-tabs" role="tablist" aria-label="Töiden tila">
            {(["active", "hold", "done", ...(isAdmin ? ["invoice" as const] : []), "all"] as JobTab[]).map((which) => (
              <button key={which} type="button" role="tab" aria-selected={tab === which} className={tab === which ? "active" : ""} onClick={() => setTab(which)}>
                {JOB_TAB_LABEL[which]} <span className="count">{matching.filter((item) => inTab(item, which)).length}</span>
              </button>
            ))}
          </div>
          <StateMessage loading={query.loading} error={query.error} onRetry={() => void query.reload()} />
          {query.data && rows.length === 0 && <div className="panel empty-state">{tab === "invoice" ? "Kaikki on laskutettu." : "Ei töitä tässä tilassa."}</div>}
          <div className="module-list panel">
            {rows.map((project) => (
              <button className="module-row row-button" type="button" key={project.id} onClick={() => setSelectedId(project.id)}>
                <div><b>{colorOf(project.category) && <i className="category-dot" style={{ background: colorOf(project.category) }} aria-hidden="true" />}{project.code} · {project.name}</b>
                  <span>{project.clientName} · {project.siteAddress || "Ei osoitetta"}{project.division ? ` · ${project.division}` : ""}{project.category ? ` · ${project.category}` : ""}</span>
                  {billable.has(project.id) && <span className="state-pill bad to-invoice-pill">Laskutettava</span>}</div>
                <StatusBadge status={project.status} /><ArrowUpRight size={16} />
              </button>
            ))}
          </div>
        </>
      )}
      {creating && (
        <Editor title="Uusi työ" kicker="Työ" onClose={() => setCreating(false)} saving={save.saving} error={save.error} submitLabel="Luo työ" onSubmit={(event) => {
          const form = readForm(event);
          void save.run(async () => {
            await request("POST", "/projects", { name: form.get("name"), clientName: form.get("clientName"), budget: Number(form.get("budget") || 0), siteAddress: form.get("siteAddress"), description: form.get("description"),
              division: form.get("division") || null, category: form.get("category") || null, siteId: form.get("siteId") ? Number(form.get("siteId")) : null });
            setCreating(false);
          });
        }}>
          <Field label="Työn nimi"><input name="name" required /></Field>
          <Field label="Asiakas"><input name="clientName" required /></Field>
          {(newJobSites.data ?? []).length > 0 && (
            <Field label="Kohde (valinnainen)">
              <select name="siteId" defaultValue="">
                <option value="">–</option>
                {(newJobSites.data ?? []).map((site) => <option key={site.id} value={site.id}>{site.customerName} · {site.name}</option>)}
              </select>
            </Field>
          )}
          <Field label="Osoite (tyhjä = kohteen osoite)"><input name="siteAddress" /></Field>
          <Field label="Kuvaus"><input name="description" /></Field>
          <Field label="Budjetti €"><input name="budget" type="number" min="0" step="0.01" defaultValue="0" /></Field>
          {divisions.length > 0 && <Field label="Toimiala"><select name="division" defaultValue=""><option value="">–</option>{divisions.map((d) => <option key={d} value={d}>{d}</option>)}</select></Field>}
          {categories.length > 0 && <Field label="Luokka"><select name="category" defaultValue=""><option value="">–</option>{categories.map((c) => <option key={c.name} value={c.name}>{c.name}</option>)}</select></Field>}
        </Editor>
      )}
    </ModuleFrame>
  );
}

type HubSection = "info" | "work" | "tasks" | "forms" | "orders" | "files" | "diary" | "signoffs" | "complaints" | "subjobs" | "billing" | "economy" | "budget" | "report" | "construction";
const HUB_COLLAPSED_KEY = "kentta-hub-collapsed";

function JobDetail({ project, onChanged, isAdmin, role, userName, onOpenJob }: {
  project: Project; onChanged: () => void; isAdmin: boolean; role: string; userName: string; onOpenJob: (id: number) => void;
}) {
  const timesheets = useData<Timesheet[]>(`/timesheets/project/${project.id}`);
  const materials = useData<JobMaterial[]>(`/projects/${project.id}/materials`);
  const catalog = useData<Material[]>("/materials");
  const workTypes = useData<WorkType[]>("/worktypes");
  const budgetLines = useData<BudgetLineOption[]>(`/projects/${project.id}/budget-lines`);
  const [costVersion, setCostVersion] = useState(0);
  const hub = useData<HubSummary>(`/projects/${project.id}/hub?v=${costVersion}`);
  const contacts = useData<JobContact[]>(`/projects/${project.id}/contacts?v=${costVersion}`);
  const lines = budgetLines.data ?? [];
  // New hours go to the first labour line and materials to the first other line, unless changed.
  const labourLines = lines.filter((line) => line.costType === "LABOUR");
  const otherLines = lines.filter((line) => line.costType !== "LABOUR");
  const refresh = () => { setCostVersion((value) => value + 1); onChanged(); };
  const save = useSave(async () => {
    await Promise.all([timesheets.reload(), materials.reload()]);
    refresh();
  });
  const [editing, setEditing] = useState(false);
  const office = role === "OWNER" || role === "OFFICE";
  const readOnly = role === "READ_ONLY";
  const canWrite = !readOnly;
  const [section, setSection] = useState<HubSection>("info");
  const [collapsed, setCollapsed] = useState(false);
  useEffect(() => setCollapsed(localStorage.getItem(HUB_COLLAPSED_KEY) === "1"), []);
  const toggleTiles = () => setCollapsed((value) => { localStorage.setItem(HUB_COLLAPSED_KEY, value ? "0" : "1"); return !value; });
  const hours = (timesheets.data ?? []).reduce((sum, entry) => sum + entry.totalHours, 0);
  const summary = hub.data;
  const phone = contacts.data?.find((contact) => contact.phone)?.phone ?? null;
  const tiles: { id: HubSection; label: string; icon: React.ReactNode; badge?: string | null; tone?: "warn" | "bad" | "good" | null; show: boolean }[] = [
    { id: "info", label: "Tiedot", icon: <Info size={20} />, badge: summary?.contacts ? String(summary.contacts) : null, show: true },
    { id: "work", label: "Tunnit ja materiaalit", icon: <Clock size={20} />, badge: hours ? `${fiNumber(hours, 1)} h` : null, show: true },
    { id: "tasks", label: "Tehtävät", icon: <ListChecks size={20} />, badge: summary?.tasksTotal ? `${summary.tasksDone}/${summary.tasksTotal}` : null, show: true },
    { id: "forms", label: "Lomakkeet", icon: <ClipboardCheck size={20} />, badge: summary?.formsTotal ? `${summary.formsDone}/${summary.formsTotal}` : null,
      tone: summary && summary.formsTotal > summary.formsDone ? "warn" : null, show: true },
    { id: "orders", label: "Tilaukset", icon: <ShoppingCart size={20} />, badge: summary?.ordersOpen ? String(summary.ordersOpen) : null, tone: summary?.ordersOpen ? "warn" : null, show: isAdmin },
    { id: "files", label: "Tiedostot", icon: <FolderOpen size={20} />, badge: summary?.files || project.photos.length ? String((summary?.files ?? 0) + project.photos.length) : null, show: true },
    { id: "diary", label: "Päiväkirja", icon: <BookOpen size={20} />, badge: summary?.diaryEntries ? String(summary.diaryEntries) : null, show: true },
    { id: "signoffs", label: "Kuittaukset", icon: <PenLine size={20} />, badge: summary?.signoffs ? String(summary.signoffs) : null, show: true },
    { id: "complaints", label: "Reklamaatiot", icon: <AlertTriangle size={20} />, badge: summary?.complaintsOpen ? String(summary.complaintsOpen) : null, tone: summary?.complaintsOpen ? "bad" : null, show: true },
    { id: "subjobs", label: "Alatyöt", icon: <Layers size={20} />, badge: summary?.subJobs ? String(summary.subJobs) : null, show: !project.parentId },
    { id: "billing", label: "Laskutus", icon: <Receipt size={20} />, badge: summary?.billingState === "TO_BILL" && summary.unbilled ? formatEuro(summary.unbilled) : summary?.billingState === "BILLED" ? "Laskutettu" : null,
      tone: summary?.billingState === "TO_BILL" ? "warn" : summary?.billingState === "BILLED" ? "good" : null, show: isAdmin },
    { id: "economy", label: "Kannattavuus", icon: <TrendingUp size={20} />, badge: summary?.marginPercent !== null && summary?.marginPercent !== undefined ? `${summary.marginPercent} %` : null,
      tone: summary?.marginPercent === null || summary?.marginPercent === undefined ? null : summary.marginPercent < 0 ? "bad" : summary.marginPercent < 15 ? "warn" : "good", show: isAdmin },
    { id: "budget", label: "Budjetti", icon: <Calculator size={20} />, show: isAdmin },
    { id: "report", label: "Raportti", icon: <FileText size={20} />, show: isAdmin },
    { id: "construction", label: "Rakentamisilmoitus", icon: <HardHat size={20} />, show: isAdmin },
  ];
  const visibleTiles = tiles.filter((tile) => tile.show);
  const jobView = useJobView();
  const [editingView, setEditingView] = useState(false);
  const [showMore, setShowMore] = useState(false);
  const { shown, more } = arrangeTiles(visibleTiles, jobView.view);
  const current = visibleTiles.find((tile) => tile.id === section) ?? shown[0] ?? visibleTiles[0];
  const moreOpen = showMore || more.some((tile) => tile.id === current.id);
  const cards = infoCardsOf(jobView.view);
  // The company's default working day (Asetukset > Työaika) fills the hours form.
  const editSettings = useData<CompanySettings>("/company/settings");
  const timeRules = editSettings.data?.time;
  const people = useData<Technician[]>("/technicians");
  const [codes, setCodes] = useState<{ name: string; value: string }[]>([]);
  // The quote this job was made from, for "Näytä tarjous" (office only, as quotes are).
  const quotes = useData<Quote[]>(isAdmin ? "/quotes" : null);
  const sellerCompany = useData<Company>(isAdmin ? "/company" : null);
  const jobQuote = quotes.data?.find((quote) => quote.convertedProjectId === project.id) ?? null;
  const mapUrl = project.siteAddress ? `https://www.google.com/maps/search/?api=1&query=${encodeURIComponent(project.siteAddress)}` : null;
  return (
    <div className="detail-stack">
      <section className="panel job-header">
        {project.parentId && (
          <button className="link-button parent-link" type="button" onClick={() => onOpenJob(project.parentId!)}>Osa työtä {project.parentCode} · {project.parentName}</button>
        )}
        <div className="panel-heading">
          <div><p className="section-kicker">{project.code}</p><h1>{project.name}</h1>
            <p className="subheading job-meta"><StatusBadge status={project.status} /> <span>{project.clientName}</span><span><MapPin size={14} aria-hidden="true" /> {project.siteAddress || "Osoite puuttuu"}</span></p></div>
        </div>
        {project.description && <p className="job-description">{project.description}</p>}
        <div className="job-quick">
          {office && (
            <label className="status-select"><span>Tila</span>
              <select value={project.status} disabled={save.saving} onChange={(event) => {
                const status = event.target.value;
                void save.run(async () => { await request("PUT", `/projects/${project.id}`, { status }); });
              }}>
                <option value="LEAD">Tarjousvaihe</option><option value="PLANNING">Suunnittelu</option><option value="ACTIVE">Aktiivinen</option>
                <option value="ON_HOLD">Pidossa</option><option value="COMPLETED">Valmis</option><option value="CANCELLED">Peruttu</option>
              </select>
            </label>
          )}
          {mapUrl && <a className="ghost-button" href={mapUrl} target="_blank" rel="noopener noreferrer"><MapIcon size={16} aria-hidden="true" /> Kartta</a>}
          {phone && <a className="ghost-button" href={`tel:${phone.replace(/\s/g, "")}`}><Phone size={16} aria-hidden="true" /> Soita</a>}
          {canWrite && <button className="ghost-button" type="button" onClick={() => { setCodes(project.details?.trackingCodes ?? []); setEditing(true); }}><Pencil size={16} aria-hidden="true" /> Muokkaa</button>}
          {jobQuote && sellerCompany.data && (
            <button className="ghost-button" type="button" onClick={() => void downloadQuotePdf(quoteSheet(jobQuote, sellerFromCompany(sellerCompany.data!)))}>
              <FileText size={16} aria-hidden="true" /> Näytä tarjous {jobQuote.quoteNumber}
            </button>
          )}
          {isAdmin && canWrite && <button className="primary-button" type="button" onClick={() => setSection("billing")}><Receipt size={16} aria-hidden="true" /> Luo lasku</button>}
        </div>
        {(jobView.view?.stats ?? true) && <div className="job-stats">
          <div><span>Eteneminen</span><b>{project.progressPercent} %</b><i className="progress-meter"><i style={{ width: `${Math.min(100, project.progressPercent)}%` }} /></i></div>
          <div><span>Tunnit</span><b>{fiNumber(hours, 1)} h</b></div>
          {isAdmin && <div><span>Budjetti</span><b>{formatEuro(project.budget)}</b></div>}
          {isAdmin && summary?.marginPercent !== null && summary?.marginPercent !== undefined && <div><span>Kate</span><b>{summary.marginPercent} %</b></div>}
        </div>}
        {save.error && <p className="form-error">{save.error}</p>}
      </section>

      <nav className="hub-nav" aria-label="Työn osiot">
        {!collapsed && (
          <div className="hub-tiles">
            {shown.map((tile) => (
              <HubTile key={tile.id} icon={tile.icon} label={tile.label} badge={tile.badge} tone={tile.tone} active={current.id === tile.id}
                onClick={() => setSection(tile.id)} />
            ))}
            {more.length > 0 && (
              <HubTile icon={<MoreHorizontal size={20} />} label={moreOpen ? "Vähemmän" : "Lisää"} badge={moreOpen ? null : String(more.length)} active={false}
                onClick={() => setShowMore(!moreOpen)} />
            )}
          </div>
        )}
        {!collapsed && moreOpen && more.length > 0 && (
          <div className="hub-tiles hub-more" aria-label="Muut osiot">
            {more.map((tile) => (
              <HubTile key={tile.id} icon={tile.icon} label={tile.label} badge={tile.badge} tone={tile.tone} active={current.id === tile.id}
                onClick={() => setSection(tile.id)} />
            ))}
          </div>
        )}
        <div className="hub-actions">
          <button className="hub-toggle" type="button" aria-expanded={!collapsed} onClick={toggleTiles}>
            {collapsed ? <>Näytä valikko · <b>{current.label}</b> <ChevronDown size={16} aria-hidden="true" /></> : <>Piilota valikko <ChevronUp size={16} aria-hidden="true" /></>}
          </button>
          <button className="hub-toggle" type="button" onClick={() => setEditingView(true)}><SlidersHorizontal size={16} aria-hidden="true" /> Muokkaa näkymää</button>
        </div>
        {editingView && <JobViewEditor available={visibleTiles} view={jobView.view} office={isAdmin} onSave={jobView.save} onReset={jobView.reset} onClose={() => setEditingView(false)} />}
      </nav>

      {current.id === "info" && (
        <div className="split">
          {cards.includes("customer") && project.customerId && <CustomerInfoCard customerId={project.customerId} />}
          {cards.includes("contacts") && <ContactsCard projectId={project.id} canEdit={canWrite} canDelete={office} onChanged={refresh} />}
          {cards.includes("details") && <section className="panel hub-card">
            <div className="hub-card-head"><h2>Työn tiedot</h2></div>
            <dl className="info-list">
              {/* Number, customer and address are in the page header; the customer card has the rest. */}
              {!(cards.includes("customer") && project.customerId) && <div><dt>Asiakas</dt><dd>{project.clientName}</dd></div>}
              <div><dt>Aikataulu</dt><dd>{fiDate(project.startDate)} – {fiDate(project.endDate)}</dd></div>
              {project.siteId && <JobSiteLine siteId={project.siteId} />}
              {project.contractId && <div><dt>Sopimus</dt><dd>Huoltosopimuksen käynti</dd></div>}
              {project.scheduledStart && <div><dt>Seuraava käynti</dt><dd>{visitLabel(project.scheduledStart, project.scheduledEnd)}</dd></div>}
              {project.technicianId && <TechnicianLine id={project.technicianId} />}
              <JobDetailLines project={project} people={people.data ?? []} workTypes={workTypes.data ?? []} office={office} />
              {project.category && <div><dt>Luokka</dt><dd>{project.category}</dd></div>}
              {project.division && <div><dt>Toimiala</dt><dd>{project.division}</dd></div>}
              {project.billingMode && isAdmin && <div><dt>Laskutus</dt><dd>{project.billingMode === "FIXED_PRICE" ? "Urakka" : "Laskutustyö"}</dd></div>}
            </dl>
            {project.updatedAt && (
              <p className="hint job-modified">Muokattu {new Date(project.updatedAt).toLocaleDateString("fi-FI")} klo {new Date(project.updatedAt).toLocaleTimeString("fi-FI", { hour: "2-digit", minute: "2-digit" })}{project.updatedByName ? ` – ${project.updatedByName}` : ""}</p>
            )}
          </section>}
          {isAdmin && cards.includes("billingStatus") && <BillingStatusCard projectId={project.id} canMark={office} version={costVersion} onChanged={refresh} onCreateInvoice={canWrite ? () => setSection("billing") : undefined} />}
          {cards.includes("resources") && <JobResourcesCard project={project} canBook={canWrite} />}
          {cards.includes("messages") && <MessagesCard projectId={project.id} canSend={canWrite} />}
          {isAdmin && cards.includes("survey") && <SurveyCard projectId={project.id} canSend={office && canWrite} />}
        </div>
      )}
      {current.id === "orders" && <OrdersPanel project={project} onChanged={refresh} />}
      {current.id === "forms" && <FormsPanel project={project} canEdit={canWrite} office={office} onChanged={refresh} />}
      {current.id === "tasks" && <TasksPanel projectId={project.id} canEdit={canWrite} onChanged={refresh} />}
      {current.id === "files" && <FilesPanel projectId={project.id} photos={project.photos} canEdit={canWrite} canDeleteOthers={office} userName={userName} onChanged={refresh} />}
      {current.id === "diary" && <DiaryPanel projectId={project.id} canEdit={canWrite} canDeleteOthers={office} userName={userName} onChanged={refresh} />}
      {current.id === "signoffs" && <SignoffsPanel projectId={project.id} canEdit={canWrite} canDelete={office} onChanged={refresh} />}
      {current.id === "complaints" && <ComplaintsPanel projectId={project.id} canEdit={canWrite} office={office} onChanged={refresh} />}
      {current.id === "subjobs" && <SubJobsPanel projectId={project.id} canAdd={office} onOpenJob={onOpenJob} onChanged={() => { refresh(); }} />}
      {current.id === "billing" && (
        <>
          <BillingStatusCard projectId={project.id} canMark={office} version={costVersion} onChanged={refresh} />
          <BillingPanel projectId={project.id} version={costVersion} onChanged={() => { void save.run(async () => undefined); }} />
        </>
      )}
      {current.id === "economy" && <EconomyPanel projectId={project.id} title={`${project.code} · ${project.name}`} version={costVersion} onChanged={refresh} />}
      {current.id === "report" && <JobReportPanel project={project} />}
      {current.id === "construction" && <ConstructionPanel project={project} />}
      {current.id === "budget" && <CostPanel projectId={project.id} version={costVersion} onChanged={() => void budgetLines.reload()} />}
      {current.id === "work" && <div className="split">
        <section className="panel">
          <h2>Tunnit</h2>
          <StateMessage loading={timesheets.loading} error={timesheets.error} empty={(timesheets.data ?? []).length === 0} onRetry={() => void timesheets.reload()} />
          {(timesheets.data ?? []).map((entry) => (
            <div className="kv booked-row" key={entry.id}>
              <span>{fiDate(entry.workDate)} · {entry.description || entry.workTypeName}{!isAdmin && entry.budgetLineCode ? ` · ${entry.budgetLineCode}` : ""}</span>
              {isAdmin && lines.length > 0 && <RebookSelect lines={lines} value={entry.budgetLineId} disabled={save.saving} onChange={(lineId) => void save.run(async () => { await request("PUT", `/projects/${project.id}/timesheets/${entry.id}/budget-line`, { budgetLineId: lineId }); })} />}
              <b>{fiNumber(entry.totalHours)} h</b>
            </div>
          ))}
          <form className="inline-form entry-form" key={timeRules ? `${timeRules.defaultStart}-${timeRules.defaultEnd}` : "defaults"} onSubmit={(event) => {
            const form = readForm(event);
            void save.run(async () => { await request("POST", "/timesheets", { projectId: project.id, workTypeId: Number(form.get("workTypeId")), workDate: form.get("workDate"), startTime: form.get("startTime"), endTime: form.get("endTime"), breakMinutes: Number(form.get("breakMinutes") || 0), description: form.get("description"), budgetLineId: readBudgetLine(form) }); });
          }}>
            <Field label="Työlaji"><select name="workTypeId">{(workTypes.data ?? []).filter((type) => !(project.details?.allowedWorkTypes ?? []).length || project.details!.allowedWorkTypes.includes(type.id)).map((type) => <option key={type.id} value={type.id}>{type.name} · {formatEuro(type.hourlyRate)}/h</option>)}</select></Field>
            <Field label="Päivä"><input name="workDate" type="date" required defaultValue={new Date().toISOString().slice(0, 10)} /></Field>
            <Field label="Alku"><input name="startTime" type="time" required defaultValue={timeRules?.defaultStart || "08:00"} /></Field>
            <Field label="Loppu"><input name="endTime" type="time" required defaultValue={timeRules?.defaultEnd || "16:00"} /></Field>
            <Field label="Tauko min"><input name="breakMinutes" type="number" min="0" defaultValue={timeRules?.lunchMinutes ?? 30} /></Field>
            <div className="wide"><Field label="Kuvaus"><input name="description" placeholder="Mitä työmaalla tehtiin?" /></Field></div>
            {labourLines.length > 0 && <div className="wide"><Field label="Budjettirivi"><BudgetLineSelect key={labourLines[0].id} lines={labourLines} defaultValue={labourLines[0].id} /></Field></div>}
            <button className="primary-button wide" type="submit">Kirjaa tunnit</button>
          </form>
        </section>
        <section className="panel">
          <h2>Materiaalit</h2>
          <StateMessage loading={materials.loading} error={materials.error} empty={(materials.data ?? []).length === 0} onRetry={() => void materials.reload()} />
          {(materials.data ?? []).map((line) => (
            <div className="kv booked-row" key={line.id}>
              <span>{line.sku} · {line.name} × {line.quantity}{!isAdmin && line.budgetLineCode ? ` · ${line.budgetLineCode}` : ""}</span>
              {isAdmin && lines.length > 0 && <RebookSelect lines={lines} value={line.budgetLineId} disabled={save.saving} onChange={(lineId) => void save.run(async () => { await request("PUT", `/projects/${project.id}/materials/${line.id}/budget-line`, { budgetLineId: lineId }); })} />}
              <b>{formatEuro(line.quantity * line.unitPrice)}</b>
            </div>
          ))}
          <form className="inline-form" onSubmit={(event) => {
            const form = readForm(event);
            void save.run(async () => { await request("POST", `/projects/${project.id}/materials`, { materialId: Number(form.get("materialId")), quantity: Number(form.get("quantity") || 1), budgetLineId: readBudgetLine(form), locationId: form.get("locationId") ? Number(form.get("locationId")) : null }); });
          }}>
            <Field label="Tuote"><select name="materialId">{(catalog.data ?? []).map((item) => <option key={item.id} value={item.id}>{item.name}</option>)}</select></Field>
            <Field label="Määrä"><input name="quantity" type="number" min="0.1" step="0.1" defaultValue="1" /></Field>
            <StockLocationSelect />
            {otherLines.length > 0 && <Field label="Budjettirivi"><BudgetLineSelect key={otherLines[0].id} lines={otherLines} defaultValue={otherLines[0].id} /></Field>}
            <button className="primary-button" type="submit">Lisää työlle</button>
          </form>
        </section>
      </div>}
      {editing && (
        <Editor title="Muokkaa työtä" kicker={project.code} onClose={() => setEditing(false)} saving={save.saving} error={save.error} submitLabel="Tallenna" onSubmit={(event) => {
          const form = readForm(event);
          void save.run(async () => {
            await request("PUT", `/projects/${project.id}`, jobBody(form, codes, office));
            const mode = String(form.get("billingMode") ?? "");
            if (office && mode && mode !== (project.billingMode ?? "TIME_AND_MATERIAL")) {
              await request("PUT", `/projects/${project.id}/billing`, { mode, workSharePercent: project.workSharePercent ?? null });
            }
            setEditing(false);
          });
        }}>
          <JobEditFields project={project} workTypes={workTypes.data ?? []} people={people.data ?? []} divisions={editSettings.data?.jobs.divisions ?? []}
            categories={editSettings.data?.calendar.categories ?? []} isOffice={office} codes={codes} onCodes={setCodes} />
        </Editor>
      )}
    </div>
  );
}

export function Tasks({ search }: { search: string }) {
  const query = useData<Task[]>("/tasks");
  const projects = useData<Project[]>("/projects");
  const people = useData<Technician[]>("/technicians");
  const rows = (query.data ?? []).filter((item) => item.title.toLowerCase().includes(search.toLowerCase()));
  const [editing, setEditing] = useState<Task | "new" | null>(null);
  const save = useSave(query.reload);
  const draft = editing === "new" ? null : editing;
  return (
    <ModuleFrame title="Tehtävät" kicker="Kenttätyö" text="Pienet työt, jotka pitää saada valmiiksi ennen laskutusta." action="Uusi tehtävä" onAction={() => setEditing("new")}>
      <StateMessage loading={query.loading} error={query.error} empty={!query.loading && rows.length === 0} onRetry={() => void query.reload()} />
      <div className="module-list panel">
        {rows.map((task) => (
          <button className="module-row row-button" type="button" key={task.id} onClick={() => setEditing(task)}>
            <div><b>{task.title}</b><span>{task.projectName || "Ei työtä"} · {fiDate(task.dueDate)}{task.assigneeName ? ` · ${task.assigneeName}` : ""}</span></div>
            <StatusBadge status={task.status} /><ArrowUpRight size={16} />
          </button>
        ))}
      </div>
      {editing && (
        <Editor title={draft ? "Muokkaa tehtävää" : "Uusi tehtävä"} kicker="Tehtävä" onClose={() => setEditing(null)} saving={save.saving} error={save.error} submitLabel="Tallenna" onSubmit={(event) => {
          const form = readForm(event);
          void save.run(async () => {
            const assignee = String(form.get("assigneeId") || "");
            const body = { title: form.get("title"), description: form.get("description"), priority: form.get("priority"), dueDate: form.get("dueDate"), status: form.get("status"), projectId: Number(form.get("projectId")), assigneeId: assignee ? Number(assignee) : null };
            await request(draft ? "PUT" : "POST", draft ? `/tasks/${draft.id}` : "/tasks", body);
            setEditing(null);
          });
        }}>
          <Field label="Otsikko"><input name="title" required defaultValue={draft?.title ?? ""} /></Field>
          <Field label="Kuvaus"><input name="description" defaultValue={draft?.description ?? ""} /></Field>
          {(projects.data ?? []).length === 0
            ? <p className="form-error">Luo ensin työ, jolle tehtävä kuuluu.</p>
            : <Field label="Työ"><select name="projectId" defaultValue={draft?.projectId ?? projects.data?.[0]?.id}>{(projects.data ?? []).map((project) => <option key={project.id} value={project.id}>{project.code} {project.name}</option>)}</select></Field>}
          <Field label="Vastuuhenkilö"><select name="assigneeId" defaultValue={draft?.assigneeId ?? ""}><option value="">Minä</option>{(people.data ?? []).map((person) => <option key={person.id} value={person.id}>{person.name}</option>)}</select></Field>
          <Field label="Tila"><select name="status" defaultValue={draft?.status ?? "NOT_STARTED"}><option value="NOT_STARTED">Aloittamatta</option><option value="IN_PROGRESS">Käynnissä</option><option value="WAITING">Odottaa</option><option value="COMPLETED">Valmis</option></select></Field>
          <Field label="Tärkeys"><select name="priority" defaultValue={draft?.priority ?? "NORMAL"}><option value="LOW">Matala</option><option value="NORMAL">Normaali</option><option value="HIGH">Korkea</option><option value="URGENT">Kiireellinen</option></select></Field>
          <Field label="Eräpäivä"><input name="dueDate" type="date" required defaultValue={draft?.dueDate ?? new Date().toISOString().slice(0, 10)} /></Field>
        </Editor>
      )}
    </ModuleFrame>
  );
}

export function Materials({ search, isOffice = true }: { search: string; isOffice?: boolean }) {
  const query = useData<Material[]>("/materials");
  const [onlyWaiting, setOnlyWaiting] = useState(false);
  const waiting = (query.data ?? []).filter((item) => item.approved === false);
  const rows = (query.data ?? []).filter((item) => (!onlyWaiting || item.approved === false) && `${item.name} ${item.sku}`.toLowerCase().includes(search.toLowerCase()));
  const [editing, setEditing] = useState<Material | "new" | null>(null);
  const [mergeInto, setMergeInto] = useState("");
  const save = useSave(query.reload);
  const draft = editing === "new" ? null : editing;
  const locked = Boolean(draft && draft.approved !== false && !isOffice);
  const materialRules = useData<CompanySettings>(isOffice ? null : "/company/settings").data;
  const canAdd = isOffice || (materialRules?.permissions?.techAddMaterials ?? true);
  return (
    <ModuleFrame title="Materiaalit" kicker="Varasto" text="Hinnat ovat verottomia. Laskulle lisätään ALV 25,5 %." action={canAdd ? "Uusi materiaali" : ""} onAction={() => setEditing("new")}>
      {waiting.length > 0 && (
        <div className="job-tabs" role="group" aria-label="Materiaalien suodatus">
          <button type="button" aria-pressed={!onlyWaiting} className={!onlyWaiting ? "active" : ""} onClick={() => setOnlyWaiting(false)}>Kaikki <span className="count">{(query.data ?? []).length}</span></button>
          <button type="button" aria-pressed={onlyWaiting} className={onlyWaiting ? "active" : ""} onClick={() => setOnlyWaiting(true)}>Hyväksymättömät <span className="count">{waiting.length}</span></button>
        </div>
      )}
      <StateMessage loading={query.loading} error={query.error} empty={!query.loading && rows.length === 0} onRetry={() => void query.reload()} />
      <div className="module-list panel">
        {rows.map((item) => (
          <button className="module-row row-button" type="button" key={item.id} onClick={() => { setMergeInto(""); setEditing(item); }}>
            <div><b>{item.sku} · {item.name}</b><span>{item.category || "Ei kategoriaa"} · varasto {item.stockQuantity} · {formatEuro(item.salesPrice)}</span>
              {item.approved === false && <span className="state-pill bad to-invoice-pill">Hyväksymätön{item.createdByName ? ` · lisännyt ${item.createdByName}` : ""}</span>}</div>
            {item.reorderPoint > 0 && item.stockQuantity <= item.reorderPoint ? <span className="state-pill bad">Vähissä</span> : <span />}<ArrowUpRight size={16} />
          </button>
        ))}
      </div>
      {editing && (
        <Editor title={draft ? "Muokkaa materiaalia" : "Uusi materiaali"} kicker="Varasto" onClose={() => setEditing(null)} saving={save.saving} error={save.error} submitLabel="Tallenna" onSubmit={(event) => {
          const form = readForm(event);
          void save.run(async () => {
            const body = { name: form.get("name"), sku: form.get("sku"), category: form.get("category"), salesPrice: Number(form.get("salesPrice") || 0), purchasePrice: Number(form.get("purchasePrice") || 0), stockQuantity: Number(form.get("stockQuantity") || 0), reorderPoint: Number(form.get("reorderPoint") || 0), vat: 25.5 };
            await request(draft ? "PUT" : "POST", draft ? `/materials/${draft.id}` : "/materials", body);
            setEditing(null);
          });
        }}>
          <Field label="Nimi"><input name="name" required defaultValue={draft?.name ?? ""} /></Field>
          <Field label="Tuotekoodi"><input name="sku" required defaultValue={draft?.sku ?? ""} /></Field>
          <Field label="Kategoria"><input name="category" defaultValue={draft?.category ?? ""} /></Field>
          <Field label="Ostohinta veroton €"><input name="purchasePrice" type="number" min="0" step="0.01" required defaultValue={draft?.purchasePrice ?? ""} /></Field>
          <Field label="Myyntihinta veroton €"><input name="salesPrice" type="number" min="0" step="0.01" required defaultValue={draft?.salesPrice ?? ""} /></Field>
          <Field label="Varasto"><input name="stockQuantity" type="number" min="0" step="0.1" defaultValue={draft?.stockQuantity ?? 0} /></Field>
          <Field label="Hälytysraja"><input name="reorderPoint" type="number" min="0" step="0.1" defaultValue={draft?.reorderPoint ?? 0} /></Field>
          {!draft && !isOffice && <p className="hint">Uusi materiaali on käytettävissä heti, mutta toimisto tarkistaa ja hyväksyy sen.</p>}
          {locked && <p className="hint">Hyväksyttyä materiaalia muuttaa toimisto.</p>}
          {draft && draft.approved === false && isOffice && (
            <fieldset className="form-section">
              <legend>Hyväksyntä{draft.createdByName ? ` (lisännyt ${draft.createdByName})` : ""}</legend>
              <p className="hint">Tarkista nimi ja hinnat, tallenna ja hyväksy. Jos materiaali on jo listalla, yhdistä se olemassa olevaan: töiden rivit siirtyvät ja kaksoiskappale poistuu.</p>
              <div className="hub-actions">
                <button type="button" className="primary-button" disabled={save.saving} onClick={() => void save.run(async () => { await request("POST", `/materials/${draft.id}/approve`); setEditing(null); })}>Hyväksy</button>
              </div>
              <Field label="Yhdistä materiaaliin">
                <select value={mergeInto} onChange={(e) => setMergeInto(e.target.value)}>
                  <option value="">Valitse materiaali</option>
                  {(query.data ?? []).filter((m) => m.id !== draft.id && m.approved !== false).map((m) => <option key={m.id} value={m.id}>{m.sku} · {m.name}</option>)}
                </select>
              </Field>
              <div className="hub-actions">
                <button type="button" className="ghost-button" disabled={!mergeInto || save.saving} onClick={() => void save.run(async () => {
                  await request("POST", `/materials/${draft.id}/merge`, { intoId: Number(mergeInto) });
                  setEditing(null);
                })}>Yhdistä ja poista kaksoiskappale</button>
              </div>
            </fieldset>
          )}
        </Editor>
      )}
    </ModuleFrame>
  );
}

export function Invoices({ search }: { search: string }) {
  const query = useData<Invoice[]>("/invoices");
  const company = useData<Company>("/company");
  const settings = useData<CompanySettings>("/company/settings");
  const pdfOptions = settings.data ? { hideProductCodes: settings.data.invoicing.hideProductCodes, secondIban: settings.data.invoicing.secondIban,
    secondBic: settings.data.invoicing.secondBic, website: settings.data.invoicing.website } : {};
  const [filter, setFilter] = useState("ALL");
  const [selectedId, setSelectedId] = useState<number | null>(null);
  const [creating, setCreating] = useState(false);
  const [importing, setImporting] = useState(false);
  const save = useSave(query.reload);
  const rows = (query.data ?? []).filter((invoice) => (filter === "ALL" || invoice.status === filter) && `${invoice.number} ${invoice.customerName} ${invoice.projectName}`.toLowerCase().includes(search.toLowerCase()));
  const selected = (query.data ?? []).find((invoice) => invoice.id === selectedId) ?? rows[0];
  const seller = selected ? sellerFromInvoice(selected, company.data) : null;
  return (
    <div className="page-content invoice-page">
      <div className="module-heading"><div><p className="eyebrow">Laskutus</p><h1>Laskut</h1><p className="subheading">ALV 25,5 %, viitenumero ja eräpäivä. Maksu jää muistiin.</p></div>
        <div className="quick-create">
          <button className="ghost-button" type="button" onClick={() => setImporting(true)}><Landmark size={16} aria-hidden="true" /> Tuo tiliote</button>
          <button className="primary-button" type="button" onClick={() => setCreating(true)}><Plus size={16} aria-hidden="true" /> Uusi lasku</button>
        </div></div>
      {importing && <BankImport onClose={() => setImporting(false)} onDone={() => void query.reload()} />}
      {creating && <NewInvoiceDialog onClose={() => setCreating(false)} onCreated={(created) => { setCreating(false); setFilter("ALL"); setSelectedId(created.id); void query.reload(); }} />}
      <StateMessage loading={query.loading} error={query.error} empty={!query.loading && (query.data ?? []).length === 0} onRetry={() => void query.reload()} />
      <div className="invoice-filters">
        {[["ALL", "Kaikki"], ["DRAFT", "Luonnokset"], ["SENT", "Lähetetyt"], ["OVERDUE", "Erääntyneet"], ["PAID", "Maksetut"]].map(([id, label]) => (
          <button className={filter === id ? "active" : ""} type="button" key={id} onClick={() => setFilter(id)}>{label}</button>
        ))}
      </div>
      <div className={selected?.status === "DRAFT" ? "invoice-layout editing" : "invoice-layout"}>
        <section className="panel invoice-list-panel">
          {rows.map((invoice) => (
            <button className={selected?.id === invoice.id ? "invoice-row active" : "invoice-row"} type="button" key={invoice.id} onClick={() => setSelectedId(invoice.id)}>
              <div><b>{invoice.number}</b><span>{invoice.projectName}</span></div>
              <div><b>{invoice.customerName}</b><span className={`invoice-status ${invoice.status.toLowerCase()}`}>{labelStatus(invoice.status)}</span></div>
              <span className="invoice-due"><small>{invoice.status === "PAID" ? "Erääntyi" : "Eräpäivä"}</small>{fiDate(invoice.dueDate)}</span>
              <strong>{formatEuro(invoice.total)}</strong>
            </button>
          ))}
          {rows.length === 0 && !query.loading && <div className="empty-state">Ei laskuja tällä suodattimella.</div>}
        </section>
        <aside className="panel">
          {selected && selected.status === "DRAFT" ? (
            <>
              <p className="section-kicker">Laskuluonnos</p>
              <h2>{selected.customerName}</h2>
              <InvoiceDraftEditor key={selected.id} invoice={selected} onChanged={() => void query.reload()} onDeleted={() => { setSelectedId(null); void query.reload(); }}
                onPreview={(draft) => downloadInvoicePdf(invoiceSheet(draft, sellerFromInvoice(draft, company.data), pdfOptions))}
                tradeNames={settings.data?.invoicing.tradeNames ?? []} />
            </>
          ) : selected ? (
            <>
              <p className="section-kicker">{selected.number}</p>
              <h2>{selected.customerName}</h2>
              <StatusBadge status={selected.status} />
              <div className="kv"><span>Eräpäivä</span><b>{fiDate(selected.dueDate)}</b></div>
              {selected.paidAmount != null && selected.status !== "PAID" && Number(selected.paidAmount) > 0 && (
                <div className="kv"><span>Maksettu</span><b>{formatEuro(Number(selected.paidAmount))} / {formatEuro(selected.total)}</b></div>
              )}
              {selected.status === "PAID" && selected.paidOn && <div className="kv"><span>Maksettu</span><b>{fiDate(selected.paidOn)}</b></div>}
              <div className="kv"><span>Maksuehto</span><b>{selected.paymentTerms}</b></div>
              <div className="kv"><span>Viitenumero</span><b>{formatViite(selected.reference)}</b></div>
              {selected.remindedAt && <div className="kv"><span>Muistutettu</span><b>{new Date(selected.remindedAt).toLocaleDateString("fi-FI")}</b></div>}
              <div className="kv"><span>Tilinumero</span><b>{seller?.iban ?? "Puuttuu"}</b></div>
              {isDemoIban(seller?.iban) && <p className="subheading">{DEMO_IBAN_NOTE}</p>}
              <div className="kv"><span>Myyjä</span><b>{selected.sellerName}</b></div>
              <div className="kv"><span>Y-tunnus</span><b>{selected.sellerBusinessId}</b></div>
              {selected.lines && selected.lines.length > 0 ? (
                <div className="invoice-lines">
                  {selected.lines.map((line, index) => {
                    const row = lineRow(line);
                    return <div className="kv" key={index}><span>{row.label}</span><b>{formatEuro(row.amount)}</b></div>;
                  })}
                  <div className="kv"><span>ALV {VAT_LABEL}</span><b>{formatEuro(selected.vat)}</b></div>
                  <div className="kv"><span>Yhteensä</span><b>{formatEuro(selected.total)}</b></div>
                  {selected.householdCredit > 0 && <p className="subheading credit-note">Kotitalousvähennysarvio {formatEuro(selected.householdCredit)} työn osuudesta ({formatEuro(selected.labourNet)} veroton).</p>}
                </div>
              ) : (
                <Breakdown labour={selected.labourNet} material={selected.materialNet} marginPercent={0} vat={selected.vat} total={selected.total} customerType={selected.customerType} />
              )}
              {selected.status !== "DRAFT" && <InvoiceDelivery invoice={selected} saving={save.saving}
                onPdf={() => { if (seller) void downloadInvoicePdf(invoiceSheet(selected, seller, pdfOptions)); }}
                onSend={(path, body) => void save.run(async () => { await request("POST", `/invoices/${selected.id}/${path}`, body); })} />}
              <div className="modal-actions"><button className="ghost-button" type="button" onClick={() => seller && void downloadInvoicePdf(invoiceSheet(selected, seller, pdfOptions))}>Lataa PDF</button>{selected.status === "OVERDUE" && <button className="ghost-button" type="button" disabled={save.saving} onClick={() => void save.run(async () => { await request("POST", `/invoices/${selected.id}/reminder`); })}>Lähetä maksumuistutus</button>}{selected.status !== "PAID" && selected.status !== "DRAFT" && <button className="primary-button" type="button" disabled={save.saving} onClick={() => void save.run(async () => { await request("POST", `/invoices/${selected.id}/mark-paid`); })}>Merkitse maksetuksi</button>}</div>
              {save.error && <p className="form-error">{save.error}</p>}
            </>
          ) : <div className="empty-state">Valitse lasku.</div>}
        </aside>
      </div>
    </div>
  );
}

/** The company's own details (part "company") or its work types and prices (part "pricing"). */
export function Settings({ canEdit, showAddress = false, onSaved, part }: { canEdit: boolean; showAddress?: boolean; onSaved?: (company: Company) => void; part: "company" | "pricing" }) {
  const company = useData<Company>("/company");
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  const [saved, setSaved] = useState(false);
  const data = company.data;

  const submit = (event: FormEvent<HTMLFormElement>) => {
    const form = readForm(event);
    const value = (name: string) => String(form.get(name) || "").trim();
    const body = {
      name: value("name"),
      businessId: value("businessId"),
      streetAddress: value("streetAddress"),
      postalCode: value("postalCode"),
      city: value("city"),
      email: value("email"),
      phone: value("phone"),
      iban: value("iban"),
      bic: value("bic"),
      paymentTermDays: Number(value("paymentTermDays") || "14"),
    };
    setSaving(true);
    setError("");
    setSaved(false);
    void (async () => {
      try {
        const updated = await request<Company>("PUT", "/admin/company", body);
        await company.reload();
        setSaved(true);
        onSaved?.(updated);
      } catch (reason) {
        setError(reason instanceof Error ? reason.message : "Tallennus epäonnistui");
      } finally {
        setSaving(false);
      }
    })();
  };

  return (
    <>
      {part === "pricing" && data && <WorkTypesPanel canEdit={canEdit} />}
      {part === "company" && <StateMessage loading={company.loading} error={company.error} onRetry={() => void company.reload()} />}
      {part === "company" && data && !canEdit && (
        <section className="panel">
          <div className="kv"><span>Yritys</span><b>{data.name}</b></div>
          <div className="kv"><span>Y-tunnus</span><b>{data.businessId}</b></div>
          <div className="kv"><span>Osoite</span><b>{data.address || "–"}</b></div>
          <div className="kv"><span>Sähköposti</span><b>{data.email ?? "–"}</b></div>
          <div className="kv"><span>Puhelin</span><b>{data.phone ?? "–"}</b></div>
          <div className="kv"><span>Tilinumero</span><b>{data.iban ?? "–"}</b></div>
          <div className="kv"><span>Maksuehto</span><b>{data.paymentTerms}</b></div>
          <p className="subheading">Vain omistaja voi muuttaa yrityksen tietoja.</p>
        </section>
      )}
      {part === "company" && data && canEdit && (
        <form className="panel settings-form" key={JSON.stringify(data)} onSubmit={submit}>
          {!data.iban && <p className="form-error">Lisää tilinumero. Ilman sitä laskuja ei voi luoda.</p>}
          <div className="settings-grid">
            <Field label="Yrityksen nimi"><input name="name" defaultValue={data.name} required /></Field>
            <Field label="Y-tunnus"><input name="businessId" defaultValue={data.businessId} placeholder="1234567-8" required /></Field>
            <Field label="Katuosoite"><input name="streetAddress" defaultValue={data.streetAddress ?? ""} autoComplete="street-address" /></Field>
            <Field label="Postinumero"><input name="postalCode" defaultValue={data.postalCode ?? ""} inputMode="numeric" pattern="\d{5}" autoComplete="postal-code" /></Field>
            <Field label="Postitoimipaikka"><input name="city" defaultValue={data.city ?? ""} autoComplete="address-level2" /></Field>
            <Field label="Sähköposti laskuille"><input name="email" type="email" defaultValue={data.email ?? ""} /></Field>
            <Field label="Puhelin"><input name="phone" type="tel" defaultValue={data.phone ?? ""} /></Field>
            <Field label="Tilinumero (IBAN)"><input name="iban" defaultValue={data.iban ?? ""} placeholder="FI00 0000 0000 0000 00" /></Field>
            <Field label="BIC"><input name="bic" defaultValue={data.bic ?? ""} placeholder="esim. NDEAFIHH" /></Field>
            <Field label="Maksuehto, päivää"><input name="paymentTermDays" type="number" min={0} max={90} defaultValue={data.paymentTermDays} required /></Field>
          </div>
          {isDemoIban(data.iban) && <p className="subheading">{DEMO_IBAN_NOTE}</p>}
          {error && <p className="form-error">{error}</p>}
          {saved && <p className="form-success">Tiedot tallennettu.</p>}
          <div className="modal-actions"><button className="primary-button" type="submit" disabled={saving}>{saving ? "Tallennetaan…" : "Tallenna"}</button></div>
        </form>
      )}
      {part === "company" && data && showAddress && <AddressPanel />}
    </>
  );
}

function ModuleFrame({ title, kicker, text, action, onAction, children, compact = false }: { title: string; kicker: string; text: string; action: string; onAction?: () => void; children: React.ReactNode; compact?: boolean }) {
  return (
    <div className="page-content module-page">
      {/* An open record (a job) has its own header; the list header would only repeat it. */}
      {!compact && <div className="module-heading">
        <div><p className="eyebrow">{kicker}</p><h1>{title}</h1><p className="subheading">{text}</p></div>
        {action && <button className="primary-button" type="button" onClick={onAction}><Plus size={16} /> {action}</button>}
      </div>}
      {children}
    </div>
  );
}

function readForm(event: FormEvent<HTMLFormElement>) {
  event.preventDefault();
  return new FormData(event.currentTarget);
}

/** Asiakastiedot on the job page: who the customer is and how to reach them, one tap away. */
function CustomerInfoCard({ customerId }: { customerId: number }) {
  const customer = useData<Customer>(`/customers/${customerId}`);
  const c = customer.data;
  if (!c) return null;
  return (
    <section className="panel hub-card" aria-labelledby={`customer-${customerId}`}>
      <div className="hub-card-head"><h2 id={`customer-${customerId}`}>Asiakastiedot</h2></div>
      <dl className="info-list">
        <div><dt>Asiakas</dt><dd>{c.name}</dd></div>
        {c.businessId && <div><dt>Y-tunnus</dt><dd>{c.businessId}</dd></div>}
        {c.phone && <div><dt>Puhelin</dt><dd><a href={`tel:${c.phone.replace(/\s/g, "")}`}>{c.phone}</a></dd></div>}
        {c.email && <div><dt>Sähköposti</dt><dd><a href={`mailto:${c.email}`}>{c.email}</a></dd></div>}
        {(c.address || c.city) && <div><dt>Laskutusosoite</dt><dd>{billingAddress(c)}</dd></div>}
      </dl>
    </section>
  );
}

/** Street, postcode and town once each: some addresses already include the town. */
function billingAddress(c: Customer): string {
  const town = [c.postalCode, c.city].filter(Boolean).join(" ");
  const street = c.address ?? "";
  if (!town || (c.city && street.includes(c.city))) return street || town;
  return [street, town].filter(Boolean).join(", ");
}

/** Lähetystapa: the customer's way of receiving invoices decides the main button; the language shows too. */
function InvoiceDelivery({ invoice, saving, onPdf, onSend }: { invoice: Invoice; saving: boolean; onPdf: () => void; onSend: (path: string, body: object) => void }) {
  const delivery = invoice.delivery ?? "EMAIL";
  const sent = invoice.sentAt ? `${DELIVERY_NAMES[invoice.sentVia ?? ""] ?? "Lähetetty"} ${new Date(invoice.sentAt).toLocaleDateString("fi-FI")}` : null;
  return (
    <div className="delivery-box">
      <div className="kv"><span>Lähetystapa</span><b>{DELIVERY_NAMES[delivery]}{delivery === "EMAIL" && invoice.customerEmail ? ` · ${invoice.customerEmail}` : ""}
        {delivery === "EINVOICE" && invoice.einvoiceAddress ? ` · ${invoice.einvoiceAddress}${invoice.einvoiceOperator ? ` (${invoice.einvoiceOperator})` : ""}` : ""}</b></div>
      <div className="kv"><span>Kieli</span><b>{LANGUAGE_NAMES[invoice.language ?? "fi"] ?? "suomi"}</b></div>
      {sent && <div className="kv"><span>Lähetetty</span><b>{sent}</b></div>}
      <div className="modal-actions">
        {delivery === "EMAIL" && <button className="primary-button" type="button" disabled={saving || !invoice.customerEmail} onClick={() => onSend("send-email", {})}>
          {invoice.sentVia === "EMAIL" ? "Lähetä uudelleen sähköpostilla" : "Lähetä sähköpostilla"}</button>}
        {delivery === "EINVOICE" && <button className="primary-button" type="button" disabled={saving} onClick={() => onSend("mark-sent", { via: "EINVOICE" })}>Merkitse lähetetyksi verkkolaskuna</button>}
        {delivery === "PAPER" && <>
          <button className="ghost-button" type="button" onClick={onPdf}>Tulosta</button>
          <button className="primary-button" type="button" disabled={saving} onClick={() => onSend("mark-sent", { via: "PAPER" })}>Merkitse postitetuksi</button>
        </>}
      </div>
      {delivery === "EMAIL" && !invoice.customerEmail && <p className="hint">Lisää asiakkaalle sähköpostiosoite asiakaskortille.</p>}
      {delivery === "EINVOICE" && <p className="hint">Verkkolaskut lähtevät operaattorille Asetukset &gt; Integraatiot -sivulta (Finvoice). Merkitse lasku lähetetyksi, kun se on siirretty.</p>}
      {delivery === "EMAIL" && <p className="hint">Viesti lähtee asiakkaan kielellä, ja siinä ovat summa, eräpäivä, tilinumero, viite ja virtuaaliviivakoodi.</p>}
    </div>
  );
}

/** "pe 18.12. klo 8.00–11.30" for a visit (end left out when it is on another day). */
export function visitLabel(start: string, end: string | null): string {
  const date = start.slice(0, 10);
  const clock = (stamp: string) => `${Number(stamp.slice(11, 13))}.${stamp.slice(14, 16)}`;
  const sameDay = end && end.slice(0, 10) === date;
  return `${weekdayShort(date)} ${Number(date.slice(8, 10))}.${Number(date.slice(5, 7))}. klo ${clock(start)}${sameDay ? `–${clock(end!)}` : ""}`;
}

function TechnicianLine({ id }: { id: number }) {
  const technicians = useData<Technician[]>("/technicians");
  const name = technicians.data?.find((tech) => tech.id === id)?.name;
  return name ? <div><dt>Asentaja</dt><dd>{name}</dd></div> : null;
}

/** The job's details from Jobi's project form, on the Työn tiedot card (only what is filled in). */
function JobDetailLines({ project, people, workTypes, office }: { project: Project; people: Technician[]; workTypes: WorkType[]; office: boolean }) {
  const d = project.details;
  if (!d) return null;
  const name = (id: number | null) => people.find((p) => p.id === id)?.name;
  const rows: [string, string | null | undefined][] = [
    ["Projektinumero", d.projectNumber],
    ["Toimitusaika", d.deliveryDate ? fiDate(d.deliveryDate) : null],
    ["Arvo", office && d.contractValue != null ? formatEuro(d.contractValue) : null],
    ["Laskutusviite", office ? d.buyerReference : null],
    ["Ostolaskuviite", office ? d.purchaseReference : null],
    ["Ostolaskujen kate", office && d.purchaseMarginPercent != null ? `${String(d.purchaseMarginPercent).replace(".", ",")} % ${d.marginMethod === "MARGIN" ? "myyntihinnasta" : "lisä ostohintaan"}` : null],
    ["Projektipäällikkö", name(d.projectManagerId)],
    ["Työnjohtaja", name(d.foremanId)],
    ["Työlajit", d.allowedWorkTypes.length ? workTypes.filter((t) => d.allowedWorkTypes.includes(t.id)).map((t) => t.name).join(", ") : null],
    ["Seurantakoodit", d.trackingCodes.length ? d.trackingCodes.map((c) => `${c.name} ${c.value}`).join(" · ") : null],
  ];
  return (
    <>
      {rows.filter(([, value]) => value).map(([label, value]) => <div key={label}><dt>{label}</dt><dd>{value}</dd></div>)}
      {d.contactPhone && <div><dt>Puhelin</dt><dd><a href={`tel:${d.contactPhone.replace(/\s/g, "")}`}>{d.contactPhone}</a></dd></div>}
      {d.contactEmail && <div><dt>Sähköposti</dt><dd><a href={`mailto:${d.contactEmail}`}>{d.contactEmail}</a></dd></div>}
    </>
  );
}
