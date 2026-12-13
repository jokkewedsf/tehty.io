export type Session = {
  email: string;
  name: string;
  role: string;
  tenantId: string;
  userId: number;
  mode: "api" | "demo";
  company?: string;
  /** The company's address, e.g. https://putki-lampo.tehty.io; absent without company subdomains. */
  url?: string | null;
  /** Manages all companies (the "Ylläpito" section). */
  platformAdmin?: boolean;
  /** Set on a support login: the platform admin acting as this user. */
  impersonatedBy?: string | null;
  /** A sales demo company (sample data, can be reset, expires). */
  demo?: boolean;
  demoExpiresAt?: string | null;
  token?: string;
  expiresAt?: string;
};

export type Customer = {
  id: number;
  name: string;
  type: string;
  status: string;
  email: string | null;
  phone: string | null;
  city: string | null;
  address: string | null;
  businessId: string | null;
};

export type Quote = {
  id: number;
  quoteNumber: string;
  title: string;
  status: string;
  customerId: number | null;
  customerName: string | null;
  customerType: string | null;
  labourAmount: number;
  materialAmount: number;
  subtotal: number;
  vat: number;
  totalAmount: number;
  marginPercent: number;
  validityDate: string;
  paymentTerms: string;
  convertedProjectId: number | null;
  shareToken: string | null;
  responseName: string | null;
  responseComment: string | null;
  respondedAt: string | null;
};

export type ChecklistItem = {
  id: string;
  label: string;
  done: boolean;
};

export type JobPhoto = {
  id: string;
  kind: "BEFORE" | "AFTER" | "DETAIL";
  dataUrl: string;
  createdAt: string;
};

export type Project = {
  id: number;
  code: string;
  name: string;
  clientName: string;
  customerId: number | null;
  status: string;
  budget: number;
  progressPercent: number;
  siteAddress: string | null;
  description: string | null;
  startDate: string;
  endDate: string;
  technicianId: number | null;
  scheduledStart: string | null;
  scheduledEnd: string | null;
  visitStatus: string | null;
  fieldNotes: string | null;
  checklist: ChecklistItem[];
  photos: JobPhoto[];
  signatureName: string | null;
  signatureData: string | null;
  signedAt: string | null;
  billingMode?: BillingMode;
  workSharePercent?: number | null;
};

export type Task = {
  id: number;
  title: string;
  description: string | null;
  status: string;
  priority: string;
  dueDate: string;
  projectId: number | null;
  projectName: string | null;
  estimatedHours: number;
  assigneeId?: number | null;
  assigneeName?: string | null;
};

export type Material = {
  id: number;
  name: string;
  sku: string;
  category: string | null;
  supplier: string | null;
  purchasePrice: number;
  salesPrice: number;
  vat: number;
  stockQuantity: number;
  reorderPoint: number;
};

export type WorkType = {
  id: number;
  name: string;
  hourlyRate: number;
  costRate: number;
};

export type Timesheet = {
  id: number;
  projectId: number;
  workTypeId: number;
  workTypeName: string;
  workDate: string;
  startTime: string;
  endTime: string;
  totalHours: number;
  status: string;
  description: string | null;
  budgetLineId?: number | null;
  budgetLineCode?: string | null;
  /** Who logged the hours (demo store; the API's hours list sends it as TimesheetRow). */
  userId?: number;
  /** Demo store: the invoice that billed these hours. */
  invoiceId?: number | null;
};

export type JobMaterial = {
  id: number;
  projectId: number;
  materialId: number;
  name: string;
  sku: string;
  quantity: number;
  unitPrice: number;
  /** Purchase price per unit when used. Only kept in the demo store; the API does not send it. */
  unitCost?: number | null;
  budgetLineId?: number | null;
  budgetLineCode?: string | null;
  /** Demo store: the invoice that billed this material. */
  invoiceId?: number | null;
};

export type CostType = "LABOUR" | "MATERIAL" | "SUBCONTRACT" | "EQUIPMENT" | "OTHER";

/** A project budget line as anyone booking costs sees it: no figures. */
export type BudgetLineOption = { id: number; code: string; name: string; costType: CostType };

export type BudgetLine = BudgetLineOption & { budgetAmount: number; budgetHours: number | null; projectId?: number; createdAt?: string };

export type CostReportLine = {
  id: number;
  code: string;
  name: string;
  costType: CostType;
  budget: number;
  budgetHours: number | null;
  actual: number;
  actualHours: number;
  remaining: number;
  usedPercent: number | null;
};

export type PurchaseAllocation = {
  id: number;
  projectId: number;
  projectCode: string;
  projectName: string;
  budgetLineId: number | null;
  budgetLineCode: string | null;
  budgetLineName: string | null;
  amount: number;
  description: string | null;
  billable?: boolean;
  markupPercent?: number;
  billedOnInvoice?: string | null;
  /** Demo store: the sales invoice that billed this on to the customer. */
  invoiceId?: number | null;
};

/** A supplier's invoice (ostolasku). Amounts are euros; netAmount and allocations are without VAT. */
export type PurchaseInvoice = {
  id: number;
  supplierName: string;
  supplierBusinessId: string | null;
  invoiceNumber: string;
  invoiceDate: string;
  dueDate: string | null;
  netAmount: number;
  vatAmount: number;
  total: number;
  reverseCharge: boolean;
  description: string | null;
  allocatedAmount: number;
  unallocatedAmount: number;
  status: "OPEN" | "PARTIAL" | "ALLOCATED";
  allocations: PurchaseAllocation[];
};

/** A purchase invoice amount booked to one project, as its cost panel lists it. */
export type ProjectPurchase = {
  id: number;
  purchaseInvoiceId: number;
  supplierName: string;
  invoiceNumber: string;
  invoiceDate: string;
  budgetLineCode: string | null;
  amount: number;
  description: string | null;
};

export type CostReport = {
  projectId: number;
  lines: CostReportLine[];
  unbookedActual: number;
  unbookedHours: number;
  budgetTotal: number;
  actualTotal: number;
  remainingTotal: number;
  usedPercent: number | null;
  invoicedNet: number;
  marginToDate: number;
};

export type Invoice = {
  id: number;
  number: string;
  reference: string;
  status: string;
  issueDate: string;
  dueDate: string;
  paymentTerms: string;
  customerId: number | null;
  customerName: string;
  customerType: string | null;
  projectId: number | null;
  projectName: string;
  labourNet: number;
  materialNet: number;
  subtotal: number;
  vat: number;
  total: number;
  householdCredit: number;
  sellerName: string;
  sellerBusinessId: string;
  sellerAddress?: string | null;
  sellerEmail?: string | null;
  sellerPhone?: string | null;
  sellerIban?: string | null;
  sellerBic?: string | null;
  /** Invoice rows; older invoices have none and show labour and materials as two rows. */
  lines?: InvoiceLine[];
};

export type InvoiceLineKind = "LABOUR" | "MATERIAL" | "PURCHASE" | "INSTALMENT" | "EXTRA_WORK";

/** One row of a sales invoice; amounts without VAT. */
export type InvoiceLine = {
  kind: InvoiceLineKind;
  description: string;
  quantity: number;
  unit: string | null;
  unitPrice: number;
  amount: number;
  workShare?: number;
};

export type BillingMode = "TIME_AND_MATERIAL" | "FIXED_PRICE";

export type Instalment = {
  id: number;
  position: number;
  name: string;
  amount: number;
  plannedDate: string | null;
  invoiceId: number | null;
  invoiceNumber: string | null;
};

export type ExtraWork = {
  id: number;
  title: string;
  description: string | null;
  amount: number | null;
  workSharePercent: number;
  status: "PENDING" | "APPROVED" | "REJECTED";
  shared: boolean;
  decisionName: string | null;
  decidedAt: string | null;
  createdBy: string | null;
  createdAt: string;
  invoiceNumber: string | null;
};

/** A job's billing as GET /projects/{id}/billing returns it. */
export type BillingSummary = {
  mode: BillingMode;
  workSharePercent: number | null;
  instalments: Instalment[];
  contractTotal: number;
  instalmentsInvoiced: number;
  nextInvoice: InvoiceLine[];
  nextInvoiceNet: number;
};

/** The company's own details, as shown on its quotes and invoices. */
export type Company = {
  name: string;
  businessId: string;
  streetAddress: string | null;
  postalCode: string | null;
  city: string | null;
  address: string;
  email: string | null;
  phone: string | null;
  iban: string | null;
  bic: string | null;
  paymentTermDays: number;
  paymentTerms: string;
  logoDataUrl?: string | null;
};

export type DashboardSummary = {
  customerCount: number;
  projectCount: number;
  openProjectCount: number;
  taskCount: number;
  quoteCount: number;
  companyName: string;
  businessId: string;
  todayJobCount?: number;
  unbilledHours?: number;
  openQuoteCount?: number;
  overdueInvoiceCount?: number;
};

export type Profitability = {
  projectId: number;
  budget: number;
  actualHours: number;
  laborRevenue: number;
  laborCost: number;
  grossProfit: number;
  remainingBudget: number;
};

export type Product = {
  code: string;
  name: string;
  unitPrice: number;
};

export type DemoDb = {
  version: number;
  nextId: number;
  customers: Customer[];
  quotes: Quote[];
  projects: Project[];
  tasks: Task[];
  materials: Material[];
  workTypes: WorkType[];
  products: Product[];
  timesheets: Timesheet[];
  jobMaterials: JobMaterial[];
  invoices: Invoice[];
  budgetLines?: BudgetLine[];
  purchaseInvoices?: PurchaseInvoice[];
  instalments?: (Instalment & { projectId: number })[];
  extraWorks?: (ExtraWork & { projectId: number; approvalToken?: string | null })[];
  /** Company details edited in demo mode; the seed company when absent. */
  company?: Company;
  /** Work boards; filled from the jobs the first time the board page is opened. */
  boards?: Board[];
};

/** One logged entry in the hours list, across jobs and people. */
export type TimesheetRow = {
  id: number;
  workDate: string;
  startTime: string;
  endTime: string;
  totalHours: number;
  userId: number;
  userName: string;
  projectId: number;
  projectCode: string;
  projectName: string;
  workTypeName: string | null;
  description: string | null;
  status: string;
};

/** A job's figures in the company report; amounts without VAT. */
export type JobReport = {
  projectId: number;
  code: string;
  name: string;
  clientName: string;
  status: string;
  budgetTotal: number;
  actualTotal: number;
  invoicedNet: number;
  marginToDate: number;
  usedPercent: number | null;
  hours: number;
};

/** Work boards (see BoardService on the server). */
export type BoardChecklistItem = { text: string; done: boolean };

export type BoardCard = {
  id: number;
  columnId: number;
  position: number;
  title: string;
  description: string | null;
  labels: string[];
  dueDate: string | null;
  assigneeId: number | null;
  assigneeName: string | null;
  projectId: number | null;
  projectName: string | null;
  projectCode: string | null;
  customerId: number | null;
  customerName: string | null;
  checklist: BoardChecklistItem[];
  createdById: number | null;
};

export type BoardColumn = { id: number; name: string; position: number; cards: BoardCard[] };

export type Board = { id: number; name: string; columns: BoardColumn[] };

export type BoardSummary = { id: number; name: string; cards: number };

export type BoardTemplate = "TYOT" | "HUOLTO" | "MYYNTI" | "TYHJA";

/** A card's editable fields; on update every field is replaced. */
export type CardInput = {
  title: string;
  description: string | null;
  labels: string[];
  dueDate: string | null;
  assigneeId: number | null;
  projectId: number | null;
  customerId: number | null;
  checklist: BoardChecklistItem[];
};
