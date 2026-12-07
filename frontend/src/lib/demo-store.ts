import { COMPANY, LABOR_RATE, addDays, householdCredit, money, paymentTermsText, quoteTotals, todayIso, viitenumero } from "./money";
import { ibanCompact, ibanIsValid } from "./payments";
import { blankVisit, TECHNICIANS } from "./schedule";
import { buildSeed } from "./seed";
import type { ChecklistItem, Company, Customer, DemoDb, Invoice, JobMaterial, JobPhoto, Material, Product, Project, Quote, Task, Timesheet } from "./types";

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

function displayInvoice(invoice: Invoice): Invoice {
  if (invoice.status === "PAID" || invoice.status === "DRAFT") return invoice;
  if (invoice.dueDate < todayIso()) return { ...invoice, status: "OVERDUE" };
  return invoice;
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

function buildInvoice(db: DemoDb, project: Project, labourNet: number, materialNet: number): Invoice {
  const company = companyOf(db);
  if (!company.iban) throw new DemoError("Lisää yrityksen tilinumero asetuksiin ennen laskutusta", 409);
  const customer = db.customers.find((item) => item.id === project.customerId) ?? null;
  const subtotal = money(labourNet + materialNet);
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
    labourNet: money(labourNet),
    materialNet: money(materialNet),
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
  };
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
  };
}

export function demoRequest(method: string, path: string, body?: unknown, query?: URLSearchParams): unknown {
  const db = read();
  const result = route(db, method.toUpperCase(), path.split("?")[0], body ?? {}, query ?? new URLSearchParams());
  write(db);
  return result;
}

function route(db: DemoDb, method: string, path: string, body: unknown, query: URLSearchParams): unknown {
  const record = (body ?? {}) as Record<string, unknown>;

  if (method === "GET" && path === "/dashboard") {
    const open = db.projects.filter((project) => project.status !== "COMPLETED" && project.status !== "CANCELLED").length;
    const invoiced = new Set(db.invoices.filter((invoice) => invoice.status !== "DRAFT").map((invoice) => invoice.projectId));
    const unbilled = db.timesheets.filter((entry) => !invoiced.has(entry.projectId)).reduce((sum, entry) => sum + entry.totalHours, 0);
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
      };
      db.customers.unshift(customer);
      return customer;
    }
  }

  const customerMatch = path.match(/^\/customers\/(\d+)$/);
  if (customerMatch) {
    const customer = must(db.customers.find((item) => item.id === Number(customerMatch[1])), "Asiakasta ei löydy");
    if (method === "GET") return customer;
    if (method === "PUT") return Object.assign(customer, cleanCustomer(record));
  }

  if (path === "/quotes" && method === "GET") return db.quotes;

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
    return portalView(db, quote.shareToken || "");
  }

  const share = path.match(/^\/quotes\/(\d+)\/share$/);
  if (share && method === "POST") {
    const quote = must(db.quotes.find((item) => item.id === Number(share[1])), "Tarjousta ei löydy");
    if (!quote.shareToken) quote.shareToken = `q${Date.now().toString(36)}${Math.random().toString(36).slice(2, 8)}`;
    if (quote.status === "DRAFT") quote.status = "SENT";
    return quote;
  }

  if (path === "/quotes/calculate" && method === "POST") {
    const product = must(db.products.find((item) => item.code === query.get("productCode")), "Tuotetta ei löydy");
    const quantity = Number(query.get("quantity") || 1);
    const hours = Number(query.get("laborHours") || 0);
    const margin = Number(query.get("targetMarginPercent") || 0);
    const totals = quoteTotals(hours * LABOR_RATE, product.unitPrice * quantity, margin);
    const clientName = text(query.get("clientName"), "Asiakas");
    let customer = db.customers.find((item) => item.name.toLowerCase() === clientName.toLowerCase());
    if (!customer) {
      customer = { id: nextId(db), name: clientName, type: "COMPANY", status: "ACTIVE", email: null, phone: null, city: null, address: null, businessId: null };
      db.customers.unshift(customer);
    }
    const quote: Quote = {
      id: nextId(db),
      quoteNumber: `TAR-${todayIso().slice(0, 4)}-${db.quotes.length + 1}`,
      title: text(query.get("projectDescription"), "Työ"),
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
    };
    db.quotes.unshift(quote);
    return quote;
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
        budget: quote.totalAmount,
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
    if (method === "GET") return db.projects;
    if (method === "POST") {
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
      };
      db.projects.unshift(project);
      return project;
    }
  }

  const projectMaterials = path.match(/^\/projects\/(\d+)\/materials$/);
  if (projectMaterials) {
    const projectId = Number(projectMaterials[1]);
    must(db.projects.find((item) => item.id === projectId), "Työtä ei löydy");
    if (method === "GET") return db.jobMaterials.filter((item) => item.projectId === projectId);
    if (method === "POST") {
      const material = must(db.materials.find((item) => item.id === Number(record.materialId)), "Materiaalia ei löydy");
      const line: JobMaterial = {
        id: nextId(db),
        projectId,
        materialId: material.id,
        name: material.name,
        sku: material.sku,
        quantity: number(record.quantity) || 1,
        unitPrice: material.salesPrice,
      };
      db.jobMaterials.unshift(line);
      material.stockQuantity = money(material.stockQuantity - line.quantity);
      return line;
    }
  }

  const projectInvoice = path.match(/^\/projects\/(\d+)\/invoices$/);
  if (projectInvoice && method === "POST") {
    const project = must(db.projects.find((item) => item.id === Number(projectInvoice[1])), "Työtä ei löydy");
    const hours = db.timesheets.filter((item) => item.projectId === project.id);
    const lines = db.jobMaterials.filter((item) => item.projectId === project.id);
    if (hours.length === 0 && lines.length === 0) {
      throw new DemoError("Kirjaa työlle ensin tunnit tai materiaalit");
    }
    const labour = hours.reduce((sum, entry) => {
      const rate = db.workTypes.find((item) => item.id === entry.workTypeId)?.hourlyRate ?? LABOR_RATE;
      return sum + entry.totalHours * rate;
    }, 0);
    const materials = lines.reduce((sum, line) => sum + line.quantity * line.unitPrice, 0);
    const invoice = buildInvoice(db, project, labour, materials);
    db.invoices.unshift(invoice);
    return invoice;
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
      };
      db.materials.unshift(material);
      return material;
    }
  }

  const materialId = path.match(/^\/materials\/(\d+)$/);
  if (materialId) {
    const material = must(db.materials.find((item) => item.id === Number(materialId[1])), "Materiaalia ei löydy");
    if (method === "GET") return material;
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

  if (path === "/invoices" && method === "GET") return db.invoices.map(displayInvoice);

  const markPaid = path.match(/^\/invoices\/(\d+)\/mark-paid$/);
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
    const start = text(record.startTime, "08:00");
    const end = text(record.endTime, "16:00");
    const breakMinutes = number(record.breakMinutes);
    const total = hoursBetween(start, end, breakMinutes);
    if (total <= 0) throw new DemoError("Lopetusajan pitää olla aloituksen jälkeen");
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
    };
    db.timesheets.unshift(entry);
    return entry;
  }

  if (path === "/worktypes" && method === "GET") return db.workTypes;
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
  };
}

function hoursBetween(start: string, end: string, breakMinutes: number): number {
  const [sh, sm] = start.split(":").map(Number);
  const [eh, em] = end.split(":").map(Number);
  const minutes = (eh * 60 + em) - (sh * 60 + sm) - breakMinutes;
  return money(minutes / 60);
}
