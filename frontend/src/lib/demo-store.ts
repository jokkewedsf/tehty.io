import { COMPANY, addDays, householdCredit, money, paymentTermsText, quoteTotals, todayIso, viitenumero } from "./money";
import { recentRequest } from "./demo-recent";
import { ibanCompact, ibanIsValid } from "./payments";
import { blankVisit, TECHNICIANS } from "./schedule";
import { cleanBic, cleanIban, cleanReference, pain001 } from "./sepa";
import { DEMO_USERS } from "./seed";
import { buildSeed } from "./seed";
import { boardRequest } from "./demo-boards";
import { formTemplateRequest, jobHubRequest } from "./demo-jobhub";
import { aiRequest } from "./demo-ai";
import { mapRequest } from "./demo-map";
import { demoSettings, jobiRequest } from "./demo-jobi";
import type { BillingMode, BillingSummary, BudgetLine, ChecklistItem, Company, CostReport, CostType, Customer, CustomerBilling, ExtraWork, ProjectDetails, InvoiceLine, InvoiceLineKind, JobReport, TimesheetRow, ProjectPurchase, PurchaseAllocation, PurchaseInvoice, DemoDb, Invoice, JobMaterial, JobPhoto, Material, Product, PriceRule, Project, Quote, Resource, ResourceBooking, ServiceContract, StockItem, StockLocation, StockMovement, Site, Task, Timesheet } from "./types";

const STORAGE_KEY = "kentta-demo-db";

export class DemoError extends Error {
  status: number;

  constructor(message: string, status = 400) {
    super(message);
    this.status = status;
  }
}

export function resetDemo(): DemoDb {
  const db = buildSeed();
  localStorage.setItem(STORAGE_KEY, JSON.stringify(db));
  return db;
}

function read(): DemoDb {
  if (typeof window === "undefined") return buildSeed();
  const raw = localStorage.getItem(STORAGE_KEY);
  if (!raw) return resetDemo();
  try {
    const parsed = JSON.parse(raw) as DemoDb;
    if (parsed.version !== buildSeed().version) return resetDemo();
    return parsed;
  } catch {
    return resetDemo();
  }
}

function write(db: DemoDb): void {
  localStorage.setItem(STORAGE_KEY, JSON.stringify(db));
}

function nextId(db: DemoDb): number {
  const id = db.nextId;
  db.nextId += 1;
  return id;
}

function must<T>(value: T | undefined, message: string): T {
  if (value === undefined) throw new DemoError(message, 404);
  return value;
}

/** The customer's language and way of receiving invoices, as the server adds them. */
function withDelivery(db: DemoDb, invoice: Invoice): Invoice {
  const customer = db.customers.find((c) => c.id === invoice.customerId);
  const chosen = customer?.invoiceDelivery;
  const delivery = chosen === "EMAIL" || chosen === "EINVOICE" || chosen === "PAPER" ? chosen
    : customer?.einvoiceAddress ? "EINVOICE" : customer?.email ? "EMAIL" : "PAPER";
  return { ...invoice, language: customer?.invoiceLanguage === "sv" || customer?.invoiceLanguage === "en" ? customer.invoiceLanguage : "fi", delivery,
    customerEmail: customer?.billing?.invoiceEmail || customer?.email || null, einvoiceAddress: customer?.einvoiceAddress ?? null, einvoiceOperator: customer?.einvoiceOperator ?? null,
    unitPricesWithVat: Boolean(customer?.billing?.unitPricesWithVat) };
}

function displayInvoice(invoice: Invoice): Invoice {
  if (invoice.status === "PAID" || invoice.status === "DRAFT") return invoice;
  if (invoice.dueDate < todayIso()) return { ...invoice, status: "OVERDUE" };
  return invoice;
}

const COST_TYPES: CostType[] = ["LABOUR", "MATERIAL", "SUBCONTRACT", "EQUIPMENT", "OTHER"];

function budgetLinesOf(db: DemoDb, projectId: number): BudgetLine[] {
  return (db.budgetLines ?? []).filter((line) => line.projectId === projectId)
    .sort((a, b) => a.code.localeCompare(b.code) || a.id - b.id);
}

/** Same rules as the backend's ProjectBudgetService. */
function lineOrNull(db: DemoDb, projectId: number, value: unknown): BudgetLine | null {
  if (value === null || value === undefined || value === "") return null;
  const line = (db.budgetLines ?? []).find((item) => item.id === Number(value));
  if (!line) throw new DemoError("Budjettiriviä ei löydy tältä työltä");
  if (line.projectId !== projectId) throw new DemoError("Budjettirivi kuuluu toiseen työhön");
  return line;
}

function applyBudgetLine(line: BudgetLine, record: Record<string, unknown>) {
  const code = typeof record.code === "string" ? record.code.trim() : "";
  const name = typeof record.name === "string" ? record.name.trim() : "";
  const costType = record.costType as CostType;
  const amount = Number(record.budgetAmount);
  if (!code) throw new DemoError("Koodi puuttuu");
  if (code.length > 20) throw new DemoError("Koodi saa olla enintään 20 merkkiä");
  if (!name) throw new DemoError("Nimi puuttuu");
  if (!COST_TYPES.includes(costType)) throw new DemoError("Valitse kustannuslaji");
  if (!Number.isFinite(amount) || amount < 0) throw new DemoError("Budjetin on oltava 0 € tai enemmän");
  const hours = record.budgetHours === null || record.budgetHours === undefined || record.budgetHours === "" ? null : Number(record.budgetHours);
  if (hours !== null && hours < 0) throw new DemoError("Tuntibudjetti ei voi olla negatiivinen");
  line.code = code;
  line.name = name;
  line.costType = costType;
  line.budgetAmount = money(amount);
  line.budgetHours = costType === "LABOUR" ? hours : null;
}

/** Fills in the derived fields of a stored purchase invoice, as the backend's summary does. */
function purchaseView(db: DemoDb, invoice: PurchaseInvoice): PurchaseInvoice {
  const allocations: PurchaseAllocation[] = invoice.allocations.map((allocation) => {
    const project = db.projects.find((item) => item.id === allocation.projectId);
    const line = (db.budgetLines ?? []).find((item) => item.id === allocation.budgetLineId);
    return {
      ...allocation,
      projectCode: project?.code ?? "",
      projectName: project?.name ?? "",
      budgetLineCode: line?.code ?? null,
      budgetLineName: line?.name ?? null,
      billedOnInvoice: allocation.invoiceId ? db.invoices.find((item) => item.id === allocation.invoiceId)?.number ?? null : null,
    };
  });
  const allocated = money(allocations.reduce((sum, item) => sum + item.amount, 0));
  const unallocated = money(invoice.netAmount - allocated);
  return {
    ...invoice,
    total: money(invoice.netAmount + invoice.vatAmount),
    allocations,
    allocatedAmount: allocated,
    unallocatedAmount: unallocated,
    status: allocated === 0 ? "OPEN" : unallocated === 0 ? "ALLOCATED" : "PARTIAL",
    paymentStatus: invoice.paymentStatus ?? "OPEN",
  };
}

function demoBusinessIdIsValid(value: string): boolean {
  return businessIdIsValid(value);
}

/** Same rules as the backend's PurchaseInvoiceService. */
function applyPurchase(db: DemoDb, invoice: PurchaseInvoice, record: Record<string, unknown>) {
  const value = (key: string) => (typeof record[key] === "string" ? (record[key] as string).trim() : "");
  const supplier = value("supplierName");
  if (!supplier) throw new DemoError("Toimittaja puuttuu");
  const businessId = value("supplierBusinessId");
  if (businessId && !demoBusinessIdIsValid(businessId)) throw new DemoError("Toimittajan Y-tunnus ei ole kelvollinen");
  const number = value("invoiceNumber");
  if (!number) throw new DemoError("Laskun numero puuttuu");
  const invoiceDate = value("invoiceDate");
  if (!invoiceDate) throw new DemoError("Laskun päivä puuttuu");
  const dueDate = value("dueDate") || null;
  if (dueDate && dueDate < invoiceDate) throw new DemoError("Eräpäivä ei voi olla ennen laskun päivää");
  const net = Number(record.netAmount);
  if (!Number.isFinite(net) || net <= 0) throw new DemoError("Veroton summa on oltava yli 0 €");
  const vat = record.vatAmount === undefined || record.vatAmount === null || record.vatAmount === "" ? 0 : Number(record.vatAmount);
  if (!Number.isFinite(vat) || vat < 0) throw new DemoError("ALV ei voi olla negatiivinen");
  const reverseCharge = record.reverseCharge === true;
  if (invoice.paymentStatus !== "PAID") {
    try {
      invoice.supplierIban = cleanIban(record.supplierIban as string | null);
      invoice.supplierBic = cleanBic(record.supplierBic as string | null);
      invoice.paymentReference = cleanReference(record.paymentReference as string | null);
    } catch (failure) {
      throw new DemoError(failure instanceof Error ? failure.message : "Maksutiedot eivät kelpaa");
    }
  }
  if (reverseCharge && vat !== 0) throw new DemoError("Käännetyn verovelvollisuuden laskulla ei ole arvonlisäveroa");
  const key = businessId || supplier.toLowerCase();
  const duplicate = (db.purchaseInvoices ?? []).find((item) => item.id !== invoice.id && item.invoiceNumber === number
    && (item.supplierBusinessId || item.supplierName.trim().toLowerCase()) === key);
  if (duplicate) throw new DemoError(`Toimittajan lasku ${number} on jo kirjattu`, 409);
  Object.assign(invoice, {
    supplierName: supplier,
    supplierBusinessId: businessId || null,
    invoiceNumber: number,
    invoiceDate,
    dueDate,
    netAmount: money(net),
    vatAmount: money(vat),
    reverseCharge,
    description: value("description") || null,
  });
}

function purchaseLines(db: DemoDb, projectId: number): ProjectPurchase[] {
  return (db.purchaseInvoices ?? []).flatMap((invoice) => invoice.allocations
    .filter((allocation) => allocation.projectId === projectId)
    .map((allocation) => ({
      id: allocation.id,
      purchaseInvoiceId: invoice.id,
      supplierName: invoice.supplierName,
      invoiceNumber: invoice.invoiceNumber,
      invoiceDate: invoice.invoiceDate,
      budgetLineCode: (db.budgetLines ?? []).find((line) => line.id === allocation.budgetLineId)?.code ?? null,
      amount: allocation.amount,
      description: allocation.description,
    })))
    .sort((a, b) => b.invoiceDate.localeCompare(a.invoiceDate));
}

export function costReport(db: DemoDb, projectId: number): CostReport {
  const lines = budgetLinesOf(db, projectId);
  const actual = new Map<number | null, { cost: number; hours: number }>();
  const bucket = (id: number | null | undefined) => {
    const key = id ?? null;
    if (!actual.has(key)) actual.set(key, { cost: 0, hours: 0 });
    return actual.get(key)!;
  };
  for (const entry of db.timesheets.filter((item) => item.projectId === projectId)) {
    const rate = db.workTypes.find((type) => type.id === entry.workTypeId)?.costRate ?? 0;
    const target = bucket(entry.budgetLineId);
    target.hours += entry.totalHours;
    target.cost += entry.totalHours * rate;
  }
  for (const line of db.jobMaterials.filter((item) => item.projectId === projectId)) {
    const unitCost = line.unitCost ?? db.materials.find((item) => item.id === line.materialId)?.purchasePrice ?? 0;
    bucket(line.budgetLineId).cost += line.quantity * unitCost;
  }
  for (const invoice of db.purchaseInvoices ?? []) {
    for (const allocation of invoice.allocations.filter((item) => item.projectId === projectId)) {
      bucket(allocation.budgetLineId).cost += allocation.amount;
    }
  }
  const percent = (used: number, budget: number) => (budget === 0 ? null : Math.round((used * 100) / budget));
  const rows = lines.map((line) => {
    const used = bucket(line.id);
    return {
      id: line.id, code: line.code, name: line.name, costType: line.costType,
      budget: money(line.budgetAmount), budgetHours: line.budgetHours,
      actual: money(used.cost), actualHours: money(used.hours),
      remaining: money(line.budgetAmount - used.cost), usedPercent: percent(used.cost, line.budgetAmount),
    };
  });
  const unbooked = bucket(null);
  const budgetTotal = lines.reduce((sum, line) => sum + line.budgetAmount, 0);
  const actualTotal = rows.reduce((sum, row) => sum + row.actual, 0) + unbooked.cost;
  const invoicedNet = db.invoices.filter((invoice) => invoice.projectId === projectId && invoice.status !== "DRAFT")
    .reduce((sum, invoice) => sum + invoice.subtotal, 0);
  return {
    projectId, lines: rows,
    unbookedActual: money(unbooked.cost), unbookedHours: money(unbooked.hours),
    budgetTotal: money(budgetTotal), actualTotal: money(actualTotal), remainingTotal: money(budgetTotal - actualTotal),
    usedPercent: percent(actualTotal, budgetTotal),
    invoicedNet: money(invoicedNet), marginToDate: money(invoicedNet - actualTotal),
  };
}

function companyOf(db: DemoDb): Company {
  return db.company ?? COMPANY;
}

const BUSINESS_ID_WEIGHTS = [7, 9, 10, 5, 8, 4, 2];

function businessIdIsValid(value: string): boolean {
  if (!/^\d{7}-\d$/.test(value)) return false;
  const sum = BUSINESS_ID_WEIGHTS.reduce((total, weight, index) => total + weight * Number(value[index]), 0);
  const remainder = sum % 11;
  if (remainder === 1) return false;
  return (remainder === 0 ? 0 : 11 - remainder) === Number(value[8]);
}

/** Same rules as the backend's CompanyService, so the demo behaves like the real app. */
function updateCompany(db: DemoDb, record: Record<string, unknown>): Company {
  const value = (key: string) => (typeof record[key] === "string" ? (record[key] as string).trim() : "");
  const name = value("name");
  if (!name) throw new DemoError("Yrityksen nimi puuttuu");
  const businessId = value("businessId");
  if (!businessIdIsValid(businessId)) throw new DemoError("Y-tunnus ei ole kelvollinen");
  const postalCode = value("postalCode");
  if (postalCode && !/^\d{5}$/.test(postalCode)) throw new DemoError("Postinumerossa on oltava 5 numeroa");
  const iban = value("iban");
  if (iban && !ibanIsValid(iban)) throw new DemoError("Tilinumero ei ole kelvollinen suomalainen IBAN");
  const bic = value("bic").toUpperCase();
  if (bic && !/^[A-Z]{6}[A-Z0-9]{2}([A-Z0-9]{3})?$/.test(bic)) throw new DemoError("BIC-tunnus ei ole kelvollinen");
  const days = Number(record.paymentTermDays ?? 14);
  if (!Number.isInteger(days) || days < 0 || days > 90) throw new DemoError("Maksuehdon on oltava 0–90 päivää");
  const streetAddress = value("streetAddress");
  const city = value("city");
  const place = [postalCode, city].filter(Boolean).join(" ");
  const company: Company = {
    name,
    businessId,
    streetAddress: streetAddress || null,
    postalCode: postalCode || null,
    city: city || null,
    address: [streetAddress, place].filter(Boolean).join(", "),
    email: value("email") || null,
    phone: value("phone") || null,
    iban: iban ? ibanCompact(iban).replace(/(.{4})(?!$)/g, "$1 ") : null,
    bic: bic || null,
    paymentTermDays: days,
    paymentTerms: paymentTermsText(days),
  };
  db.company = company;
  return company;
}

function lineOf(kind: InvoiceLineKind, description: string, quantity: number, unit: string | null, unitPrice: number, workShare: number): InvoiceLine {
  return { kind, description, quantity, unit, unitPrice: money(unitPrice), amount: money(quantity * unitPrice), workShare: money(workShare) };
}

/** Same rule as the backend's InvoiceService.pendingForProject. */
function pendingFor(db: DemoDb, project: Project) {
  const timeAndMaterial = project.billingMode !== "FIXED_PRICE";
  const hours = timeAndMaterial ? db.timesheets.filter((item) => item.projectId === project.id && !item.invoiceId && !item.billedOutside) : [];
  const materials = timeAndMaterial ? db.jobMaterials.filter((item) => item.projectId === project.id && !item.invoiceId && !item.billedOutside) : [];
  const purchases = (db.purchaseInvoices ?? []).flatMap((invoice) => invoice.allocations
    .filter((allocation) => allocation.projectId === project.id && allocation.billable && !allocation.invoiceId && !allocation.billedOutside)
    .map((allocation) => ({ invoice, allocation })));
  const extras = (db.extraWorks ?? []).filter((work) => work.projectId === project.id && work.status === "APPROVED" && !work.invoiceNumber && work.amount != null);
  const lines: InvoiceLine[] = [];
  const byType = new Map<number, typeof hours>();
  hours.forEach((entry) => byType.set(entry.workTypeId, [...(byType.get(entry.workTypeId) ?? []), entry]));
  byType.forEach((group, workTypeId) => {
    const type = db.workTypes.find((item) => item.id === workTypeId);
    const total = group.reduce((sum, entry) => sum + entry.totalHours, 0);
    const rate = type?.hourlyRate ?? 0;
    lines.push(lineOf("LABOUR", type ? `Työ: ${type.name}` : "Työ", total, "h", rate, total * rate));
  });
  const byMaterial = new Map<string, typeof materials>();
  materials.forEach((line) => { const key = `${line.materialId}|${line.unitPrice}`; byMaterial.set(key, [...(byMaterial.get(key) ?? []), line]); });
  byMaterial.forEach((group) => {
    const quantity = group.reduce((sum, line) => sum + line.quantity, 0);
    lines.push(lineOf("MATERIAL", `${group[0].name} (${group[0].sku})`, quantity, "kpl", group[0].unitPrice, 0));
  });
  purchases.forEach(({ invoice, allocation }) => {
    const price = money(allocation.amount * (1 + (allocation.markupPercent ?? 0) / 100));
    const text = `${invoice.supplierName} ${invoice.invoiceNumber}${allocation.description ? `: ${allocation.description}` : invoice.description ? `: ${invoice.description}` : ""}`;
    lines.push(lineOf("PURCHASE", text, 1, "erä", price, 0));
  });
  extras.forEach((work) => lines.push(lineOf("EXTRA_WORK", `Lisätyö: ${work.title}`, 1, "erä", work.amount ?? 0, (work.amount ?? 0) * work.workSharePercent / 100)));
  return { hours, materials, purchases, extras, lines };
}

function buildInvoice(db: DemoDb, project: Project, lines: InvoiceLine[]): Invoice {
  const company = companyOf(db);
  if (!company.iban) throw new DemoError("Lisää yrityksen tilinumero asetuksiin ennen laskutusta", 409);
  const customer = db.customers.find((item) => item.id === project.customerId) ?? null;
  const subtotal = money(lines.reduce((sum, line) => sum + line.amount, 0));
  const labourNet = money(lines.reduce((sum, line) => sum + (line.workShare ?? 0), 0));
  const vat = money(subtotal * 0.255);
  const total = money(subtotal + vat);
  const credit = householdCredit(labourNet, customer?.type === "PRIVATE");
  const used = db.invoices.reduce((max, invoice) => Math.max(max, Number(invoice.number.replace(/\D/g, "")) || 0), 1040);
  const number = `L-${used + 1}`;
  return {
    id: nextId(db),
    number,
    reference: viitenumero(number.replace(/\D/g, "")),
    status: "SENT",
    issueDate: todayIso(),
    dueDate: addDays(todayIso(), company.paymentTermDays),
    paymentTerms: company.paymentTerms,
    customerId: customer?.id ?? null,
    customerName: customer?.name ?? project.clientName,
    customerType: customer?.type ?? null,
    projectId: project.id,
    projectName: project.name,
    labourNet,
    materialNet: money(subtotal - labourNet),
    subtotal,
    vat,
    total,
    householdCredit: credit.estimate,
    sellerName: company.name,
    sellerBusinessId: company.businessId,
    sellerAddress: company.address,
    sellerEmail: company.email,
    sellerPhone: company.phone,
    sellerIban: company.iban,
    sellerBic: company.bic,
    lines,
  };
}

/** Where the site is served from, so links work on GitHub Pages (/tehty.io) too. */
function siteBase(): string {
  if (typeof window === "undefined") return "";
  return `${window.location.origin}${window.location.pathname.startsWith("/tehty.io") ? "/tehty.io" : ""}`;
}

function billingOf(db: DemoDb, project: Project): BillingSummary {
  const instalments = (db.instalments ?? []).filter((item) => item.projectId === project.id).sort((a, b) => a.position - b.position);
  const pending = pendingFor(db, project);
  return {
    mode: project.billingMode ?? "TIME_AND_MATERIAL",
    workSharePercent: project.workSharePercent ?? null,
    instalments,
    contractTotal: money(instalments.reduce((sum, item) => sum + item.amount, 0)),
    instalmentsInvoiced: money(instalments.filter((item) => item.invoiceId).reduce((sum, item) => sum + item.amount, 0)),
    nextInvoice: pending.lines,
    nextInvoiceNet: money(pending.lines.reduce((sum, line) => sum + line.amount, 0)),
  };
}

function extraView(work: ExtraWork & { approvalToken?: string | null }): ExtraWork {
  const { approvalToken, ...rest } = work as ExtraWork & { approvalToken?: string | null; projectId?: number };
  return { ...rest, shared: Boolean(approvalToken) };
}

function portalView(db: DemoDb, token: string) {
  const quote = must(db.quotes.find((item) => item.shareToken === token), "Asiakaslinkki ei ole voimassa");
  const customer = db.customers.find((item) => item.id === quote.customerId);
  return {
    quote,
    customerAddress: customer?.address ?? null,
    customerCity: customer?.city ?? null,
    invoices: db.invoices.filter((item) => item.customerId === quote.customerId).map(displayInvoice),
    seller: companyOf(db),
    options: quoteOptionsOf(db).filter((o) => o.quoteId === quote.id).sort((a, b) => a.position - b.position || a.id - b.id).map(optionView),
  };
}

/** Lisävalinnat on demo quotes, kept lazily on the demo database. */
type DemoQuoteOption = { id: number; quoteId: number; title: string; description: string | null; amount: number; selected: boolean; position: number };

function quoteOptionsOf(db: DemoDb): DemoQuoteOption[] {
  const holder = db as DemoDb & { quoteOptions?: DemoQuoteOption[] };
  if (!holder.quoteOptions) {
    // The demo's first open quote gets two options so the feature is visible straight away.
    const open = db.quotes.find((q) => q.status === "SENT") ?? db.quotes.find((q) => q.status === "DRAFT");
    holder.quoteOptions = open ? [
      { id: 990001, quoteId: open.id, title: "Ulkoyksikön seinäteline", description: "Galvanoitu teline ja tärinänvaimentimet", amount: 180, selected: false, position: 0 },
      { id: 990002, quoteId: open.id, title: "Huoltosopimus 1. vuosi", description: "Vuosihuolto ja suodattimien vaihto", amount: 149, selected: false, position: 1 },
    ] : [];
  }
  return holder.quoteOptions;
}

function withVat(net: number) {
  return Math.round(net * 1.255 * 100) / 100;
}

function optionView(o: DemoQuoteOption) {
  return { id: o.id, title: o.title, description: o.description, amount: o.amount, amountWithVat: withVat(o.amount), selected: o.selected };
}

export function demoRequest(method: string, path: string, body?: unknown): unknown {
  const [pathname, search = ""] = path.split("?");
  const db = read();
  const result = route(db, method.toUpperCase(), pathname, body ?? {}, new URLSearchParams(search));
  write(db);
  return result;
}

const NOT_HANDLED = Symbol("not handled");

/** Who is logged in to the browser demo (owner unless the field worker logged in). */
function demoSession(): { role: string; name: string } {
  try {
    const raw = typeof sessionStorage === "undefined" ? null : sessionStorage.getItem("kentta-session");
    const s = raw ? JSON.parse(raw) : null;
    if (s?.role) return { role: String(s.role), name: String(s.name ?? "") };
  } catch { /* fall through */ }
  return { role: "OWNER", name: "Emilia Laine" };
}
const demoActsForOthers = () => ["OWNER", "OFFICE"].includes(demoSession().role);
const demoUserName = () => demoSession().name;

/** Totals from the rows, as the server's InvoiceDrafts.recalculate: discounts, comments at zero, reverse charge without VAT. */
function recalculateDraft(invoice: Invoice) {
  const lines = invoice.lines ?? [];
  const subtotal = money(lines.reduce((sum, l) => sum + l.amount, 0));
  const labour = money(lines.reduce((sum, l) => sum + (l.workShare ?? 0), 0));
  const vat = invoice.vatMode === "REVERSE_CHARGE" ? 0 : money(subtotal * 0.255);
  invoice.subtotal = subtotal;
  invoice.labourNet = labour;
  invoice.materialNet = money(subtotal - labour);
  invoice.vat = vat;
  invoice.total = money(subtotal + vat);
  invoice.householdCredit = householdCredit(labour, invoice.customerType === "PRIVATE").estimate;
}

/** The invoice editor in the browser demo: drafts, edited rows, jobs added, reverse charge, finish and delete. */
function invoiceDraftRequest(db: DemoDb, method: string, path: string, record: Record<string, unknown>): unknown {
  const draftOf = (id: number) => {
    const invoice = must(db.invoices.find((i) => i.id === id), "Laskua ei löydy");
    if (invoice.status !== "DRAFT") throw new DemoError("Lasku on jo valmis eikä sitä voi muokata", 409);
    invoice.lines ??= [];
    return invoice;
  };
  const addJob = (invoice: Invoice, projectId: number) => {
    const project = must(db.projects.find((p) => p.id === projectId), "Työtä ei löydy");
    const pending = pendingFor(db, project);
    if (pending.lines.length === 0) throw new DemoError(`Työllä ${project.code} ei ole laskuttamatonta.`, 409);
    if (!invoice.projectId) { invoice.projectId = project.id; invoice.projectName = project.name; }
    if (!invoice.buyerReference && project.details?.buyerReference) invoice.buyerReference = project.details.buyerReference;
    if ((invoice.lines ?? []).length > 0) invoice.lines!.push({ ...lineOf("COMMENT", `${project.code} ${project.name}`, 0, null, 0, 0), id: nextId(db) });
    pending.lines.forEach((line) => invoice.lines!.push({ ...line, id: nextId(db), manual: false } as InvoiceLine));
    pending.hours.forEach((h) => { h.invoiceId = invoice.id; });
    pending.materials.forEach((m) => { m.invoiceId = invoice.id; });
    pending.purchases.forEach(({ allocation }) => { allocation.invoiceId = invoice.id; });
    pending.extras.forEach((w) => { w.invoiceNumber = invoice.number; });
    recalculateDraft(invoice);
  };
  const applyLine = (line: InvoiceLine & { manual?: boolean }) => {
    const description = record.description !== undefined ? String(record.description).trim() : line.description;
    if (!description) throw new DemoError("Kirjoita riville teksti");
    line.description = description;
    if (record.productCode !== undefined) line.productCode = String(record.productCode).trim() || null;
    if (line.kind === "COMMENT") { line.quantity = 0; line.unitPrice = 0; line.amount = 0; line.workShare = 0; line.discountPercent = null; return; }
    const quantity = record.quantity !== undefined ? Number(record.quantity) : line.quantity;
    const price = record.unitPrice !== undefined ? Number(record.unitPrice) : line.unitPrice;
    const discount = record.discountPercent !== undefined ? Number(record.discountPercent) : line.discountPercent ?? 0;
    if (!Number.isFinite(quantity) || !Number.isFinite(price)) throw new DemoError("Anna määrä ja à-hinta");
    if (discount < 0 || discount > 100) throw new DemoError("Alennus 0–100 %");
    if (record.unit !== undefined) line.unit = String(record.unit).trim() || null;
    const before = line.amount;
    const beforeWork = line.workShare ?? 0;
    line.quantity = quantity;
    line.unitPrice = price;
    line.discountPercent = discount ? discount : null;
    line.amount = money(quantity * price * (1 - discount / 100));
    if (line.manual) line.workShare = line.kind === "LABOUR" ? line.amount : 0;
    else line.workShare = before ? money(beforeWork * line.amount / before) : 0;
  };

  if (path === "/invoices/drafts" && method === "POST") {
    const company = companyOf(db);
    if (!company.iban) throw new DemoError("Lisää yrityksen tilinumero asetuksiin ennen laskutusta", 409);
    const projectId = record.projectId ? Number(record.projectId) : null;
    const project = projectId ? db.projects.find((p) => p.id === projectId) : undefined;
    const customer = db.customers.find((c) => c.id === Number(record.customerId)) ?? (project ? db.customers.find((c) => c.id === project.customerId) : undefined);
    if (!customer) throw new DemoError("Valitse asiakas");
    const term = customer.paymentTermDays ?? company.paymentTermDays;
    const invoice: Invoice = {
      id: nextId(db), number: `LUONNOS-${nextId(db)}`, reference: "", status: "DRAFT", issueDate: todayIso(), dueDate: addDays(todayIso(), term),
      paymentTerms: paymentTermsText(term), customerId: customer.id, customerName: customer.name, customerType: customer.type, projectId: null, projectName: "",
      labourNet: 0, materialNet: 0, subtotal: 0, vat: 0, total: 0, householdCredit: 0, sellerName: company.name, sellerBusinessId: company.businessId,
      sellerAddress: company.address, sellerEmail: company.email, sellerPhone: company.phone, sellerIban: company.iban, sellerBic: company.bic, lines: [],
      vatMode: customer.billing?.vatMode === "REVERSE_CHARGE" ? "REVERSE_CHARGE" : "NORMAL",
    };
    db.invoices.unshift(invoice);
    if (projectId) addJob(invoice, projectId);
    return invoice;
  }
  const jobMatch = path.match(/^\/invoices\/(\d+)\/jobs\/(\d+)$/);
  if (jobMatch && method === "POST") {
    const invoice = draftOf(Number(jobMatch[1]));
    addJob(invoice, Number(jobMatch[2]));
    return invoice;
  }
  const linesMatch = path.match(/^\/invoices\/(\d+)\/lines(?:\/(\d+))?$/);
  if (linesMatch) {
    const invoice = draftOf(Number(linesMatch[1]));
    const lines = invoice.lines!;
    if (!linesMatch[2] && method === "POST") {
      const kind = String(record.kind ?? "MATERIAL").toUpperCase() as InvoiceLineKind;
      if (!["LABOUR", "MATERIAL", "COMMENT"].includes(kind)) throw new DemoError("Rivin laji on työ, tarvike tai kommentti");
      const line = { ...lineOf(kind, "", 0, null, 0, 0), id: nextId(db), manual: true } as InvoiceLine & { manual?: boolean };
      applyLine(line);
      lines.push(line);
    } else {
      const index = lines.findIndex((l) => l.id === Number(linesMatch[2]));
      if (index < 0) throw new DemoError("Riviä ei löydy");
      const line = lines[index] as InvoiceLine & { manual?: boolean };
      if (method === "DELETE") {
        if (!line.manual && line.kind !== "COMMENT") throw new DemoError("Työltä haettua riviä ei voi poistaa yksin. Poista luonnos, jolloin työn rivit palaavat laskuttamattomiksi.", 409);
        lines.splice(index, 1);
      } else {
        applyLine(line);
      }
    }
    recalculateDraft(invoice);
    return invoice;
  }
  const reminderMatch = path.match(/^\/invoices\/(\d+)\/reminder$/);
  if (reminderMatch && method === "POST") {
    const invoice = must(db.invoices.find((i) => i.id === Number(reminderMatch[1])), "Laskua ei löydy");
    if (invoice.status === "PAID" || invoice.status === "DRAFT" || invoice.dueDate >= todayIso()) throw new DemoError("Lasku ei ole erääntynyt.", 409);
    invoice.remindedAt = new Date().toISOString();
    return displayInvoice(invoice);
  }
  const draftMatch = path.match(/^\/invoices\/(\d+)\/(draft|finish)$/);
  if (draftMatch) {
    const invoice = draftOf(Number(draftMatch[1]));
    if (draftMatch[2] === "draft") {
      if (record.vatMode !== undefined) invoice.vatMode = record.vatMode === "REVERSE_CHARGE" ? "REVERSE_CHARGE" : "NORMAL";
      if (record.buyerReference !== undefined) invoice.buyerReference = String(record.buyerReference).trim() || null;
      if (record.extraText !== undefined) invoice.extraText = String(record.extraText).trim() || null;
      if (record.tradeName !== undefined) {
        const legal = companyOf(db).name;
        const trade = String(record.tradeName).trim();
        if (trade && !demoSettings(db).invoicing.tradeNames.includes(trade)) throw new DemoError("Aputoiminimeä ei ole asetuksissa");
        invoice.sellerName = trade ? `${trade} (${legal})` : legal;
      }
      if (typeof record.dueDate === "string" && record.dueDate) {
        if (record.dueDate < todayIso()) throw new DemoError("Eräpäivä ei voi olla menneisyydessä");
        invoice.dueDate = record.dueDate;
      }
      recalculateDraft(invoice);
      return invoice;
    }
    if (!(invoice.lines ?? []).some((l) => l.kind !== "COMMENT")) throw new DemoError("Laskulla ei ole rivejä", 409);
    const used = db.invoices.reduce((max, i) => Math.max(max, i.status === "DRAFT" ? 0 : Number(i.number.replace(/\D/g, "")) || 0), 1040);
    const draftNumber = invoice.number;
    invoice.number = `L-${used + 1}`;
    invoice.reference = viitenumero(String(used + 1));
    invoice.status = "SENT";
    invoice.issueDate = todayIso();
    invoice.lateInterest = demoSettings(db).invoicing.lateInterest;
    (db.extraWorks ?? []).forEach((w) => { if (w.invoiceNumber === draftNumber) w.invoiceNumber = invoice.number; });
    recalculateDraft(invoice);
    return invoice;
  }
  const deleteMatch = path.match(/^\/invoices\/(\d+)$/);
  if (deleteMatch && method === "DELETE") {
    const invoice = draftOf(Number(deleteMatch[1]));
    db.timesheets.forEach((h) => { if (h.invoiceId === invoice.id) h.invoiceId = null; });
    db.jobMaterials.forEach((m) => { if (m.invoiceId === invoice.id) m.invoiceId = null; });
    (db.purchaseInvoices ?? []).forEach((p) => p.allocations.forEach((a) => { if (a.invoiceId === invoice.id) a.invoiceId = null; }));
    (db.extraWorks ?? []).forEach((w) => { if (w.invoiceNumber === invoice.number) w.invoiceNumber = null; });
    db.invoices = db.invoices.filter((i) => i.id !== invoice.id);
    return undefined;
  }
  return NOT_HANDLED;
}

/** Customer messages in the browser demo: the same ready texts; "sending" only keeps the message on the job. */
function demoMessages(db: DemoDb, method: string, projectId: number, draft: boolean, record: Record<string, unknown>, query: URLSearchParams): unknown {
  const project = must(db.projects.find((item) => item.id === projectId), "Työtä ei löydy");
  const customer = db.customers.find((item) => item.id === project.customerId) ?? db.customers.find((item) => item.name === project.clientName);
  const recipient = customer?.email || null;
  db.customerMessages ??= [];
  if (!draft && method === "GET") return db.customerMessages.filter((m) => m.projectId === projectId).sort((a, b) => b.createdAt.localeCompare(a.createdAt));
  const company = companyOf(db).name;
  const sign = `\n\nYstävällisin terveisin\nDemo Käyttäjä\n${company}`;
  const address = project.siteAddress ? project.siteAddress : null;
  if (draft) {
    const kind = query.get("kind") ?? "";
    const eta = Number(query.get("eta") ?? 0);
    const when = project.scheduledStart ? project.scheduledStart.slice(0, 16).replace("T", " klo ") : "[sovittu aika]";
    const texts: Record<string, [string, string]> = {
      VISIT_CONFIRM: [`Käyntivahvistus: ${project.name}`, `Hei,\n\nvahvistamme käynnin: ${when}${address ? `, ${address}` : ""}.\nJos aika ei sovi, vastaattehan tähän viestiin.${sign}`],
      ON_THE_WAY: ["Olemme matkalla", `Hei,\n\nasentajamme on matkalla${address ? ` kohteeseen ${address}` : ""}.${eta > 0 ? ` Arvioitu saapuminen noin ${eta} minuutin kuluttua.` : ""}${sign}`],
      DONE: [`Työ valmis: ${project.name}`, `Hei,\n\ntyö "${project.name}" on valmis. Kiitos, että valitsitte ${company}.\nJos jotain jäi kysyttävää, vastaattehan tähän viestiin.${sign}`],
      FREE: [project.name, `Hei,\n\n${sign}`],
    };
    const text = texts[kind];
    if (!text) throw new DemoError("Tuntematon viestityyppi.", 400);
    return { kind, recipient, subject: text[0], body: text[1] };
  }
  if (!recipient) throw new DemoError("Asiakkaalla ei ole sähköpostiosoitetta. Lisää se asiakkaan tietoihin.", 400);
  const message = { id: nextId(db), projectId, kind: String(record.kind ?? "FREE"), recipient, subject: String(record.subject ?? ""), body: String(record.body ?? ""),
    sentByName: "Demo Käyttäjä (demossa viestiä ei lähetetä)", createdAt: new Date().toISOString() };
  db.customerMessages.push(message);
  return message;
}

function route(db: DemoDb, method: string, path: string, body: unknown, query: URLSearchParams): unknown {
  const record = (body ?? {}) as Record<string, unknown>;

  if (path.startsWith("/clock")) return clockRequest(db, method, path, record);
  if (path === "/request-form" || path === "/request-form/new-key" || /^\/portal\/(form|customer)\//.test(path) || /^\/customers\/\d+\/portal-link$/.test(path)) {
    return portalDemo(db, method, path, record);
  }

  const boards = boardRequest(db, method, path, body, () => nextId(db), (message, status) => { throw new DemoError(message, status); });
  if (boards.handled) return boards.result;
  const hub = jobHubRequest(db, method, query.toString() ? `${path}?${query}` : path, body, () => nextId(db), (message, status) => { throw new DemoError(message, status); });
  if (hub.handled) return hub.result;
  const forms = formTemplateRequest(db, method, path, body, () => nextId(db), (message, status) => { throw new DemoError(message, status); });
  if (forms.handled) return forms.result;
  const messageMatch = path.match(/^\/projects\/(\d+)\/messages(\/draft)?$/);
  if (messageMatch) return demoMessages(db, method, Number(messageMatch[1]), Boolean(messageMatch[2]), record, query);
  if (path === "/exports/accounting.csv" && method === "GET") return accountingCsv(db, query);
  const pricing = priceRequest(db, method, path, record);
  if (pricing !== NOT_HANDLED) return pricing;
  const varasto = stockRequest(db, method, path, record, query);
  if (varasto !== NOT_HANDLED) return varasto;
  const kalusto = resourceRequest(db, method, path, record, query);
  if (kalusto !== NOT_HANDLED) return kalusto;
  const contract = contractRequest(db, method, path, record, query);
  if (contract !== NOT_HANDLED) return contract;
  const preference = path.match(/^\/me\/preferences\/([a-z-]+)$/);
  if (preference) {
    if (preference[1] !== "job-view") throw new DemoError("Tuntematon valinta", 400);
    const key = `${demoSession().name}:${preference[1]}`;
    db.preferences ??= {};
    if (method === "GET") return { value: db.preferences[key] ?? null };
    if (method === "PUT") {
      if (!body || typeof body !== "object" || Array.isArray(body)) throw new DemoError("Valinnat puuttuvat", 400);
      db.preferences[key] = body;
      return null;
    }
    if (method === "DELETE") { delete db.preferences[key]; return null; }
  }
  const recent = recentRequest(db, method, path, query, body, demoSession().role, (message, status) => { throw new DemoError(message, status ?? 400); });
  if (recent.handled) return recent.result;
  const jobi = jobiRequest(db, method, path, query, body, () => nextId(db), (message, status) => { throw new DemoError(message, status ?? 400); });
  if (jobi.handled) return jobi.result;
  const draftResult = invoiceDraftRequest(db, method, path, record);
  if (draftResult !== NOT_HANDLED) return draftResult;
  if (path === "/projects/to-invoice") return db.projects.filter((p) => p.billingMode !== "FIXED_PRICE" && pendingFor(db, p).lines.length > 0).map((p) => p.id);
  if (path === "/surveys/summary") return { sent: 0, answered: 0, averageScore: null, nps: null, latest: [] };
  if (/^\/projects\/\d+\/surveys$/.test(path)) {
    if (method === "GET") return [];
    throw new DemoError("Asiakaskysely lähetetään oikeassa palvelussa, ei selaimen demossa.");
  }
  if (path === "/billing/features") {
    return { plan: "DEMO", label: "Demo", trialExpired: false, trialEndsAt: null,
      features: ["PURCHASES", "PURCHASE_ORDERS", "CONTRACT_BILLING", "OWN_FORMS", "CALENDAR_SYNC", "BOARDS", "MAP", "INTEGRATIONS"] };
  }
  if (path.startsWith("/billing")) throw new DemoError("Paketit näkyvät oikeassa palvelussa, ei selaimen demossa.");
  if (path.startsWith("/imports")) {
    if (method === "GET" && path === "/imports") return [];
    throw new DemoError("Tiedostojen tuonti toimii oikeassa palvelussa, ei selaimen demossa.");
  }
  const mapped = mapRequest(db, method, path, query, body, (message, status) => { throw new DemoError(message, status); });
  if (mapped.handled) return mapped.result;
  const ai = aiRequest(db, method, path, body, () => nextId(db), (message, status) => { throw new DemoError(message, status); });
  if (ai.handled) return ai.result;

  if (method === "GET" && path === "/dashboard") {
    const open = db.projects.filter((project) => project.status !== "COMPLETED" && project.status !== "CANCELLED").length;
    const unbilled = db.timesheets.filter((entry) => !entry.invoiceId && !entry.billedOutside).reduce((sum, entry) => sum + entry.totalHours, 0);
    return {
      customerCount: db.customers.length,
      projectCount: db.projects.length,
      openProjectCount: open,
      taskCount: db.tasks.length,
      quoteCount: db.quotes.length,
      companyName: companyOf(db).name,
      businessId: companyOf(db).businessId,
      todayJobCount: db.projects.filter((project) => project.status === "ACTIVE").length,
      unbilledHours: Math.round(unbilled * 10) / 10,
      openQuoteCount: db.quotes.filter((quote) => quote.status === "DRAFT" || quote.status === "SENT").length,
      overdueInvoiceCount: db.invoices.filter((invoice) => invoice.status === "OVERDUE" || (invoice.status === "SENT" && invoice.dueDate < todayIso())).length,
    };
  }

  // Browser demo: the switches at their defaults; no first-steps list, the data is already there.
  if (method === "GET" && path === "/features") return { MOBILE_APPS_COMING_SOON: true, ONBOARDING_CHECKLIST: false };
  // Browser demo: calendar sync needs the server, so it shows as not available.
  if (method === "GET" && path === "/calendar") {
    return { feed: null, providers: [
      { provider: "GOOGLE", name: "Google-kalenteri", configured: false, connected: false, accountEmail: null, status: null, lastSyncAt: null, lastError: null },
      { provider: "MICROSOFT", name: "Outlook / Microsoft 365", configured: false, connected: false, accountEmail: null, status: null, lastSyncAt: null, lastError: null },
    ] };
  }
  if (path === "/calendar/feed") throw new DemoError("Kalenterilinkki toimii vain oikeassa palvelussa, ei selaimen demossa.");
  if (method === "GET" && path === "/calendar/busy") return [];
  if (method === "GET" && path === "/company") {
    return companyOf(db);
  }

  if (method === "PUT" && path === "/admin/company") {
    return updateCompany(db, record);
  }

  if (path === "/customers") {
    if (method === "GET") return db.customers;
    if (method === "POST") {
      const customer: Customer = {
        id: nextId(db),
        name: text(record.name, "Nimeämätön asiakas"),
        type: text(record.type, "COMPANY"),
        status: "ACTIVE",
        email: optional(record.email),
        phone: optional(record.phone),
        city: optional(record.city),
        address: optional(record.address),
        businessId: optional(record.businessId),
        ...customerCard(record),
      };
      db.customers.unshift(customer);
      return customer;
    }
  }

  const contactsMatch = path.match(/^\/customers\/(\d+)\/contacts(?:\/(\d+))?$/);
  if (contactsMatch) {
    const customerId = Number(contactsMatch[1]);
    must(db.customers.find((item) => item.id === customerId), "Asiakasta ei löydy");
    db.customerContacts ??= [];
    if (method === "GET" && !contactsMatch[2]) return db.customerContacts.filter((c) => c.customerId === customerId).sort((a, b) => a.name.localeCompare(b.name, "fi"));
    if (method === "POST" && !contactsMatch[2]) {
      const name = optional(record.name);
      if (!name) throw new DemoError("Anna yhteyshenkilön nimi.");
      const email = optional(record.email);
      if (email && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) throw new DemoError("Sähköposti ei kelpaa.");
      const contact = { id: nextId(db), customerId, name, role: optional(record.role), phone: optional(record.phone), email };
      db.customerContacts.push(contact);
      return contact;
    }
    if (method === "DELETE" && contactsMatch[2]) {
      if (!demoActsForOthers()) throw new DemoError("Yhteyshenkilön poistaa toimisto.", 403);
      db.customerContacts = db.customerContacts.filter((c) => !(c.id === Number(contactsMatch[2]) && c.customerId === customerId));
      return undefined;
    }
  }

  const customerMatch = path.match(/^\/customers\/(\d+)$/);
  if (customerMatch) {
    const customer = must(db.customers.find((item) => item.id === Number(customerMatch[1])), "Asiakasta ei löydy");
    if (method === "GET") return customer;
    if (method === "PUT") return Object.assign(customer, cleanCustomer(record));
  }

  if (path === "/quotes" && method === "GET") return db.quotes;

  const optionsMatch = path.match(/^\/quotes\/(\d+)\/options(?:\/(\d+))?$/);
  if (optionsMatch) {
    // Lisävalinnat: same rules as the backend's QuoteOptions (fixed once the customer has answered).
    const quote = must(db.quotes.find((item) => item.id === Number(optionsMatch[1])), "Tarjousta ei löydy");
    const all = quoteOptionsOf(db);
    const list = () => all.filter((o) => o.quoteId === quote.id).sort((a, b) => a.position - b.position || a.id - b.id);
    if (method === "GET") return list().map(optionView);
    if (quote.respondedAt || quote.status === "ACCEPTED" || quote.status === "REJECTED") throw new DemoError("Asiakas on jo vastannut tarjoukseen, joten lisävalintoja ei voi muuttaa", 409);
    const validate = () => {
      const title = text(record.title, "");
      if (!title) throw new DemoError("Kirjoita lisävalinnan nimi");
      const amount = Number(record.amount);
      if (!Number.isFinite(amount) || amount < 0) throw new DemoError("Hinnan on oltava 0 tai enemmän");
      return { title: title.slice(0, 160), description: optional(record.description), amount: money(amount) };
    };
    if (!optionsMatch[2] && method === "POST") {
      if (list().length >= 20) throw new DemoError("Tarjouksessa voi olla enintään 20 lisävalintaa");
      const created = { id: nextId(db), quoteId: quote.id, selected: false, position: list().length, ...validate() };
      all.push(created);
      return optionView(created);
    }
    const option = must(list().find((o) => o.id === Number(optionsMatch[2])), "Lisävalintaa ei löydy");
    if (method === "PUT") return optionView(Object.assign(option, validate()));
    if (method === "DELETE") {
      (db as DemoDb & { quoteOptions: DemoQuoteOption[] }).quoteOptions = all.filter((o) => o.id !== option.id);
      return undefined;
    }
  }

  const followUp = path.match(/^\/quotes\/(\d+)\/follow-up$/);
  if (followUp && method === "POST") {
    const quote = must(db.quotes.find((item) => item.id === Number(followUp[1])), "Tarjousta ei löydy");
    if (quote.status !== "SENT" || !quote.shareToken) throw new DemoError("Muistutuksen voi lähettää vain lähetetystä tarjouksesta, johon ei ole vastattu", 409);
    const customer = db.customers.find((item) => item.id === quote.customerId);
    if (!customer?.email) throw new DemoError("Asiakkaalla ei ole sähköpostiosoitetta");
    quote.followUpsSent = (quote.followUpsSent ?? 0) + 1;
    quote.lastFollowUpAt = new Date().toISOString();
    return quote;
  }

  const portal = path.match(/^\/portal\/([^/]+)$/);
  if (portal && method === "GET") return portalView(db, decodeURIComponent(portal[1]));
  const portalReply = path.match(/^\/portal\/([^/]+)\/respond$/);
  if (portalReply && method === "POST") {
    const quote = must(db.quotes.find((item) => item.shareToken === decodeURIComponent(portalReply[1])), "Asiakaslinkki ei ole voimassa");
    if (quote.respondedAt || quote.status === "ACCEPTED" || quote.status === "REJECTED") throw new DemoError("Tarjoukseen on jo vastattu", 409);
    const decision = text(record.decision, "");
    if (decision !== "ACCEPTED" && decision !== "REJECTED") throw new DemoError("Valitse hyväksyntä tai hylkäys");
    if (!text(record.name, "")) throw new DemoError("Nimi puuttuu");
    quote.status = decision;
    quote.responseName = text(record.name, "");
    quote.responseComment = optional(record.comment);
    quote.respondedAt = new Date().toISOString();
    if (decision === "ACCEPTED") {
      const ids = Array.isArray(record.options) ? (record.options as unknown[]).map(Number) : [];
      for (const option of quoteOptionsOf(db)) if (option.quoteId === quote.id) option.selected = ids.includes(option.id);
    }
    return portalView(db, quote.shareToken || "");
  }

  const share = path.match(/^\/quotes\/(\d+)\/share$/);
  if (share && method === "POST") {
    const quote = must(db.quotes.find((item) => item.id === Number(share[1])), "Tarjousta ei löydy");
    if (!quote.shareToken) quote.shareToken = `q${Date.now().toString(36)}${Math.random().toString(36).slice(2, 8)}`;
    if (quote.status === "DRAFT") quote.status = "SENT";
    if (!quote.sentAt) quote.sentAt = new Date().toISOString();
    return quote;
  }

  if (path === "/quotes/calculate" && method === "POST") {
    // Same rules as the backend's QuoteCalculationService.
    const title = text(record.title, "");
    if (!title) throw new DemoError("Kirjoita työn kuvaus");
    const hours = Number(record.laborHours ?? 0);
    if (!Number.isFinite(hours) || hours < 0) throw new DemoError("Työtunnit eivät voi olla negatiiviset");
    let labour = 0;
    if (hours > 0) {
      const workType = record.workTypeId
        ? must(db.workTypes.find((item) => item.id === Number(record.workTypeId)), "Työlajia ei löydy")
        : must(db.workTypes[0], "Lisää työlaji asetuksiin ennen tarjousta");
      labour = hours * workType.hourlyRate;
    }
    const lines = Array.isArray(record.lines) ? (record.lines as { materialId?: unknown; quantity?: unknown }[]) : [];
    let material = 0;
    for (const line of lines) {
      if (!line.materialId) continue;
      const item = must(db.materials.find((entry) => entry.id === Number(line.materialId)), "Materiaalia ei löydy");
      const quantity = line.quantity === undefined || line.quantity === null ? 1 : Number(line.quantity);
      if (!(quantity > 0)) throw new DemoError("Materiaalin määrän on oltava yli 0");
      material += quantity * item.salesPrice;
    }
    if (labour === 0 && material === 0) throw new DemoError("Lisää tarjoukseen työtunteja tai materiaaleja");
    const margin = Number(record.marginPercent ?? 0);
    if (margin < 0) throw new DemoError("Kate ei voi olla negatiivinen");
    const totals = quoteTotals(labour, material, margin);
    let customer = record.customerId ? db.customers.find((item) => item.id === Number(record.customerId)) : undefined;
    if (record.customerId && !customer) throw new DemoError("Asiakasta ei löydy");
    if (!customer) {
      const clientName = text(record.clientName, "");
      if (!clientName) throw new DemoError("Valitse tai kirjoita asiakas");
      customer = db.customers.find((item) => item.name.toLowerCase() === clientName.toLowerCase());
      if (!customer) {
        customer = { id: nextId(db), name: clientName, type: "COMPANY", status: "ACTIVE", email: null, phone: null, city: null, address: null, businessId: null };
        db.customers.unshift(customer);
      }
    }
    const used = db.quotes.map((item) => Number(item.quoteNumber.replace(/^TAR-/, "").replace(/\D/g, "")) || 0)
      .filter((value) => value < 1e9);
    const quote: Quote = {
      id: nextId(db),
      quoteNumber: `TAR-${Math.max(1000, ...used) + 1}`,
      title,
      status: "DRAFT",
      customerId: customer.id,
      customerName: customer.name,
      customerType: customer.type,
      labourAmount: totals.labourAmount,
      materialAmount: totals.materialAmount,
      subtotal: totals.subtotal,
      vat: totals.vat,
      totalAmount: totals.totalAmount,
      marginPercent: totals.marginPercent,
      validityDate: addDays(todayIso(), 30),
      paymentTerms: companyOf(db).paymentTerms,
      convertedProjectId: null,
      shareToken: null,
      responseName: null,
      responseComment: null,
      respondedAt: null,
      createdAt: new Date().toISOString(),
    };
    db.quotes.unshift(quote);
    return quote;
  }

  // Quote pipeline (QuotePipelineController on the server).
  if (path === "/quotes/requests" && method === "POST") {
    const title = text(record.title, "");
    if (!title) throw new DemoError("Kirjoita, mitä asiakas pyytää");
    const clientName = text(record.clientName, "");
    let customer = record.customerId ? db.customers.find((item) => item.id === Number(record.customerId)) : db.customers.find((item) => item.name.toLowerCase() === clientName.toLowerCase());
    if (!customer) {
      if (!clientName) throw new DemoError("Valitse tai kirjoita asiakas");
      customer = { id: nextId(db), name: clientName, type: "COMPANY", status: "ACTIVE", email: null, phone: null, city: null, address: null, businessId: null };
      db.customers.unshift(customer);
    }
    const used = db.quotes.map((item) => Number(item.quoteNumber.replace(/^TAR-/, "").replace(/\D/g, "")) || 0).filter((value) => value < 1e9);
    const owner = record.ownerId ? TECHNICIANS.find((item) => item.id === Number(record.ownerId)) : undefined;
    const quote: Quote = {
      id: nextId(db), quoteNumber: `TAR-${Math.max(1000, ...used) + 1}`, title, status: "REQUEST", customerId: customer.id, customerName: customer.name,
      customerType: customer.type, labourAmount: 0, materialAmount: 0, subtotal: 0, vat: 0, totalAmount: 0, marginPercent: 0,
      validityDate: addDays(todayIso(), 30), paymentTerms: companyOf(db).paymentTerms, convertedProjectId: null, shareToken: null,
      responseName: null, responseComment: null, respondedAt: null, ownerId: owner?.id ?? null, ownerName: owner?.name ?? null,
      followUpDate: text(record.followUpDate, "") || null, source: text(record.source, "") || null,
      requestDescription: text(record.description, "") || null, lostReason: null, decidedAt: null, createdAt: new Date().toISOString(),
    };
    db.quotes.unshift(quote);
    return quote;
  }

  const price = path.match(/^\/quotes\/(\d+)\/price$/);
  if (price && method === "POST") {
    const existing = must(db.quotes.find((item) => item.id === Number(price[1])), "Tarjouspyyntöä ei löydy");
    if (existing.status !== "REQUEST") throw new DemoError("Tarjous on jo hinnoiteltu");
    const priced = route(db, "POST", "/quotes/calculate", body, query) as Quote;
    db.quotes = db.quotes.filter((item) => item.id !== priced.id);
    Object.assign(existing, { ...priced, id: existing.id, quoteNumber: existing.quoteNumber, ownerId: existing.ownerId, ownerName: existing.ownerName,
      followUpDate: existing.followUpDate, source: existing.source, requestDescription: existing.requestDescription, createdAt: existing.createdAt, status: "DRAFT" });
    return existing;
  }

  const pipeline = path.match(/^\/quotes\/(\d+)\/pipeline$/);
  if (pipeline && method === "PUT") {
    const quote = must(db.quotes.find((item) => item.id === Number(pipeline[1])), "Tarjousta ei löydy");
    const status = text(record.status, "");
    if (status) {
      if (!["DRAFT", "SENT", "ACCEPTED", "REJECTED", "ARCHIVED"].includes(status)) throw new DemoError("Tuntematon vaihe");
      if (quote.status === "REQUEST" && status !== "REJECTED" && status !== "ARCHIVED") throw new DemoError("Hinnoittele tarjouspyyntö ensin");
      if (status === "REJECTED") {
        const reason = text(record.lostReason, "");
        if (!reason) throw new DemoError("Kirjoita, miksi tarjous hävittiin");
        quote.lostReason = reason;
      }
      if (status === "ACCEPTED" || status === "REJECTED") quote.decidedAt = new Date().toISOString();
      if (status !== "REJECTED" && status !== "ARCHIVED") quote.lostReason = null;
      quote.status = status;
    }
    if (record.ownerId !== undefined && record.ownerId !== null) {
      const owner = TECHNICIANS.find((item) => item.id === Number(record.ownerId));
      quote.ownerId = owner?.id ?? null;
      quote.ownerName = owner?.name ?? null;
    }
    if (record.clearFollowUp) quote.followUpDate = null;
    else if (record.followUpDate) quote.followUpDate = String(record.followUpDate);
    return quote;
  }

  if (path === "/quotes/export.csv" && method === "GET") {
    const status = query.get("status");
    const names: Record<string, string> = { REQUEST: "Tarjouspyyntö", DRAFT: "Luonnos", SENT: "Tarjottu", ACCEPTED: "Voitettu", REJECTED: "Hävitty", ARCHIVED: "Arkisto" };
    const cell = (value: unknown) => { let textValue = String(value ?? "").replace(/[\r\n]+/g, " "); if (/^[=+\-@]/.test(textValue)) textValue = `'${textValue}`; return /[;"]/.test(textValue) ? `"${textValue.replace(/"/g, '""')}"` : textValue; };
    const lines = ["Numero;Otsikko;Asiakas;Vaihe;Vastuuhenkilö;Lähde;Arvo alv 0;Yhteensä;Seuraava yhteydenotto;Häviön syy"];
    for (const quote of db.quotes.filter((item) => !status || item.status === status)) {
      lines.push([quote.quoteNumber, quote.title, quote.customerName, names[quote.status] ?? quote.status, quote.ownerName, quote.source,
        quote.subtotal.toFixed(2).replace(".", ","), quote.totalAmount.toFixed(2).replace(".", ","), quote.followUpDate, quote.lostReason].map(cell).join(";"));
    }
    return { dataUrl: `data:text/csv;charset=utf-8,${encodeURIComponent(`\uFEFF${lines.join("\r\n")}`)}` };
  }

  const accept = path.match(/^\/quotes\/(\d+)\/accept$/);
  if (accept && method === "POST") {
    const quote = must(db.quotes.find((item) => item.id === Number(accept[1])), "Tarjousta ei löydy");
    quote.status = "ACCEPTED";
    return quote;
  }

  const convert = path.match(/^\/quotes\/(\d+)\/convert-to-project$/);
  if (convert && method === "POST") {
    const quote = must(db.quotes.find((item) => item.id === Number(convert[1])), "Tarjousta ei löydy");
    if (quote.status !== "ACCEPTED") throw new DemoError("Vain hyväksytty tarjous voidaan siirtää työksi");
    if (quote.convertedProjectId) {
      return must(db.projects.find((item) => item.id === quote.convertedProjectId), "Työtä ei löydy");
    }
      const project: Project = {
        ...blankVisit(),
        id: nextId(db),
        code: `TY-${2400 + db.projects.length + 1}`,
        name: text(record.name, quote.title),
        clientName: quote.customerName ?? "Asiakas",
        customerId: quote.customerId,
        status: "PLANNING",
        budget: money(quote.totalAmount + quoteOptionsOf(db).filter((o) => o.quoteId === quote.id && o.selected).reduce((sum, o) => sum + withVat(o.amount), 0)),
        progressPercent: 0,
        siteAddress: null,
        description: `Luotu tarjouksesta ${quote.quoteNumber}`,
        startDate: todayIso(),
        endDate: addDays(todayIso(), 30),
      };
    db.projects.unshift(project);
    quote.convertedProjectId = project.id;
    return project;
  }

  const quoteId = path.match(/^\/quotes\/(\d+)$/);
  if (quoteId) {
    const quote = must(db.quotes.find((item) => item.id === Number(quoteId[1])), "Tarjousta ei löydy");
    if (method === "GET") return quote;
    if (method === "PUT") {
      if (typeof record.title === "string") quote.title = record.title;
      if (typeof record.status === "string") quote.status = record.status;
      if (typeof record.validityDate === "string") quote.validityDate = record.validityDate;
      if (typeof record.paymentTerms === "string") quote.paymentTerms = record.paymentTerms;
      return quote;
    }
  }

  if (path === "/projects") {
    if (method === "GET") {
      // Statuses the company hides from field workers (Asetukset > Työt).
      const hidden = demoActsForOthers() ? [] : demoSettings(db).jobs.hiddenFromTechnicians;
      // Käyttöoikeudet: a field worker may see only the jobs scheduled for them.
      const me = TECHNICIANS.find((tech) => tech.name === demoSession().name)?.id ?? null;
      const onlyMine = demoSession().role === "TECHNICIAN" && !(demoSettings(db).permissions?.techSeeAllJobs ?? true);
      return db.projects.filter((p) => !hidden.includes(p.status) && (!onlyMine || p.technicianId === me));
    }
    if (method === "POST") {
      if (demoSession().role === "TECHNICIAN" && !(demoSettings(db).permissions?.techCreateJobs ?? true)) throw new DemoError("Uudet työt luo toimisto.", 403);
      const customer = db.customers.find((item) => item.name === record.clientName);
      const project: Project = {
        ...blankVisit(),
        id: nextId(db),
        code: `TY-${2400 + db.projects.length + 1}`,
        name: text(record.name, "Uusi työ"),
        clientName: text(record.clientName, "Asiakas"),
        customerId: customer?.id ?? null,
        status: text(record.status, "PLANNING"),
        budget: number(record.budget),
        progressPercent: 0,
        siteAddress: optional(record.siteAddress),
        description: optional(record.description),
        startDate: todayIso(),
        endDate: addDays(todayIso(), 30),
        division: optional(record.division),
        category: optional(record.category),
      };
      db.projects.unshift(project);
      return project;
    }
  }

  const budgetList = path.match(/^\/projects\/(\d+)\/budget-lines$/);
  if (budgetList) {
    const projectId = Number(budgetList[1]);
    must(db.projects.find((item) => item.id === projectId), "Työtä ei löydy");
    if (method === "GET") return budgetLinesOf(db, projectId).map(({ id, code, name, costType }) => ({ id, code, name, costType }));
    if (method === "POST") {
      const line: BudgetLine = { id: nextId(db), projectId, code: "", name: "", costType: "OTHER", budgetAmount: 0, budgetHours: null };
      applyBudgetLine(line, record);
      db.budgetLines = [...(db.budgetLines ?? []), line];
      return line;
    }
  }

  const budgetLine = path.match(/^\/projects\/(\d+)\/budget-lines\/(\d+)$/);
  if (budgetLine) {
    const line = lineOrNull(db, Number(budgetLine[1]), budgetLine[2]);
    if (!line) throw new DemoError("Budjettiriviä ei löydy tältä työltä");
    if (method === "PUT") {
      applyBudgetLine(line, record);
      return line;
    }
    if (method === "DELETE") {
      const used = db.timesheets.some((item) => item.budgetLineId === line.id) || db.jobMaterials.some((item) => item.budgetLineId === line.id)
        || (db.purchaseInvoices ?? []).some((invoice) => invoice.allocations.some((item) => item.budgetLineId === line.id));
      if (used) throw new DemoError("Riville on kirjattu kustannuksia. Siirrä ne ensin toiselle riville.", 409);
      db.budgetLines = (db.budgetLines ?? []).filter((item) => item.id !== line.id);
      return undefined;
    }
  }

  const report = path.match(/^\/projects\/(\d+)\/cost-report$/);
  if (report && method === "GET") {
    const projectId = Number(report[1]);
    must(db.projects.find((item) => item.id === projectId), "Työtä ei löydy");
    return costReport(db, projectId);
  }

  const projectPurchases = path.match(/^\/projects\/(\d+)\/purchases$/);
  if (projectPurchases && method === "GET") {
    const projectId = Number(projectPurchases[1]);
    must(db.projects.find((item) => item.id === projectId), "Työtä ei löydy");
    return purchaseLines(db, projectId);
  }

  if (path === "/purchase-invoices") {
    if (method === "GET") {
      return [...(db.purchaseInvoices ?? [])]
        .sort((a, b) => b.invoiceDate.localeCompare(a.invoiceDate) || b.id - a.id)
        .map((invoice) => purchaseView(db, invoice));
    }
    if (method === "POST") {
      const invoice = { id: nextId(db), allocations: [] } as unknown as PurchaseInvoice;
      applyPurchase(db, invoice, record);
      db.purchaseInvoices = [...(db.purchaseInvoices ?? []), invoice];
      return purchaseView(db, invoice);
    }
  }

  const payment = path.match(/^\/purchase-invoices\/(\d+)\/(approve|reopen)$/);
  if (payment && method === "POST") {
    const invoice = must((db.purchaseInvoices ?? []).find((item) => item.id === Number(payment[1])), "Ostolaskua ei löydy");
    if (payment[2] === "approve") {
      if (invoice.paymentStatus === "PAID") throw new DemoError("Lasku on jo maksettu.", 409);
      if (!invoice.supplierIban) throw new DemoError("Lisää toimittajan tilinumero (IBAN) ennen hyväksyntää.");
      invoice.paymentStatus = "APPROVED";
      invoice.approvedByName = demoSession().name || null;
    } else {
      invoice.paymentStatus = "OPEN";
      invoice.approvedByName = null;
      invoice.paidOn = null;
    }
    return null;
  }
  if (path === "/purchase-invoices/payment-file" && method === "POST") {
    const ids = Array.isArray(record.invoiceIds) ? (record.invoiceIds as unknown[]).map(Number) : [];
    if (ids.length === 0) throw new DemoError("Valitse maksettavat laskut.");
    const company = companyOf(db);
    if (!company.iban) throw new DemoError("Lisää yrityksen tilinumero asetuksiin (Yrityksen tiedot).", 409);
    const chosen = ids.map((id) => must((db.purchaseInvoices ?? []).find((item) => item.id === id), "Ostolaskua ei löydy"));
    for (const invoice of chosen) if (invoice.paymentStatus !== "APPROVED") throw new DemoError(`Lasku ${invoice.invoiceNumber} ei ole hyväksytty maksuun.`, 409);
    const today = todayIso();
    const date = typeof record.paymentDate === "string" && record.paymentDate >= today ? record.paymentDate : today;
    const xml = pain001(`KENTTA-DEMO-${Date.now()}`, { name: company.name, iban: company.iban.replace(/\s/g, ""), bic: company.bic ?? null }, date,
      chosen.map((invoice) => ({ invoiceNumber: invoice.invoiceNumber, supplierName: invoice.supplierName, iban: invoice.supplierIban!, bic: invoice.supplierBic ?? null,
        reference: invoice.paymentReference ?? null, amount: invoice.netAmount + invoice.vatAmount })), new Date().toISOString().slice(0, 19));
    for (const invoice of chosen) { invoice.paymentStatus = "PAID"; invoice.paidOn = date; }
    return { fileName: `maksut-${date}.xml`, xml, count: chosen.length, total: chosen.reduce((sum, invoice) => sum + invoice.netAmount + invoice.vatAmount, 0) };
  }

  const purchase = path.match(/^\/purchase-invoices\/(\d+)(?:\/allocations(?:\/(\d+))?)?$/);
  if (purchase) {
    const invoice = must((db.purchaseInvoices ?? []).find((item) => item.id === Number(purchase[1])), "Ostolaskua ei löydy");
    const onAllocations = path.includes("/allocations");
    if (!onAllocations && method === "GET") return purchaseView(db, invoice);
    if (!onAllocations && method === "PUT") {
      const before = { ...invoice };
      applyPurchase(db, invoice, record);
      const allocated = invoice.allocations.reduce((sum, item) => sum + item.amount, 0);
      if (allocated > invoice.netAmount) {
        Object.assign(invoice, before);
        throw new DemoError(`Laskulle on kohdistettu ${allocated.toFixed(2).replace(".", ",")} €. Poista kohdistuksia ennen kuin pienennät summaa.`);
      }
      return purchaseView(db, invoice);
    }
    if (!onAllocations && method === "DELETE") {
      db.purchaseInvoices = (db.purchaseInvoices ?? []).filter((item) => item.id !== invoice.id);
      return undefined;
    }
    if (onAllocations && !purchase[2] && method === "POST") {
      const projectId = Number(record.projectId);
      if (!record.projectId) throw new DemoError("Valitse työ");
      must(db.projects.find((item) => item.id === projectId), "Työtä ei löydy");
      const line = lineOrNull(db, projectId, record.budgetLineId);
      const amount = Number(record.amount);
      if (!Number.isFinite(amount) || amount <= 0) throw new DemoError("Kohdistettavan summan on oltava yli 0 €");
      const remaining = money(invoice.netAmount - invoice.allocations.reduce((sum, item) => sum + item.amount, 0));
      if (money(amount) > remaining) {
        throw new DemoError(`Kohdistus ylittää laskun summan. Kohdistamatta on ${remaining.toFixed(2).replace(".", ",")} €.`);
      }
      const markup = Number(record.markupPercent ?? 0);
      if (markup < 0 || markup > 500) throw new DemoError("Katteen on oltava 0–500 %");
      invoice.allocations.push({
        id: nextId(db), projectId, budgetLineId: line?.id ?? null, amount: money(amount),
        billable: record.billable === true, markupPercent: markup, invoiceId: null,
        description: typeof record.description === "string" && record.description.trim() ? record.description.trim() : null,
        projectCode: "", projectName: "", budgetLineCode: null, budgetLineName: null,
      });
      return purchaseView(db, invoice);
    }
    if (onAllocations && purchase[2] && method === "PATCH") {
      const allocation = must(invoice.allocations.find((item) => item.id === Number(purchase[2])), "Kohdistusta ei löydy");
      if (allocation.invoiceId) throw new DemoError("Rivi on jo laskutettu asiakkaalta", 409);
      const markup = Number(record.markupPercent ?? 0);
      if (markup < 0 || markup > 500) throw new DemoError("Katteen on oltava 0–500 %");
      allocation.billable = record.billable === true;
      allocation.markupPercent = markup;
      return purchaseView(db, invoice);
    }
    if (onAllocations && purchase[2] && method === "DELETE") {
      const target = invoice.allocations.find((item) => item.id === Number(purchase[2]));
      if (target?.invoiceId) throw new DemoError("Rivi on jo laskutettu asiakkaalta", 409);
      const before = invoice.allocations.length;
      invoice.allocations = invoice.allocations.filter((item) => item.id !== Number(purchase[2]));
      if (invoice.allocations.length === before) throw new DemoError("Kohdistusta ei löydy");
      return purchaseView(db, invoice);
    }
  }

  const rebook = path.match(/^\/projects\/(\d+)\/(timesheets|materials)\/(\d+)\/budget-line$/);
  if (rebook && method === "PUT") {
    const projectId = Number(rebook[1]);
    const line = lineOrNull(db, projectId, record.budgetLineId);
    const list: { id: number; projectId: number; budgetLineId?: number | null; budgetLineCode?: string | null }[] =
      rebook[2] === "timesheets" ? db.timesheets : db.jobMaterials;
    const target = must(list.find((item) => item.id === Number(rebook[3]) && item.projectId === projectId), "Kirjausta ei löydy");
    target.budgetLineId = line?.id ?? null;
    target.budgetLineCode = line?.code ?? null;
    return undefined;
  }

  const projectMaterials = path.match(/^\/projects\/(\d+)\/materials$/);
  if (projectMaterials) {
    const projectId = Number(projectMaterials[1]);
    must(db.projects.find((item) => item.id === projectId), "Työtä ei löydy");
    if (method === "GET") return db.jobMaterials.filter((item) => item.projectId === projectId);
    if (method === "POST") {
      const material = must(db.materials.find((item) => item.id === Number(record.materialId)), "Materiaalia ei löydy");
      const budget = lineOrNull(db, projectId, record.budgetLineId);
      const line: JobMaterial = {
        id: nextId(db),
        projectId,
        materialId: material.id,
        name: material.name,
        sku: material.sku,
        quantity: number(record.quantity) || 1,
        unitPrice: demoPrice(db, db.projects.find((p) => p.id === projectId)?.customerId ?? null, material).price,
        unitCost: material.purchasePrice,
        budgetLineId: budget?.id ?? null,
        budgetLineCode: budget?.code ?? null,
      };
      db.jobMaterials.unshift(line);
      material.stockQuantity = money(material.stockQuantity - line.quantity);
      demoStock(db);
      const locationId = record.locationId ? Number(record.locationId) : null;
      if (locationId) addAt(db, material.id, locationId, -line.quantity);
      stockLog(db, material.id, locationId, -line.quantity, "OUT", projectId, null);
      return line;
    }
  }

  const projectInvoice = path.match(/^\/projects\/(\d+)\/invoices$/);
  if (projectInvoice && method === "POST") {
    const project = must(db.projects.find((item) => item.id === Number(projectInvoice[1])), "Työtä ei löydy");
    // Same rule as the backend: only what has not been invoiced yet.
    const pending = pendingFor(db, project);
    if (pending.lines.length === 0) {
      throw new DemoError(project.billingMode === "FIXED_PRICE"
        ? "Urakalla ei ole laskutettavia lisätöitä tai ostoja. Laskuta urakka maksuerinä."
        : "Työllä ei ole laskuttamattomia tunteja tai materiaaleja", 409);
    }
    const invoice = buildInvoice(db, project, pending.lines);
    db.invoices.unshift(invoice);
    pending.hours.forEach((entry) => { entry.invoiceId = invoice.id; });
    pending.materials.forEach((line) => { line.invoiceId = invoice.id; });
    pending.purchases.forEach(({ allocation }) => { allocation.invoiceId = invoice.id; });
    pending.extras.forEach((work) => { work.invoiceNumber = invoice.number; });
    return invoice;
  }

  const billing = path.match(/^\/projects\/(\d+)\/billing$/);
  if (billing) {
    const project = must(db.projects.find((item) => item.id === Number(billing[1])), "Työtä ei löydy");
    if (method === "GET") return billingOf(db, project);
    if (method === "PUT") {
      const mode = record.mode as BillingMode;
      if (mode !== "TIME_AND_MATERIAL" && mode !== "FIXED_PRICE") throw new DemoError("Valitse laskutustapa");
      const share = record.workSharePercent === null || record.workSharePercent === undefined || record.workSharePercent === "" ? null : Number(record.workSharePercent);
      if (share !== null && (share < 0 || share > 100)) throw new DemoError("Työn osuuden on oltava 0–100 %");
      if (mode === "TIME_AND_MATERIAL" && (db.instalments ?? []).some((item) => item.projectId === project.id && item.invoiceId)) {
        throw new DemoError("Urakan maksueriä on jo laskutettu, joten laskutustapaa ei voi vaihtaa", 409);
      }
      project.billingMode = mode;
      project.workSharePercent = share;
      return { mode };
    }
  }

  const instalment = path.match(/^\/projects\/(\d+)\/instalments(?:\/(\d+))?(\/invoice)?$/);
  if (instalment) {
    const project = must(db.projects.find((item) => item.id === Number(instalment[1])), "Työtä ei löydy");
    const list = () => (db.instalments ?? []).filter((item) => item.projectId === project.id).sort((a, b) => a.position - b.position);
    const validate = () => {
      const name = text(record.name, "");
      const amount = Number(record.amount);
      if (!name) throw new DemoError("Kirjoita maksuerän nimi");
      if (!(amount > 0)) throw new DemoError("Maksuerän summan on oltava yli 0 €");
      return { name, amount: money(amount), plannedDate: optional(record.plannedDate) };
    };
    if (!instalment[2] && method === "POST") {
      if (project.billingMode !== "FIXED_PRICE") throw new DemoError("Maksuerätaulukko kuuluu urakkaan. Vaihda työn laskutustavaksi urakka.", 409);
      const created = { id: nextId(db), projectId: project.id, position: list().length + 1, invoiceId: null, invoiceNumber: null, ...validate() };
      db.instalments = [...(db.instalments ?? []), created];
      return created;
    }
    const item = must(list().find((entry) => entry.id === Number(instalment[2])), "Maksuerää ei löydy");
    if (instalment[3] && method === "POST") {
      if (item.invoiceId) throw new DemoError(`Maksuerä on jo laskutettu laskulla ${item.invoiceNumber}`, 409);
      const all = list();
      const share = (project.workSharePercent ?? 0) / 100;
      const invoice = buildInvoice(db, project, [lineOf("INSTALMENT", `Maksuerä ${all.indexOf(item) + 1}/${all.length}: ${item.name}`, 1, "erä", item.amount, item.amount * share)]);
      db.invoices.unshift(invoice);
      item.invoiceId = invoice.id;
      item.invoiceNumber = invoice.number;
      return invoice;
    }
    if (item.invoiceId) throw new DemoError("Laskutettua maksuerää ei voi muuttaa tai poistaa", 409);
    if (method === "PUT") return Object.assign(item, validate());
    if (method === "DELETE") {
      db.instalments = (db.instalments ?? []).filter((entry) => entry.id !== item.id);
      list().forEach((entry, index) => { entry.position = index + 1; });
      return undefined;
    }
  }

  const extra = path.match(/^\/projects\/(\d+)\/extra-works(?:\/(\d+))?(\/share|\/decision)?$/);
  if (extra) {
    const project = must(db.projects.find((item) => item.id === Number(extra[1])), "Työtä ei löydy");
    const list = () => (db.extraWorks ?? []).filter((item) => item.projectId === project.id);
    const validate = () => {
      const title = text(record.title, "");
      if (!title) throw new DemoError("Kirjoita lisätyön otsikko");
      const amount = record.amount === null || record.amount === undefined || record.amount === "" ? null : Number(record.amount);
      if (amount !== null && !(amount > 0)) throw new DemoError("Lisätyön hinnan on oltava yli 0 €");
      const share = record.workSharePercent === undefined || record.workSharePercent === null ? 100 : Number(record.workSharePercent);
      if (share < 0 || share > 100) throw new DemoError("Työn osuuden on oltava 0–100 %");
      return { title, description: optional(record.description), amount: amount === null ? null : money(amount), workSharePercent: share };
    };
    if (!extra[2] && method === "GET") return list().map(extraView);
    if (!extra[2] && method === "POST") {
      const created = { id: nextId(db), projectId: project.id, status: "PENDING" as const, shared: false, decisionName: null, decidedAt: null,
        createdBy: "Demokäyttäjä", createdAt: new Date().toISOString(), invoiceNumber: null, approvalToken: null, ...validate() };
      db.extraWorks = [...(db.extraWorks ?? []), created];
      return extraView(created);
    }
    const work = must(list().find((item) => item.id === Number(extra[2])), "Lisätyötä ei löydy");
    const requireOpen = () => {
      if (work.status !== "PENDING") throw new DemoError("Lisätyöhön on jo vastattu", 409);
      if (work.amount == null) throw new DemoError("Hinnoittele lisätyö ennen kuin asiakas hyväksyy sen", 409);
    };
    if (extra[3] === "/share" && method === "POST") {
      requireOpen();
      work.approvalToken = `x${Date.now().toString(36)}${Math.random().toString(36).slice(2, 10)}`;
      return { link: `${siteBase()}/lisatyo/?t=${work.approvalToken}` };
    }
    if (extra[3] === "/decision" && method === "POST") {
      requireOpen();
      const name = text(record.name, "");
      if (!name) throw new DemoError("Kirjoita hyväksyjän nimi");
      Object.assign(work, { status: record.decision === "APPROVED" ? "APPROVED" : "REJECTED", decisionName: name, decidedAt: new Date().toISOString() });
      return extraView(work);
    }
    if (method === "PUT") {
      if (work.status !== "PENDING") throw new DemoError("Asiakas on jo vastannut lisätyöhön, joten sitä ei voi muuttaa", 409);
      Object.assign(work, validate(), { approvalToken: null });
      return extraView(work);
    }
    if (method === "DELETE") {
      if (work.invoiceNumber) throw new DemoError("Laskutettua lisätyötä ei voi poistaa", 409);
      db.extraWorks = (db.extraWorks ?? []).filter((item) => item.id !== work.id);
      return undefined;
    }
  }

  const extraPortal = path.match(/^\/portal\/extra-work\/([^/]+)(\/respond)?$/);
  if (extraPortal) {
    const work = must((db.extraWorks ?? []).find((item) => item.approvalToken && item.approvalToken === decodeURIComponent(extraPortal[1])), "Linkki ei ole voimassa");
    const project = must(db.projects.find((item) => item.id === work.projectId), "Työtä ei löydy");
    if (extraPortal[2] && method === "POST") {
      if (work.status !== "PENDING") throw new DemoError("Lisätyöhön on jo vastattu", 409);
      const name = text(record.name, "");
      if (!name) throw new DemoError("Kirjoita hyväksyjän nimi");
      Object.assign(work, { status: record.decision === "ACCEPTED" || record.decision === "APPROVED" ? "APPROVED" : "REJECTED", decisionName: name, decidedAt: new Date().toISOString() });
    }
    const amount = work.amount ?? 0;
    const vat = money(amount * 0.255);
    return { title: work.title, description: work.description, amount, vat, total: money(amount + vat), status: work.status,
      decisionName: work.decisionName, projectName: project.name, siteAddress: project.siteAddress, seller: companyOf(db) };
  }


  const profitability = path.match(/^\/projects\/(\d+)\/profitability$/);
  if (profitability && method === "GET") {
    const project = must(db.projects.find((item) => item.id === Number(profitability[1])), "Työtä ei löydy");
    const entries = db.timesheets.filter((item) => item.projectId === project.id);
    const actualHours = money(entries.reduce((sum, entry) => sum + entry.totalHours, 0));
    const laborRevenue = money(entries.reduce((sum, entry) => sum + entry.totalHours * (db.workTypes.find((item) => item.id === entry.workTypeId)?.hourlyRate ?? 0), 0));
    const laborCost = money(entries.reduce((sum, entry) => sum + entry.totalHours * (db.workTypes.find((item) => item.id === entry.workTypeId)?.costRate ?? 0), 0));
    return {
      projectId: project.id,
      budget: project.budget,
      actualHours,
      laborRevenue,
      laborCost,
      grossProfit: money(laborRevenue - laborCost),
      remainingBudget: money(project.budget - laborCost),
    };
  }

  if (path === "/technicians" && method === "GET") return TECHNICIANS;

  if (path === "/timesheets" && method === "GET") {
    const from = query.get("from") ?? "";
    const to = query.get("to") ?? "";
    if (!from || !to) throw new DemoError("Anna aikaväli");
    if (to < from) throw new DemoError("Aikavälin loppu on ennen alkua");
    const person = query.get("userId") ? Number(query.get("userId")) : null;
    const nameOf = (id: number) => TECHNICIANS.find((tech) => tech.id === id)?.name ?? DEMO_USERS.find((user) => user.userId === id)?.name ?? "Käyttäjä";
    return db.timesheets
      .filter((entry) => entry.workDate >= from && entry.workDate <= to && (person === null || (entry.userId ?? 1) === person))
      .sort((a, b) => a.workDate.localeCompare(b.workDate) || a.startTime.localeCompare(b.startTime))
      .map((entry): TimesheetRow => {
        const project = db.projects.find((item) => item.id === entry.projectId);
        const userId = entry.userId ?? 1;
        return {
          id: entry.id, workDate: entry.workDate, startTime: entry.startTime, endTime: entry.endTime, totalHours: entry.totalHours,
          userId, userName: nameOf(userId), projectId: entry.projectId, projectCode: project?.code ?? "", projectName: project?.name ?? "",
          workTypeName: entry.workTypeName ?? null, description: entry.description, status: entry.status,
        };
      });
  }

  if (path === "/timesheets/approve" && method === "POST") {
    const ids = Array.isArray(record.ids) ? (record.ids as unknown[]).map(Number) : [];
    let approved = 0;
    for (const entry of db.timesheets.filter((item) => ids.includes(item.id))) {
      if (entry.status === "SUBMITTED" || entry.status === "DRAFT") {
        entry.status = "APPROVED";
        approved += 1;
      }
    }
    return { approved };
  }

  if (path === "/reports/jobs" && method === "GET") {
    return db.projects.map((project): JobReport => {
      const report = costReport(db, project.id);
      const hours = report.lines.reduce((sum, line) => sum + line.actualHours, report.unbookedHours);
      return {
        projectId: project.id, code: project.code, name: project.name, clientName: project.clientName, status: project.status,
        budgetTotal: report.budgetTotal, actualTotal: report.actualTotal, invoicedNet: report.invoicedNet,
        marginToDate: report.marginToDate, usedPercent: report.usedPercent, hours: money(hours),
      };
    }).sort((a, b) => b.code.localeCompare(a.code));
  }

  const schedule = path.match(/^\/projects\/(\d+)\/schedule$/);
  if (schedule && method === "PUT") {
    const project = must(db.projects.find((item) => item.id === Number(schedule[1])), "Työtä ei löydy");
    project.technicianId = record.technicianId == null || record.technicianId === "" ? null : Number(record.technicianId);
    project.scheduledStart = optional(record.scheduledStart);
    project.scheduledEnd = optional(record.scheduledEnd);
    if (typeof record.visitStatus === "string") project.visitStatus = record.visitStatus;
    return project;
  }

  const sheet = path.match(/^\/projects\/(\d+)\/sheet$/);
  if (sheet && method === "PUT") {
    const project = must(db.projects.find((item) => item.id === Number(sheet[1])), "Työtä ei löydy");
    if ("fieldNotes" in record) project.fieldNotes = optional(record.fieldNotes);
    if (Array.isArray(record.checklist)) project.checklist = record.checklist as ChecklistItem[];
    if (Array.isArray(record.photos)) project.photos = record.photos as JobPhoto[];
    if ("signatureName" in record) project.signatureName = optional(record.signatureName);
    if ("signatureData" in record) project.signatureData = typeof record.signatureData === "string" ? record.signatureData : null;
    if ("signedAt" in record) project.signedAt = optional(record.signedAt);
    if (typeof record.visitStatus === "string") project.visitStatus = record.visitStatus;
    if (typeof record.status === "string") project.status = record.status;
    if (record.progressPercent !== undefined) project.progressPercent = number(record.progressPercent);
    return project;
  }

  const projectId = path.match(/^\/projects\/(\d+)$/);
  if (projectId) {
    const project = must(db.projects.find((item) => item.id === Number(projectId[1])), "Työtä ei löydy");
    if (method === "GET") return project;
    if (method === "PUT") {
      if (typeof record.name === "string") project.name = record.name;
      if (typeof record.clientName === "string") project.clientName = record.clientName;
      if (typeof record.status === "string") project.status = record.status;
      if (typeof record.siteAddress === "string") project.siteAddress = record.siteAddress;
      if (typeof record.description === "string") project.description = record.description;
      if (record.budget !== undefined) project.budget = number(record.budget);
      if (record.progressPercent !== undefined) project.progressPercent = number(record.progressPercent);
      if (typeof record.startDate === "string" && record.startDate) project.startDate = record.startDate;
      if (typeof record.endDate === "string" && record.endDate) project.endDate = record.endDate;
      if (typeof record.division === "string") project.division = record.division || null;
      if (typeof record.category === "string") project.category = record.category || null;
      if (record.details && typeof record.details === "object") project.details = demoProjectDetails(db, project, record.details as Record<string, unknown>);
      project.updatedAt = new Date().toISOString();
      project.updatedByName = demoSession().name || null;
      return project;
    }
  }

  if (path === "/tasks") {
    if (method === "GET") return db.tasks;
    if (method === "POST") {
      const project = db.projects.find((item) => item.id === Number(record.projectId));
      const task: Task = {
        id: nextId(db),
        title: text(record.title, "Nimeämätön tehtävä"),
        description: optional(record.description),
        status: "NOT_STARTED",
        priority: text(record.priority, "NORMAL"),
        dueDate: text(record.dueDate, todayIso()),
        projectId: project?.id ?? null,
        projectName: project?.name ?? null,
        estimatedHours: number(record.estimatedHours),
      };
      db.tasks.unshift(task);
      return task;
    }
  }

  const taskId = path.match(/^\/tasks\/(\d+)$/);
  if (taskId) {
    const task = must(db.tasks.find((item) => item.id === Number(taskId[1])), "Tehtävää ei löydy");
    if (method === "GET") return task;
    if (method === "PUT") {
      if (typeof record.title === "string") task.title = record.title;
      if (typeof record.description === "string") task.description = record.description;
      if (typeof record.status === "string") task.status = record.status;
      if (typeof record.priority === "string") task.priority = record.priority;
      if (typeof record.dueDate === "string") task.dueDate = record.dueDate;
      return task;
    }
  }

  if (path === "/materials") {
    if (method === "GET") return db.materials;
    if (method === "POST") {
      if (demoSession().role === "TECHNICIAN" && !(demoSettings(db).permissions?.techAddMaterials ?? true)) throw new DemoError("Uudet materiaalit lisää toimisto.", 403);
      const material: Material = {
        id: nextId(db),
        name: text(record.name, "Nimeämätön materiaali"),
        sku: text(record.sku, `MAT-${db.materials.length + 1}`),
        category: optional(record.category),
        supplier: optional(record.supplier) ?? "Toimittaja",
        purchasePrice: number(record.purchasePrice),
        salesPrice: number(record.salesPrice),
        vat: 25.5,
        stockQuantity: number(record.stockQuantity),
        reorderPoint: number(record.reorderPoint),
        approved: demoActsForOthers(),
        createdByName: demoUserName(),
      };
      db.materials.unshift(material);
      return material;
    }
  }

  const materialAction = path.match(/^\/materials\/(\d+)\/(approve|merge)$/);
  if (materialAction && method === "POST") {
    if (!demoActsForOthers()) throw new DemoError("Materiaalit hyväksyy toimisto.", 403);
    const material = must(db.materials.find((item) => item.id === Number(materialAction[1])), "Materiaalia ei löydy");
    if (materialAction[2] === "approve") { material.approved = true; return material; }
    const target = must(db.materials.find((item) => item.id === Number(record.intoId)), "Valitse materiaali, johon yhdistetään");
    if (target.id === material.id) throw new DemoError("Valitse toinen materiaali.");
    db.jobMaterials.forEach((row) => { if (row.materialId === material.id) { row.materialId = target.id; row.name = target.name; row.sku = target.sku; } });
    db.materials = db.materials.filter((item) => item.id !== material.id);
    return target;
  }

  const materialId = path.match(/^\/materials\/(\d+)$/);
  if (materialId) {
    const material = must(db.materials.find((item) => item.id === Number(materialId[1])), "Materiaalia ei löydy");
    if (method === "GET") return material;
    if (method === "PUT" && material.approved !== false && !demoActsForOthers()) throw new DemoError("Hyväksyttyä materiaalia muuttaa toimisto.", 403);
    if (method === "PUT") return Object.assign(material, {
      name: text(record.name, material.name),
      sku: text(record.sku, material.sku),
      category: optional(record.category) ?? material.category,
      salesPrice: record.salesPrice === undefined ? material.salesPrice : number(record.salesPrice),
      stockQuantity: record.stockQuantity === undefined ? material.stockQuantity : number(record.stockQuantity),
      reorderPoint: record.reorderPoint === undefined ? material.reorderPoint : number(record.reorderPoint),
      vat: 25.5,
    });
  }

  if (path === "/invoices" && method === "GET") return db.invoices.map((invoice) => withDelivery(db, displayInvoice(invoice)));
  const sendMatch = path.match(/^\/invoices\/(\d+)\/(send-email|mark-sent)$/);
  if (sendMatch && method === "POST") {
    const invoice = must(db.invoices.find((item) => item.id === Number(sendMatch[1])), "Laskua ei löydy");
    if (invoice.status === "DRAFT") throw new DemoError("Viimeistele luonnos ennen lähettämistä.", 409);
    if (sendMatch[2] === "send-email") {
      if (!withDelivery(db, invoice).customerEmail) throw new DemoError("Asiakkaalla ei ole kelvollista sähköpostiosoitetta.");
      invoice.sentVia = "EMAIL";
    } else {
      if (record.via !== "EINVOICE" && record.via !== "PAPER") throw new DemoError("Lähetystapa on EINVOICE tai PAPER.");
      invoice.sentVia = String(record.via);
    }
    invoice.sentAt = new Date().toISOString();
    return withDelivery(db, displayInvoice(invoice));
  }

  const markPaid = path.match(/^\/invoices\/(\d+)\/mark-paid$/);
  if (markPaid && db.invoices.find((i) => i.id === Number(markPaid[1]))?.status === "DRAFT") throw new DemoError("Luonnosta ei voi merkitä maksetuksi. Viimeistele lasku ensin.", 409);
  if (markPaid && method === "POST") {
    const invoice = must(db.invoices.find((item) => item.id === Number(markPaid[1])), "Laskua ei löydy");
    invoice.status = "PAID";
    return displayInvoice(invoice);
  }

  const invoiceId = path.match(/^\/invoices\/(\d+)$/);
  if (invoiceId) {
    const invoice = must(db.invoices.find((item) => item.id === Number(invoiceId[1])), "Laskua ei löydy");
    if (method === "GET") return displayInvoice(invoice);
    if (method === "PUT") {
      if (typeof record.status === "string") invoice.status = record.status;
      if (typeof record.dueDate === "string") invoice.dueDate = record.dueDate;
      if (typeof record.paymentTerms === "string") invoice.paymentTerms = record.paymentTerms;
      return displayInvoice(invoice);
    }
  }

  const timesheetProject = path.match(/^\/timesheets\/project\/(\d+)$/);
  if (timesheetProject && method === "GET") {
    return db.timesheets.filter((item) => item.projectId === Number(timesheetProject[1]));
  }

  if (path === "/timesheets" && method === "POST") {
    const workType = must(db.workTypes.find((item) => item.id === Number(record.workTypeId)), "Työlajia ei löydy");
    const allowedTypes = db.projects.find((item) => item.id === Number(record.projectId))?.details?.allowedWorkTypes ?? [];
    if (allowedTypes.length > 0 && !allowedTypes.includes(workType.id)) {
      throw new DemoError(`Työlle ei voi kirjata työlajia ${workType.name}. Sallitut työlajit näkyvät työn tiedoissa.`);
    }
    const start = text(record.startTime, "08:00");
    const end = text(record.endTime, "16:00");
    // The company's time-entry rules, as on the server.
    const rules = demoSettings(db).time;
    if (rules.requireDescription && !optional(record.description)) throw new DemoError("Kirjoita kuvaus tehdystä työstä");
    let breakMinutes = number(record.breakMinutes);
    if (rules.autoLunch && breakMinutes === 0 && hoursBetween(start, end, 0) > 6) breakMinutes = rules.lunchMinutes;
    let total = hoursBetween(start, end, breakMinutes);
    if (total <= 0) throw new DemoError("Lopetusajan pitää olla aloituksen jälkeen");
    if (rules.roundingMinutes > 0) {
      const step = rules.roundingMinutes / 60;
      total = Math.max(step, Math.round(total / step) * step);
    }
    if (rules.preventOverlap) {
      const day = text(record.workDate, todayIso());
      const who = record.userId ? Number(record.userId) : 1;
      const clash = db.timesheets.find((t) => t.workDate === day && (t.userId ?? 1) === who && start < t.endTime && end > t.startTime);
      if (clash) throw new DemoError(`Aika menee päällekkäin kirjauksen ${clash.startTime}–${clash.endTime} kanssa`);
    }
    const budget = lineOrNull(db, Number(record.projectId), record.budgetLineId);
    const entry: Timesheet = {
      id: nextId(db),
      projectId: Number(record.projectId),
      workTypeId: workType.id,
      workTypeName: workType.name,
      workDate: text(record.workDate, todayIso()),
      startTime: start,
      endTime: end,
      totalHours: total,
      status: "SUBMITTED",
      description: optional(record.description),
      userId: record.userId ? Number(record.userId) : 1,
      budgetLineId: budget?.id ?? null,
      budgetLineCode: budget?.code ?? null,
    };
    db.timesheets.unshift(entry);
    return entry;
  }

  if (path === "/worktypes" && method === "GET") return db.workTypes;
  const workTypeEdit = path.match(/^\/worktypes(?:\/(\d+))?$/);
  if (workTypeEdit && (method === "POST" || method === "PUT")) {
    const name = text(record.name, "");
    const hourlyRate = Number(record.hourlyRate);
    const costRate = Number(record.costRate);
    if (!name) throw new DemoError("Työlajin nimi puuttuu");
    if (!(hourlyRate >= 0)) throw new DemoError("Myyntihinta puuttuu tai on negatiivinen");
    if (!(costRate >= 0)) throw new DemoError("Kustannushinta puuttuu tai on negatiivinen");
    if (method === "POST") {
      const created = { id: nextId(db), name, hourlyRate, costRate };
      db.workTypes.push(created);
      return created;
    }
    const existing = must(db.workTypes.find((item) => item.id === Number(workTypeEdit[1])), "Työlajia ei löydy");
    return Object.assign(existing, { name, hourlyRate, costRate });
  }
  if (path === "/products" && method === "GET") return db.products satisfies Product[];

  throw new DemoError("Toimintoa ei löydy", 404);
}

function text(value: unknown, fallback: string): string {
  return typeof value === "string" && value.trim() ? value.trim() : fallback;
}

function optional(value: unknown): string | null {
  return typeof value === "string" && value.trim() ? value.trim() : null;
}

function number(value: unknown): number {
  const parsed = Number(value ?? 0);
  return Number.isFinite(parsed) ? parsed : 0;
}

function cleanCustomer(record: Record<string, unknown>): Partial<Customer> {
  return {
    name: text(record.name, "Nimeämätön asiakas"),
    type: text(record.type, "COMPANY"),
    email: optional(record.email),
    phone: optional(record.phone),
    city: optional(record.city),
    address: optional(record.address),
    businessId: optional(record.businessId),
    status: text(record.status, "ACTIVE"),
    ...customerCard(record),
  };
}

/** The customer card's other fields, as the server keeps them (a negative number clears the customer's own value). */
function customerCard(record: Record<string, unknown>): Partial<Customer> {
  const own = (value: unknown) => (typeof value === "number" && value >= 0 ? value : null);
  return {
    einvoiceAddress: optional(record.einvoiceAddress), einvoiceOperator: optional(record.einvoiceOperator),
    postalCode: optional(record.postalCode), deliveryAddress: optional(record.deliveryAddress), deliveryPostalCode: optional(record.deliveryPostalCode),
    deliveryCity: optional(record.deliveryCity), invoiceDelivery: optional(record.invoiceDelivery), invoiceLanguage: optional(record.invoiceLanguage),
    paymentTermDays: own(record.paymentTermDays), purchaseMarginPercent: own(record.purchaseMarginPercent), notes: optional(record.notes),
    country: optional(record.country),
    ...(record.billing && typeof record.billing === "object" ? { billing: demoBilling(record.billing as Record<string, unknown>) } : {}),
  };
}

/** The billing profile, checked like the server does. */
function demoBilling(b: Record<string, unknown>): CustomerBilling {
  const pick = <T extends string>(value: unknown, allowed: T[], message: string): T | null => {
    const v = optional(value);
    if (v === null) return null;
    if (!allowed.includes(v.toUpperCase() as T)) throw new DemoError(message);
    return v.toUpperCase() as T;
  };
  const invoiceEmail = optional(b.invoiceEmail);
  if (invoiceEmail && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(invoiceEmail)) throw new DemoError("Laskutussähköposti ei kelpaa");
  const country = optional(b.deliveryCountry);
  if (country && !/^[A-Za-z]{2}$/.test(country)) throw new DemoError("Maa annetaan kahdella kirjaimella, esim. FI");
  return {
    billingAttention: optional(b.billingAttention), billingAddress2: optional(b.billingAddress2), deliveryAttention: optional(b.deliveryAttention),
    deliveryAddress2: optional(b.deliveryAddress2), deliveryCountry: country ? country.toUpperCase() : null, invoiceEmail,
    einvoiceOperatorName: optional(b.einvoiceOperatorName), accountingId: optional(b.accountingId), organisationId: optional(b.organisationId),
    vatMode: pick(b.vatMode, ["NORMAL", "REVERSE_CHARGE"], "ALV-käsittely ei kelpaa"), unitPricesWithVat: typeof b.unitPricesWithVat === "boolean" ? b.unitPricesWithVat : null,
    priceAdjustment: pick(b.priceAdjustment, ["DISCOUNT", "SURCHARGE"], "Hinnanmuutoksen esitystapa ei kelpaa"),
    deliveryMethod: optional(b.deliveryMethod), deliveryTerms: optional(b.deliveryTerms), marginMethod: pick(b.marginMethod, ["MARKUP", "MARGIN"], "Katteen laskentatapa ei kelpaa"),
  };
}

function hoursBetween(start: string, end: string, breakMinutes: number): number {
  const [sh, sm] = start.split(":").map(Number);
  const [eh, em] = end.split(":").map(Number);
  const minutes = (eh * 60 + em) - (sh * 60 + sm) - breakMinutes;
  return money(minutes / 60);
}


// ---- Kohteet and sopimukset (sites and service contracts) ----------------------------------------

function demoSites(db: DemoDb): Site[] {
  if (!db.sites) {
    const office = db.customers.find((c) => c.id === 4);
    const kallio = db.customers.find((c) => c.id === 1);
    db.sites = [
      ...(office ? [{ id: nextId(db), customerId: office.id, customerName: office.name, name: "Punavuorenkatu 2, IV-konehuone", address: "Punavuorenkatu 2", postalCode: "00120", city: "Helsinki",
        accessInfo: "Avain isännöitsijältä, konehuone ullakolla", notes: null }] : []),
      ...(kallio ? [{ id: nextId(db), customerId: kallio.id, customerName: kallio.name, name: "Toimisto, 2. krs", address: "Agricolankatu 12", postalCode: "00530", city: "Helsinki",
        accessInfo: "Ovikoodi 2468", notes: null }] : []),
    ];
  }
  return db.sites;
}

function demoContracts(db: DemoDb): ServiceContract[] {
  if (!db.contracts) {
    const site = demoSites(db)[0];
    db.contracts = site ? [{ id: nextId(db), customerId: site.customerId, customerName: site.customerName, siteId: site.id, siteName: site.name,
      name: "Ilmanvaihdon kausihuolto", description: "Suodattimien vaihto, puhaltimien tarkastus ja ilmamäärien mittaus.", visitIntervalMonths: 6,
      nextVisitDate: addDays(todayIso(), 20), visitBudget: 480, feeAmount: 960, feeIntervalMonths: 12, nextFeeDate: addDays(todayIso(), 45), feeText: "Huoltosopimus",
      leadDays: 14, active: true, lastVisitProjectId: null, lastFeeInvoiceId: null }] : [];
  }
  return db.contracts;
}

function addMonths(iso: string, months: number): string {
  const [y, m, d] = iso.split("-").map(Number);
  const date = new Date(Date.UTC(y, m - 1 + months, 1));
  const last = new Date(Date.UTC(date.getUTCFullYear(), date.getUTCMonth() + 1, 0)).getUTCDate();
  date.setUTCDate(Math.min(d, last));
  return date.toISOString().slice(0, 10);
}

function contractVisit(db: DemoDb, c: ServiceContract): Project {
  const customer = db.customers.find((x) => x.id === c.customerId);
  const site = demoSites(db).find((x) => x.id === c.siteId);
  const date = c.nextVisitDate ?? todayIso();
  const project: Project = {
    ...blankVisit(), id: nextId(db), code: `TY-${2400 + db.projects.length + 1}`, name: `${c.name} ${new Date(`${date}T00:00:00`).toLocaleDateString("fi-FI")}`,
    clientName: customer?.name ?? c.customerName, customerId: c.customerId, status: "PLANNING", budget: c.visitBudget ?? 0, progressPercent: 0,
    siteAddress: site ? [site.address, [site.postalCode, site.city].filter(Boolean).join(" ")].filter(Boolean).join(", ") : customer?.address ?? null,
    description: c.description ?? `Sopimuksen ${c.name} käynti.`, startDate: date, endDate: date, siteId: c.siteId, contractId: c.id,
  };
  db.projects.unshift(project);
  c.nextVisitDate = addMonths(date, c.visitIntervalMonths ?? 12);
  c.lastVisitProjectId = project.id;
  return project;
}

function contractRequest(db: DemoDb, method: string, path: string, record: Record<string, unknown>, query: URLSearchParams): unknown {
  const office = () => { if (!["OWNER", "OFFICE"].includes(demoSession().role)) throw new DemoError("Sopimuksia hoitaa toimisto.", 403); };
  const siteInput = () => {
    const name = typeof record.name === "string" ? record.name.trim() : "";
    if (!name) throw new DemoError("Anna kohteelle nimi, esim. As Oy Koivula, A-rappu.");
    const postalCode = typeof record.postalCode === "string" && record.postalCode.trim() ? record.postalCode.trim() : null;
    if (postalCode && !/^\d{5}$/.test(postalCode)) throw new DemoError("Postinumero on viisi numeroa.");
    const opt = (k: string) => (typeof record[k] === "string" && (record[k] as string).trim() ? (record[k] as string).trim() : null);
    return { name, address: opt("address"), postalCode, city: opt("city"), accessInfo: opt("accessInfo"), notes: opt("notes") };
  };
  if (path === "/sites" && method === "GET") {
    const customerId = query.get("customerId");
    return demoSites(db).filter((site) => !customerId || site.customerId === Number(customerId));
  }
  const customerSites = path.match(/^\/customers\/(\d+)\/sites$/);
  if (customerSites && method === "POST") {
    office();
    const customer = must(db.customers.find((c) => c.id === Number(customerSites[1])), "Asiakasta ei löydy");
    const site: Site = { id: nextId(db), customerId: customer.id, customerName: customer.name, ...siteInput() };
    demoSites(db).push(site);
    return site;
  }
  const siteMatch = path.match(/^\/sites\/(\d+)$/);
  if (siteMatch) {
    office();
    const site = must(demoSites(db).find((s) => s.id === Number(siteMatch[1])), "Kohdetta ei löydy");
    if (method === "PUT") { Object.assign(site, siteInput()); return site; }
    if (method === "DELETE") { db.sites = demoSites(db).filter((s) => s.id !== site.id); return null; }
  }
  if (path === "/contracts" && method === "GET") { office(); return demoContracts(db); }
  const save = (existing: ServiceContract | null) => {
    office();
    const customer = must(db.customers.find((c) => c.id === Number(record.customerId)), "Valitse asiakas.");
    const name = typeof record.name === "string" ? record.name.trim() : "";
    if (!name) throw new DemoError("Anna sopimukselle nimi, esim. Ilmanvaihdon kausihuolto.");
    const visitIntervalMonths = record.visitIntervalMonths ? Number(record.visitIntervalMonths) : null;
    const feeIntervalMonths = record.feeIntervalMonths ? Number(record.feeIntervalMonths) : null;
    if (!visitIntervalMonths && !feeIntervalMonths) throw new DemoError("Valitse käyntiväli tai laskutusväli (tai molemmat).");
    if (visitIntervalMonths && !record.nextVisitDate) throw new DemoError("Käyntiväli 1–36 kuukautta ja seuraavan käynnin päivä.");
    if (feeIntervalMonths && (!record.nextFeeDate || !(Number(record.feeAmount) > 0))) throw new DemoError("Laskutusväli, seuraavan laskun päivä ja summa.");
    const siteId = record.siteId ? Number(record.siteId) : null;
    const site = siteId ? demoSites(db).find((s) => s.id === siteId) : undefined;
    const value: ServiceContract = { id: existing?.id ?? nextId(db), customerId: customer.id, customerName: customer.name, siteId: site?.id ?? null, siteName: site?.name ?? null,
      name, description: typeof record.description === "string" && record.description.trim() ? record.description.trim() : null,
      visitIntervalMonths, nextVisitDate: visitIntervalMonths ? String(record.nextVisitDate) : null, visitBudget: record.visitBudget ? Number(record.visitBudget) : null,
      feeAmount: feeIntervalMonths ? Number(record.feeAmount) : null, feeIntervalMonths, nextFeeDate: feeIntervalMonths ? String(record.nextFeeDate) : null,
      feeText: typeof record.feeText === "string" && record.feeText.trim() ? record.feeText.trim() : null, leadDays: Number(record.leadDays ?? 14),
      active: record.active !== false, lastVisitProjectId: existing?.lastVisitProjectId ?? null, lastFeeInvoiceId: existing?.lastFeeInvoiceId ?? null };
    if (existing) Object.assign(existing, value); else demoContracts(db).push(value);
    return existing ?? value;
  };
  if (path === "/contracts" && method === "POST") return save(null);
  if (path === "/contracts/run" && method === "POST") {
    office();
    let visits = 0;
    let fees = 0;
    let feesWaiting = 0;
    const today = todayIso();
    for (const c of demoContracts(db)) {
      if (!c.active) continue;
      for (let n = 0; n < 12 && c.visitIntervalMonths && c.nextVisitDate && c.nextVisitDate <= addDays(today, c.leadDays); n++) { contractVisit(db, c); visits++; }
      for (let n = 0; n < 12 && c.feeIntervalMonths && c.nextFeeDate && c.nextFeeDate <= today; n++) {
        if (!companyOf(db).iban) { feesWaiting++; break; }
        const draft = invoiceDraftRequest(db, "POST", "/invoices/drafts", { customerId: c.customerId }) as Invoice;
        invoiceDraftRequest(db, "POST", `/invoices/${draft.id}/lines`, { kind: "LABOUR", description: `${c.feeText ?? c.name} ${c.nextFeeDate}`, quantity: 1, unit: "kpl", unitPrice: c.feeAmount });
        c.lastFeeInvoiceId = draft.id;
        c.nextFeeDate = addMonths(c.nextFeeDate, c.feeIntervalMonths);
        fees++;
      }
    }
    return { visits, fees, feesWaiting };
  }
  const contractMatch = path.match(/^\/contracts\/(\d+)(\/visit)?$/);
  if (contractMatch) {
    office();
    const c = must(demoContracts(db).find((x) => x.id === Number(contractMatch[1])), "Sopimusta ei löydy");
    if (contractMatch[2] && method === "POST") {
      if (!c.visitIntervalMonths) throw new DemoError("Sopimuksessa ei ole käyntejä.");
      const project = contractVisit(db, c);
      return { projectId: project.id, code: project.code };
    }
    if (method === "PUT") return save(c);
    if (method === "DELETE") { db.contracts = demoContracts(db).filter((x) => x.id !== c.id); return null; }
  }
  return NOT_HANDLED;
}


/** Kirjanpitoaineisto in the browser demo: the same CSV the server makes for the bookkeeper. */
function accountingCsv(db: DemoDb, query: URLSearchParams): { fileName: string; csv: string; rows: number } {
  const from = query.get("from") ?? "";
  const to = query.get("to") ?? "";
  if (!from || !to || to < from) throw new DemoError("Valitse jakso, enintään vuosi.");
  const fi = (iso: string | null | undefined) => (iso ? new Date(`${iso.slice(0, 10)}T00:00:00`).toLocaleDateString("fi-FI") : "");
  const euro = (n: number | null | undefined) => (n === null || n === undefined ? "" : n.toFixed(2).replace(".", ","));
  const cell = (v: string | null | undefined) => {
    if (!v) return "";
    let x = v.replace(/[\r\n]/g, " ");
    if ("=+-@".includes(x[0])) x = `'${x}`;
    return x.includes(";") || x.includes('"') ? `"${x.replace(/"/g, '""')}"` : x;
  };
  type Row = { kind: string; date: string; cells: string[] };
  const rows: Row[] = [];
  for (const i of db.invoices) {
    if (i.status === "DRAFT" || !i.issueDate || i.issueDate < from || i.issueDate > to) continue;
    const customer = db.customers.find((c) => c.id === i.customerId);
    const paid = (i as { paidOn?: string | null }).paidOn ?? null;
    const ref = (i as { referenceNumber?: string | null }).referenceNumber ?? null;
    rows.push({ kind: "MYYNTI", date: i.issueDate, cells: ["MYYNTI", fi(i.issueDate), cell(i.number), cell(i.customerName), cell(customer?.businessId), fi(i.dueDate),
      euro(i.subtotal), euro(i.vat), euro(i.total), i.status, fi(paid), cell(ref)] });
  }
  for (const p of db.purchaseInvoices ?? []) {
    if (p.invoiceDate < from || p.invoiceDate > to) continue;
    rows.push({ kind: "OSTO", date: p.invoiceDate, cells: ["OSTO", fi(p.invoiceDate), cell(p.invoiceNumber), cell(p.supplierName), cell(p.supplierBusinessId), fi(p.dueDate),
      euro(p.netAmount), euro(p.reverseCharge ? 0 : p.vatAmount), euro(p.netAmount + p.vatAmount), p.paymentStatus ?? "OPEN", fi(p.paidOn), cell(p.paymentReference)] });
  }
  rows.sort((a, b) => a.date.localeCompare(b.date) || a.kind.localeCompare(b.kind));
  const csv = "\uFEFFLaji;Päivä;Numero;Asiakas tai toimittaja;Y-tunnus;Eräpäivä;Veroton;ALV;Yhteensä;Tila;Maksettu;Viite\r\n"
    + rows.map((r) => r.cells.join(";")).join("\r\n") + (rows.length ? "\r\n" : "");
  return { fileName: `kirjanpitoaineisto-${from}-${to}.csv`, csv, rows: rows.length };
}


// ---- Kalusto (equipment and vehicles) -------------------------------------------------------------

function demoResources(db: DemoDb): Resource[] {
  if (!db.resources) {
    db.resources = [
      { id: nextId(db), name: "Henkilönostin 12 m", kind: "EQUIPMENT", identifier: "HN-12", notes: "Säilytys Tuupakan varastolla", active: true },
      { id: nextId(db), name: "Pakettiauto", kind: "VEHICLE", identifier: "KTA-412", notes: null, active: true },
      { id: nextId(db), name: "Peräkärry", kind: "VEHICLE", identifier: "XO-881", notes: null, active: true },
    ];
    const lift = db.resources[0];
    const van = db.resources[1];
    const job = db.projects.find((p) => p.id === 1) ?? db.projects[0];
    db.resourceBookings = job ? [
      { id: nextId(db), resourceId: lift.id, resourceName: lift.name, resourceKind: lift.kind, projectId: job.id, projectCode: job.code, projectName: job.name,
        startDate: todayIso(), endDate: addDays(todayIso(), 2), note: "Nouto aamulla", createdByName: "Emilia Laine" },
      { id: nextId(db), resourceId: van.id, resourceName: van.name, resourceKind: van.kind, projectId: job.id, projectCode: job.code, projectName: job.name,
        startDate: addDays(todayIso(), 1), endDate: addDays(todayIso(), 1), note: null, createdByName: "Mika Korhonen" },
    ] : [];
  }
  db.resourceBookings ??= [];
  return db.resources;
}

function resourceRequest(db: DemoDb, method: string, path: string, record: Record<string, unknown>, query: URLSearchParams): unknown {
  const office = () => { if (!["OWNER", "OFFICE"].includes(demoSession().role)) throw new DemoError("Kalustoa ylläpitää toimisto.", 403); };
  const resourceInput = () => {
    const name = typeof record.name === "string" ? record.name.trim() : "";
    if (!name) throw new DemoError("Anna nimi, esim. Henkilönostin tai Pakettiauto ABC-123.");
    const kind = typeof record.kind === "string" ? record.kind : "EQUIPMENT";
    if (!["EQUIPMENT", "VEHICLE", "OTHER"].includes(kind)) throw new DemoError("Laji on laite, ajoneuvo tai muu.");
    const opt = (k: string) => (typeof record[k] === "string" && (record[k] as string).trim() ? (record[k] as string).trim() : null);
    return { name, kind: kind as Resource["kind"], identifier: opt("identifier"), notes: opt("notes"), active: record.active !== false };
  };
  if (path === "/resources" && method === "GET") return demoResources(db);
  if (path === "/resources" && method === "POST") {
    office();
    const resource: Resource = { id: nextId(db), ...resourceInput() };
    demoResources(db).push(resource);
    return resource;
  }
  if (path === "/resources/bookings" && method === "GET") {
    demoResources(db);
    const projectId = query.get("projectId");
    const from = query.get("from");
    const to = query.get("to");
    return (db.resourceBookings ?? []).filter((b) => (!projectId || b.projectId === Number(projectId)) && (!from || b.endDate >= from) && (!to || b.startDate <= to))
      .sort((a, b) => a.startDate.localeCompare(b.startDate));
  }
  const bookingMatch = path.match(/^\/resources\/bookings\/(\d+)$/);
  if (bookingMatch && method === "DELETE") {
    if (demoSession().role === "READ_ONLY") throw new DemoError("Vain luku -käyttäjä ei voi perua varauksia.", 403);
    demoResources(db);
    db.resourceBookings = (db.resourceBookings ?? []).filter((b) => b.id !== Number(bookingMatch[1]));
    return null;
  }
  const resourceMatch = path.match(/^\/resources\/(\d+)$/);
  if (resourceMatch) {
    office();
    const resource = must(demoResources(db).find((r) => r.id === Number(resourceMatch[1])), "Kalustoa ei löydy.");
    if (method === "PUT") { Object.assign(resource, resourceInput()); return resource; }
    if (method === "DELETE") {
      db.resources = demoResources(db).filter((r) => r.id !== resource.id);
      db.resourceBookings = (db.resourceBookings ?? []).filter((b) => b.resourceId !== resource.id);
      return null;
    }
  }
  const book = path.match(/^\/projects\/(\d+)\/resource-bookings$/);
  if (book && method === "POST") {
    if (demoSession().role === "READ_ONLY") throw new DemoError("Vain luku -käyttäjä ei voi varata.", 403);
    const project = must(db.projects.find((p) => p.id === Number(book[1])), "Työtä ei löydy.");
    const resource = must(demoResources(db).find((r) => r.id === Number(record.resourceId)), "Valitse varattava kalusto.");
    const startDate = String(record.startDate ?? "");
    const endDate = String(record.endDate ?? "");
    if (!startDate || !endDate || endDate < startDate) throw new DemoError("Tarkista varauksen päivät.");
    const clash = (db.resourceBookings ?? []).find((b) => b.resourceId === resource.id && b.startDate <= endDate && b.endDate >= startDate);
    if (clash) {
      const fi = (d: string) => `${Number(d.slice(8, 10))}.${Number(d.slice(5, 7))}.`;
      throw new DemoError(`${resource.name} on jo varattu työlle ${clash.projectCode} ${clash.projectName} ${fi(clash.startDate)}–${fi(clash.endDate)}`, 409);
    }
    const booking: ResourceBooking = { id: nextId(db), resourceId: resource.id, resourceName: resource.name, resourceKind: resource.kind, projectId: project.id,
      projectCode: project.code, projectName: project.name, startDate, endDate, note: typeof record.note === "string" && record.note.trim() ? record.note.trim() : null,
      createdByName: demoSession().name || null };
    db.resourceBookings = [...(db.resourceBookings ?? []), booking];
    return booking;
  }
  return NOT_HANDLED;
}


// ---- Varasto (stock by location) -------------------------------------------------------------------

function demoStock(db: DemoDb): StockLocation[] {
  if (!db.stockLocations) {
    db.stockLocations = [{ id: nextId(db), name: "Päävarasto", active: true }, { id: nextId(db), name: "Pakettiauto KTA-412", active: true }];
    db.materialStock = [];
    db.stockMovements = [];
    const [store, van] = db.stockLocations;
    for (const m of db.materials) {
      const inVan = Math.min(Math.max(0, Math.floor(m.stockQuantity / 4)), m.stockQuantity);
      if (m.stockQuantity - inVan > 0) db.materialStock.push({ materialId: m.id, locationId: store.id, quantity: m.stockQuantity - inVan });
      if (inVan > 0) db.materialStock.push({ materialId: m.id, locationId: van.id, quantity: inVan });
    }
  }
  db.materialStock ??= [];
  db.stockMovements ??= [];
  return db.stockLocations;
}

function addAt(db: DemoDb, materialId: number, locationId: number, delta: number) {
  const row = (db.materialStock ??= []).find((r) => r.materialId === materialId && r.locationId === locationId);
  if (row) row.quantity = money(row.quantity + delta); else db.materialStock.push({ materialId, locationId, quantity: money(delta) });
}

function stockLog(db: DemoDb, materialId: number, locationId: number | null, quantity: number, kind: StockMovement["kind"], projectId: number | null, note: string | null) {
  const material = db.materials.find((m) => m.id === materialId);
  const location = (db.stockLocations ?? []).find((l) => l.id === locationId);
  const project = db.projects.find((p) => p.id === projectId);
  (db.stockMovements ??= []).unshift({ id: nextId(db), materialId, materialName: material?.name ?? "", locationId, locationName: location?.name ?? null, quantity: money(quantity),
    kind, projectId, projectCode: project?.code ?? null, note, createdByName: demoSession().name || null, createdAt: new Date().toISOString() });
}

function stockItems(db: DemoDb): StockItem[] {
  const locations = demoStock(db);
  return db.materials.map((m) => {
    const places = (db.materialStock ?? []).filter((r) => r.materialId === m.id && r.quantity !== 0)
      .map((r) => ({ locationId: r.locationId, locationName: locations.find((l) => l.id === r.locationId)?.name ?? "", quantity: r.quantity }));
    const located = places.reduce((sum, p) => sum + p.quantity, 0);
    const low = (m.reorderPoint ?? 0) > 0 && m.stockQuantity <= (m.reorderPoint ?? 0);
    return { materialId: m.id, name: m.name, sku: m.sku, category: m.category ?? null, total: m.stockQuantity, reorderPoint: m.reorderPoint ?? null,
      unlocated: money(m.stockQuantity - located), places, low };
  }).sort((a, b) => a.name.localeCompare(b.name, "fi"));
}

function stockRequest(db: DemoDb, method: string, path: string, record: Record<string, unknown>, query: URLSearchParams): unknown {
  const office = () => { if (!["OWNER", "OFFICE"].includes(demoSession().role)) throw new DemoError("Tätä hoitaa toimisto.", 403); };
  const positive = (value: unknown) => { const n = Number(value); if (!(n > 0)) throw new DemoError("Määrän on oltava yli 0."); return money(n); };
  const material = (id: unknown) => must(db.materials.find((m) => m.id === Number(id)), "Materiaalia ei löydy.");
  const location = (id: unknown) => must(demoStock(db).find((l) => l.id === Number(id)), "Varastopaikkaa ei löydy.");
  const at = (materialId: number, locationId: number) => (db.materialStock ?? []).find((r) => r.materialId === materialId && r.locationId === locationId)?.quantity ?? 0;
  if (path === "/stock/locations" && method === "GET") return demoStock(db);
  if (path === "/stock/locations" && method === "POST") {
    office();
    const name = typeof record.name === "string" ? record.name.trim() : "";
    if (!name) throw new DemoError("Anna varastopaikalle nimi, esim. Päävarasto tai Pakettiauto KTA-412.");
    const loc: StockLocation = { id: nextId(db), name, active: true };
    demoStock(db).push(loc);
    return loc;
  }
  const locMatch = path.match(/^\/stock\/locations\/(\d+)$/);
  if (locMatch && method === "DELETE") {
    office();
    const loc = location(locMatch[1]);
    if ((db.materialStock ?? []).some((r) => r.locationId === loc.id && r.quantity !== 0)) throw new DemoError("Varastopaikassa on vielä tavaraa. Siirrä tai inventoi se ensin.", 409);
    db.stockLocations = demoStock(db).filter((l) => l.id !== loc.id);
    return null;
  }
  if (path === "/stock" && method === "GET") return stockItems(db);
  if (path === "/stock/movements" && method === "GET") {
    demoStock(db);
    const id = query.get("materialId");
    return (db.stockMovements ?? []).filter((m) => !id || m.materialId === Number(id)).slice(0, 200);
  }
  if (path === "/stock/receive" && method === "POST") {
    office();
    const m = material(record.materialId);
    const qty = positive(record.quantity);
    const locationId = record.locationId ? location(record.locationId).id : null;
    if (locationId) addAt(db, m.id, locationId, qty);
    m.stockQuantity = money(m.stockQuantity + qty);
    stockLog(db, m.id, locationId, qty, "IN", null, typeof record.note === "string" && record.note.trim() ? record.note.trim() : null);
    return stockItems(db).find((i) => i.materialId === m.id);
  }
  if (path === "/stock/move" && method === "POST") {
    const m = material(record.materialId);
    const qty = positive(record.quantity);
    if (!record.toLocationId) throw new DemoError("Valitse, mihin siirretään.");
    const to = location(record.toLocationId).id;
    const from = record.fromLocationId ? location(record.fromLocationId).id : null;
    if (from === to) throw new DemoError("Valitse eri varastopaikka.");
    const available = from ? at(m.id, from) : stockItems(db).find((i) => i.materialId === m.id)!.unlocated;
    if (available < qty) throw new DemoError(`${from ? "Lähtöpaikassa" : "Sijoittamatonta saldoa"} on vain ${available.toLocaleString("fi-FI")}.`, 409);
    if (from) addAt(db, m.id, from, -qty);
    addAt(db, m.id, to, qty);
    stockLog(db, m.id, from, -qty, "MOVE", null, null);
    stockLog(db, m.id, to, qty, "MOVE", null, null);
    return stockItems(db).find((i) => i.materialId === m.id);
  }
  if (path === "/stock/count" && method === "POST") {
    office();
    const locationId = record.locationId ? location(record.locationId).id : null;
    const lines = Array.isArray(record.lines) ? (record.lines as { materialId: number; quantity: number }[]) : [];
    if (lines.length === 0) throw new DemoError("Anna laskettu määrä ainakin yhdelle materiaalille.");
    for (const line of lines) {
      if (!(Number(line.quantity) >= 0)) throw new DemoError("Laskettu määrä ei voi olla negatiivinen.");
      const m = material(line.materialId);
      const before = locationId ? at(m.id, locationId) : stockItems(db).find((i) => i.materialId === m.id)!.unlocated;
      const delta = money(Number(line.quantity) - before);
      if (delta === 0) continue;
      if (locationId) addAt(db, m.id, locationId, delta);
      m.stockQuantity = money(m.stockQuantity + delta);
      stockLog(db, m.id, locationId, delta, "COUNT", null, typeof record.note === "string" && record.note.trim() ? record.note.trim() : null);
    }
    return stockItems(db);
  }
  return NOT_HANDLED;
}


// ---- Hinnoittelusäännöt (customer prices) ---------------------------------------------------------

function demoPrice(db: DemoDb, customerId: number | null, m: Material): { price: number; rule: string | null } {
  const rules = (db.priceRules ?? []).filter((r) => r.customerId === customerId);
  const rule = rules.find((r) => r.materialId === m.id)
    ?? rules.find((r) => !r.materialId && r.category && r.category.toLowerCase() === (m.category ?? "").toLowerCase())
    ?? rules.find((r) => !r.materialId && !r.category);
  if (!customerId || !rule) return { price: m.salesPrice, rule: null };
  if (rule.fixedPrice != null) return { price: rule.fixedPrice, rule: "Sovittu hinta" };
  const pct = rule.discountPercent ?? 0;
  return { price: money(m.salesPrice * (1 - pct / 100)), rule: `-${String(pct).replace(".", ",")} %${rule.materialId ? "" : rule.category ? ` (${rule.category})` : " (kaikki)"}` };
}

function priceRequest(db: DemoDb, method: string, path: string, record: Record<string, unknown>): unknown {
  const list = path.match(/^\/customers\/(\d+)\/price-rules$/);
  const one = path.match(/^\/customers\/(\d+)\/price-rules\/(\d+)$/);
  const prices = path.match(/^\/customers\/(\d+)\/prices$/);
  if (!list && !one && !prices) return NOT_HANDLED;
  const customerId = Number((list ?? one ?? prices)![1]);
  must(db.customers.find((c) => c.id === customerId), "Asiakasta ei löydy.");
  db.priceRules ??= [];
  if (prices && method === "GET") {
    return db.materials.map((m) => ({ materialId: m.id, name: m.name, listPrice: m.salesPrice, ...demoPrice(db, customerId, m) }))
      .sort((a, b) => a.name.localeCompare(b.name, "fi"));
  }
  if (!["OWNER", "OFFICE"].includes(demoSession().role)) throw new DemoError("Hinnoittelua hoitaa toimisto.", 403);
  if (list && method === "GET") return db.priceRules.filter((r) => r.customerId === customerId);
  if (one && method === "DELETE") { db.priceRules = db.priceRules.filter((r) => !(r.id === Number(one[2]) && r.customerId === customerId)); return null; }
  if (list && method === "POST") {
    const materialId = record.materialId ? Number(record.materialId) : null;
    const material = materialId ? must(db.materials.find((m) => m.id === materialId), "Materiaalia ei löydy.") : null;
    const category = material ? null : typeof record.category === "string" && record.category.trim() ? record.category.trim() : null;
    const discount = record.discountPercent != null && record.discountPercent !== "" ? Number(record.discountPercent) : null;
    const fixed = record.fixedPrice != null && record.fixedPrice !== "" ? Number(record.fixedPrice) : null;
    if ((discount == null) === (fixed == null)) throw new DemoError("Anna joko alennusprosentti tai sovittu hinta.");
    if (fixed != null && !material) throw new DemoError("Sovittu hinta annetaan yhdelle materiaalille.");
    if (discount != null && !(discount >= 0 && discount <= 100)) throw new DemoError("Alennus 0–100 %.");
    db.priceRules = db.priceRules.filter((r) => !(r.customerId === customerId && (r.category ?? "") === (category ?? "") && (r.materialId ?? 0) === (materialId ?? 0)));
    const rule: PriceRule = { id: nextId(db), customerId, category, materialId, materialName: material?.name ?? null, discountPercent: discount, fixedPrice: fixed,
      note: typeof record.note === "string" && record.note.trim() ? record.note.trim() : null };
    db.priceRules.push(rule);
    return rule;
  }
  return NOT_HANDLED;
}

/** The job's details from the edit form, checked like the server does (null keeps, empty clears). */
function demoProjectDetails(db: DemoDb, project: Project, d: Record<string, unknown>): ProjectDetails {
  const was: ProjectDetails = project.details ?? { contractValue: null, projectNumber: null, deliveryDate: null, buyerReference: null, purchaseReference: null,
    allowedWorkTypes: [], trackingCodes: [], projectManagerId: null, foremanId: null, contactPhone: null, contactEmail: null, purchaseMarginPercent: null, marginMethod: null };
  const textOf = (key: string, current: string | null) => (d[key] === undefined || d[key] === null ? current : optional(d[key]));
  const amount = (key: string, current: number | null) => (typeof d[key] === "number" ? ((d[key] as number) < 0 ? null : (d[key] as number)) : current);
  const person = (key: string, current: number | null) => (typeof d[key] === "number" ? ((d[key] as number) > 0 ? (d[key] as number) : null) : current);
  const email = textOf("contactEmail", was.contactEmail);
  if (email && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) throw new DemoError("Sähköposti ei kelpaa.");
  const margin = amount("purchaseMarginPercent", was.purchaseMarginPercent);
  if (margin !== null && margin > 500) throw new DemoError("Katteen on oltava 0–500 %.");
  const purchaseReference = textOf("purchaseReference", was.purchaseReference);
  const other = purchaseReference ? db.projects.find((j) => j.id !== project.id && j.details?.purchaseReference?.toLowerCase() === purchaseReference.toLowerCase()) : undefined;
  if (other) throw new DemoError(`Ostolaskuviite ${purchaseReference} on jo työllä ${other.code}.`, 409);
  const codes = Array.isArray(d.trackingCodes) ? (d.trackingCodes as { name?: string; value?: string }[])
    .map((c) => ({ name: (c.name ?? "").trim(), value: (c.value ?? "").trim() })).filter((c) => c.name || c.value) : was.trackingCodes;
  if (codes.some((c) => !c.name || !c.value)) throw new DemoError("Anna seurantakoodille nimi ja arvo.");
  const deliveryDate = typeof d.deliveryDate === "string" ? (d.deliveryDate && d.deliveryDate >= "2000" ? d.deliveryDate : null) : was.deliveryDate;
  return {
    contractValue: amount("contractValue", was.contractValue), projectNumber: textOf("projectNumber", was.projectNumber), deliveryDate,
    buyerReference: textOf("buyerReference", was.buyerReference), purchaseReference,
    allowedWorkTypes: Array.isArray(d.allowedWorkTypes) ? (d.allowedWorkTypes as number[]).filter((id) => db.workTypes.some((w) => w.id === id)) : was.allowedWorkTypes,
    trackingCodes: codes, projectManagerId: person("projectManagerId", was.projectManagerId), foremanId: person("foremanId", was.foremanId),
    contactPhone: textOf("contactPhone", was.contactPhone), contactEmail: email, purchaseMarginPercent: margin,
    marginMethod: (textOf("marginMethod", was.marginMethod) as ProjectDetails["marginMethod"]) ?? null,
  };
}

// ---- Työaikakello in the demo (the same rules as the server's WorkClock) ----

type DemoClock = { projectId: number; workTypeId: number; startedAt: string; pausedMinutes: number; pausedSince: string | null };

function demoUserId(): number {
  try {
    const raw = typeof sessionStorage === "undefined" ? null : sessionStorage.getItem("kentta-session");
    const s = raw ? JSON.parse(raw) : null;
    if (s?.userId) return Number(s.userId);
  } catch { /* fall through */ }
  return 1;
}

function clockRequest(db: DemoDb, method: string, path: string, record: Record<string, unknown>): unknown {
  const holder = db as DemoDb & { clocks?: Record<string, DemoClock> };
  holder.clocks ??= {};
  const me = String(demoUserId());
  const running = holder.clocks[me];
  const view = (c: DemoClock | undefined) => {
    if (!c) return { running: false, projectId: null, projectCode: null, projectName: null, workTypeId: null, workTypeName: null, startedAt: null, pausedMinutes: 0, pausedSince: null };
    const project = db.projects.find((p) => p.id === c.projectId);
    return { running: true, projectId: c.projectId, projectCode: project?.code ?? null, projectName: project?.name ?? null, workTypeId: c.workTypeId,
      workTypeName: db.workTypes.find((w) => w.id === c.workTypeId)?.name ?? null, startedAt: c.startedAt, pausedMinutes: c.pausedMinutes, pausedSince: c.pausedSince };
  };
  const choose = (projectId: unknown, workTypeId: unknown) => {
    const project = db.projects.find((p) => p.id === Number(projectId));
    if (!project) throw new DemoError("Valitse projekti.");
    const type = db.workTypes.find((w) => w.id === Number(workTypeId));
    if (!type) throw new DemoError("Valitse työlaji.");
    const allowed = project.details?.allowedWorkTypes ?? [];
    if (allowed.length > 0 && !allowed.includes(type.id)) throw new DemoError(`Työlle ei voi kirjata työlajia ${type.name}.`);
    return { projectId: project.id, workTypeId: type.id };
  };
  const endPause = (c: DemoClock, at: Date) => {
    if (!c.pausedSince) return;
    c.pausedMinutes += Math.floor((at.getTime() - new Date(c.pausedSince).getTime()) / 60000);
    c.pausedSince = null;
  };
  const local = (d: Date) => new Intl.DateTimeFormat("sv-SE", { timeZone: "Europe/Helsinki", year: "numeric", month: "2-digit", day: "2-digit",
    hour: "2-digit", minute: "2-digit", hour12: false }).format(d).split(" ");
  const finish = (c: DemoClock, at: Date, description: string, lunch: number) => {
    endPause(c, at);
    const [startDay, startTime] = local(new Date(c.startedAt));
    const [endDay, endClock] = local(at);
    const endTime = endDay > startDay ? "23:59" : endClock;
    const minutes = (Number(endTime.slice(0, 2)) * 60 + Number(endTime.slice(3))) - (Number(startTime.slice(0, 2)) * 60 + Number(startTime.slice(3)));
    let breaks = c.pausedMinutes + lunch;
    if (breaks >= minutes) breaks = Math.min(c.pausedMinutes, minutes - 1);
    if (minutes <= 0 || minutes - breaks <= 0) return null;
    return route(db, "POST", "/timesheets", { projectId: c.projectId, workTypeId: c.workTypeId, workDate: startDay, startTime, endTime,
      breakMinutes: breaks, description, userId: Number(me) }, new URLSearchParams()) as Timesheet;
  };
  const now = new Date();
  if (method === "GET" && path === "/clock") return view(running);
  if (method !== "POST") throw new DemoError("Tuntematon toiminto", 404);
  if (path === "/clock/start") {
    if (running) throw new DemoError("Työaika on jo käynnissä. Vaihda kirjausta tai lopeta ensin.", 409);
    holder.clocks[me] = { ...choose(record.projectId, record.workTypeId), startedAt: now.toISOString(), pausedMinutes: 0, pausedSince: null };
    return view(holder.clocks[me]);
  }
  if (!running) throw new DemoError("Työaika ei ole käynnissä.", 409);
  if (path === "/clock/pause") { running.pausedSince ??= now.toISOString(); return view(running); }
  if (path === "/clock/resume") { endPause(running, now); return view(running); }
  if (path === "/clock/switch") {
    const description = optional(record.description);
    if (!description) throw new DemoError("Kirjoita päättyvän kirjauksen kuvaus.");
    const next = choose(record.projectId, record.workTypeId);
    const saved = finish(running, now, description, 0);
    holder.clocks[me] = { ...next, startedAt: now.toISOString(), pausedMinutes: 0, pausedSince: null };
    return { timesheetId: saved?.id ?? null, hours: saved?.totalHours ?? 0, claims: 0, clock: view(holder.clocks[me]) };
  }
  if (path === "/clock/stop") {
    const description = optional(record.description);
    if (!description) throw new DemoError("Kirjoita työn kuvaus.");
    const lunch = Number(record.lunchMinutes ?? 0);
    if (!(lunch >= 0 && lunch <= 180)) throw new DemoError("Ruokatauko 0–180 minuuttia.");
    const day = local(new Date(running.startedAt))[0];
    const saved = finish(running, now, description, lunch);
    let claims = 0;
    for (const extra of Array.isArray(record.extras) ? (record.extras as Record<string, unknown>[]) : []) {
      if (!extra?.kind) continue;
      route(db, "POST", "/workforce/expenses", { kind: extra.kind, quantity: extra.quantity ?? (extra.kind === "KM" || extra.amount ? undefined : 1), amount: extra.amount,
        description: extra.description, route: extra.route, projectId: running.projectId, date: day }, new URLSearchParams());
      claims++;
    }
    delete holder.clocks[me];
    return { timesheetId: saved?.id ?? null, hours: saved?.totalHours ?? 0, claims, clock: view(undefined) };
  }
  throw new DemoError("Tuntematon toiminto", 404);
}

// ---- Website request form and customer portal in the demo (as the server's CustomerPortal) ----

type DemoPortal = { key: string; enabled: boolean; intro: string | null; services: string[]; thanks: string | null; links: Record<string, number> };

function portalDemo(db: DemoDb, method: string, path: string, record: Record<string, unknown>): unknown {
  const holder = db as DemoDb & { portal?: DemoPortal };
  holder.portal ??= { key: "demolomake", enabled: true, intro: "Kerro, mitä tarvitset. Palaamme asiaan arkipäivän aikana.",
    services: ["Ilmalämpöpumpun asennus", "Huolto tai korjaus", "Sähkötyöt", "Muu asia"], thanks: "Kiitos yhteydenotosta! Soitamme arkipäivän aikana.", links: {} };
  const portal = holder.portal;
  const base = typeof window === "undefined" ? "" : `${window.location.origin}${window.location.pathname.replace(/\/[^/]*$/, "")}`;
  const settings = () => ({ enabled: portal.enabled, formKey: portal.key, intro: portal.intro, services: portal.services, thanks: portal.thanks,
    formUrl: `${base}/pyynto/?f=${portal.key}`, portalUrl: `${base}/asiakas/?f=${portal.key}` });
  const company = companyOf(db);
  const newRequest = (customer: Customer, service: string | null, description: string, preferred: string | null, source: string) => {
    let text = description;
    if (preferred) text += `\n\nToivottu ajankohta: ${new Date(`${preferred}T00:00:00`).toLocaleDateString("fi-FI")}`;
    const quote = route(db, "POST", "/quotes/requests", { title: service || (description.length > 60 ? `${description.slice(0, 57)}…` : description),
      customerId: customer.id, description: text, source, followUpDate: addDays(todayIso(), 1) }, new URLSearchParams()) as Quote;
    return quote;
  };
  if (path === "/request-form") {
    if (method === "PUT") {
      if (demoSession().role !== "OWNER") throw new DemoError("Lomakkeen asetuksia muuttaa yrityksen omistaja.", 403);
      portal.enabled = Boolean(record.enabled);
      portal.intro = optional(record.intro);
      portal.thanks = optional(record.thanks);
      portal.services = Array.isArray(record.services) ? [...new Set((record.services as string[]).map((v) => String(v).trim()).filter(Boolean))].slice(0, 30) : portal.services;
    }
    return settings();
  }
  if (path === "/request-form/new-key") {
    portal.key = `demo${Math.random().toString(36).slice(2, 10)}`;
    return settings();
  }
  const linkMatch = path.match(/^\/customers\/(\d+)\/portal-link$/);
  if (linkMatch) {
    const customer = must(db.customers.find((c) => c.id === Number(linkMatch[1])), "Asiakasta ei löydy");
    const token = `demo-${Math.random().toString(36).slice(2)}${Math.random().toString(36).slice(2)}`;
    portal.links[token] = customer.id;
    const to = customer.billing?.invoiceEmail || customer.email || "";
    if (record.send && !to) throw new DemoError("Asiakkaalla ei ole sähköpostiosoitetta.");
    return { url: `${base}/asiakas/?t=${token}`, sent: Boolean(record.send), to: record.send ? to : "" };
  }
  const formMatch = path.match(/^\/portal\/form\/([^/]+)$/);
  if (formMatch) {
    if (!portal.enabled || formMatch[1] !== portal.key) throw new DemoError("Lomake ei ole käytössä.", 404);
    if (method === "GET") return { companyName: company.name, logoDataUrl: company.logoDataUrl ?? null, phone: company.phone, email: company.email,
      intro: portal.intro, services: portal.services, thanks: portal.thanks };
    if (optional(record.website)) return { ok: true, message: portal.thanks ?? "Kiitos!" };
    const name = optional(record.name);
    const email = optional(record.email);
    const phone = optional(record.phone);
    const description = optional(record.description);
    if (!name) throw new DemoError("Kirjoita nimesi.");
    if (!email && !phone) throw new DemoError("Anna sähköposti tai puhelinnumero, jotta voimme vastata.");
    if (!description) throw new DemoError("Kerro lyhyesti, mitä tarvitset.");
    let customer = email ? db.customers.find((c) => c.email?.toLowerCase() === email.toLowerCase()) : undefined;
    if (!customer) {
      customer = { id: nextId(db), name, type: "PRIVATE", status: "ACTIVE", email, phone, city: optional(record.city), address: optional(record.address),
        businessId: null, postalCode: optional(record.postalCode) };
      db.customers.unshift(customer);
    }
    newRequest(customer, optional(record.service), description, optional(record.preferredDate), "Kotisivun lomake");
    return { ok: true, message: portal.thanks ?? "Kiitos yhteydenotosta! Palaamme asiaan pian." };
  }
  if (path === "/portal/customer/login") {
    return { ok: true, message: "Jos osoite löytyy asiakasrekisteristä, lähetimme siihen kirjautumislinkin. (Demo: sähköpostia ei lähetetä – avaa portaali asiakaskortin Kopioi linkki -napilla.)" };
  }
  const hubMatch = path.match(/^\/portal\/customer\/([^/]+)(\/request)?$/);
  if (hubMatch) {
    const customerId = portal.links[hubMatch[1]];
    const customer = customerId ? db.customers.find((c) => c.id === customerId) : undefined;
    if (!customer) throw new DemoError("Linkki ei ole voimassa. Pyydä uusi kirjautumislinkki.", 404);
    if (hubMatch[2]) {
      const description = optional(record.description);
      if (!description) throw new DemoError("Kerro lyhyesti, mitä tarvitset.");
      newRequest(customer, optional(record.service), description, optional(record.preferredDate), "Asiakasportaali");
      return { ok: true, message: "Kiitos! Pyyntösi on vastaanotettu. Otamme yhteyttä pian." };
    }
    const now = new Date();
    return {
      company, customerName: customer.name,
      address: customer.address && customer.city && customer.address.includes(customer.city) ? customer.address
        : [customer.address, [customer.postalCode, customer.city].filter(Boolean).join(" ")].filter(Boolean).join(", "),
      quotes: db.quotes.filter((q) => q.customerId === customer.id && q.status !== "DRAFT" && q.status !== "ARCHIVED")
        .map((q) => ({ number: q.quoteNumber, title: q.title, status: q.status, total: q.status === "REQUEST" ? null : q.totalAmount, validUntil: q.validityDate,
          shareToken: q.status === "SENT" ? q.shareToken : null })),
      visits: db.projects.filter((p) => p.customerId === customer.id && p.scheduledStart && new Date(p.scheduledStart).getTime() > now.getTime() - 12 * 3600000)
        .sort((a, b) => (a.scheduledStart ?? "").localeCompare(b.scheduledStart ?? ""))
        .map((p) => ({ code: p.code, name: p.name, start: p.scheduledStart, end: p.scheduledEnd, address: p.siteAddress, status: p.visitStatus ?? "SCHEDULED" })),
      jobs: db.projects.filter((p) => p.customerId === customer.id && p.status !== "CANCELLED" && p.status !== "LEAD")
        .map((p) => ({ code: p.code, name: p.name, status: p.status, startDate: p.startDate, endDate: p.endDate })),
      invoices: db.invoices.filter((i) => i.customerId === customer.id && i.status !== "DRAFT").map((i) => displayInvoice(i)),
      services: portal.services,
    };
  }
  throw new DemoError("Tuntematon toiminto", 404);
}
