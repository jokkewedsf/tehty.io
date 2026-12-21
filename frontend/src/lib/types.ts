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
  einvoiceAddress?: string | null;
  einvoiceOperator?: string | null;
  postalCode?: string | null;
  deliveryAddress?: string | null;
  deliveryPostalCode?: string | null;
  deliveryCity?: string | null;
  invoiceDelivery?: string | null;
  paymentTermDays?: number | null;
  invoiceLanguage?: string | null;
  purchaseMarginPercent?: number | null;
  notes?: string | null;
  country?: string | null;
  /** The rest of the billing profile, as Jobi's customer form has it. */
  billing?: CustomerBilling;
};

export type CustomerBilling = {
  billingAttention: string | null;
  billingAddress2: string | null;
  deliveryAttention: string | null;
  deliveryAddress2: string | null;
  deliveryCountry: string | null;
  invoiceEmail: string | null;
  einvoiceOperatorName: string | null;
  accountingId: string | null;
  organisationId: string | null;
  vatMode: "NORMAL" | "REVERSE_CHARGE" | null;
  unitPricesWithVat: boolean | null;
  priceAdjustment: "DISCOUNT" | "SURCHARGE" | null;
  deliveryMethod: string | null;
  deliveryTerms: string | null;
  marginMethod: "MARKUP" | "MARGIN" | null;
};

export type CustomerContact = { id: number; name: string; role: string | null; phone: string | null; email: string | null };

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
  ownerId?: number | null;
  ownerName?: string | null;
  followUpDate?: string | null;
  /** When the quote was first shared, and the follow-up e-mails sent since. */
  sentAt?: string | null;
  followUpsSent?: number;
  lastFollowUpAt?: string | null;
  source?: string | null;
  requestDescription?: string | null;
  lostReason?: string | null;
  decidedAt?: string | null;
  createdAt?: string | null;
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
  division?: string | null;
  category?: string | null;
  id: number;
  code: string;
  name: string;
  clientName: string;
  customerId: number | null;
  status: string;
  /** When the job was last changed, and by whom (the server records it). */
  updatedAt?: string | null;
  updatedByName?: string | null;
  /** The customer's site (kohde) and the service contract that made the job. */
  siteId?: number | null;
  contractId?: number | null;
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
  parentId?: number | null;
  parentCode?: string | null;
  parentName?: string | null;
  /** Jobi's project form: value, numbers, references, allowed work types, tracking codes, people, contact, margin. */
  details?: ProjectDetails;
};

export type ProjectDetails = {
  contractValue: number | null;
  projectNumber: string | null;
  deliveryDate: string | null;
  buyerReference: string | null;
  purchaseReference: string | null;
  allowedWorkTypes: number[];
  trackingCodes: { name: string; value: string }[];
  projectManagerId: number | null;
  foremanId: number | null;
  contactPhone: string | null;
  contactEmail: string | null;
  purchaseMarginPercent: number | null;
  marginMethod: "MARKUP" | "MARGIN" | null;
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
  /** False for a material a field worker added; the office approves or merges it. */
  approved?: boolean;
  createdByName?: string | null;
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
  /** Demo store: billed outside Kenttä ("Merkitse laskutetuksi"). */
  billedOutside?: boolean;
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
  billedOutside?: boolean;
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
  billedOutside?: boolean;
};

/** A supplier's invoice (ostolasku). Amounts are euros; netAmount and allocations are without VAT. */
export type PurchaseInvoice = {
  /** Paying it: the supplier's account and reference, OPEN / APPROVED (for the payment file) / PAID. */
  supplierIban?: string | null;
  supplierBic?: string | null;
  paymentReference?: string | null;
  paymentStatus?: "OPEN" | "APPROVED" | "PAID";
  approvedByName?: string | null;
  paidOn?: string | null;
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
  /** The customer's invoice language and way of receiving invoices, and when and how it was sent. */
  language?: string;
  delivery?: "EMAIL" | "EINVOICE" | "PAPER";
  customerEmail?: string | null;
  einvoiceAddress?: string | null;
  einvoiceOperator?: string | null;
  sentAt?: string | null;
  sentVia?: string | null;
  unitPricesWithVat?: boolean;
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
  vatMode?: string;
  buyerReference?: string | null;
  lateInterest?: number | null;
  extraText?: string | null;
  remindedAt?: string | null;
  paidAmount?: number | null;
  paidOn?: string | null;
};

export type InvoiceLineKind = "LABOUR" | "MATERIAL" | "PURCHASE" | "INSTALMENT" | "EXTRA_WORK" | "COMMENT";

/** One row of a sales invoice; amounts without VAT. */
export type InvoiceLine = {
  id?: number;
  kind: InvoiceLineKind;
  productCode?: string | null;
  discountPercent?: number | null;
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
  /** Customer contact people (lazy: added when first used). */
  customerContacts?: (CustomerContact & { customerId: number })[];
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
  /** Hinnoittelusäännöt in the browser demo. */
  priceRules?: PriceRule[];
  /** Varasto in the browser demo. */
  stockLocations?: StockLocation[];
  materialStock?: { materialId: number; locationId: number; quantity: number }[];
  stockMovements?: StockMovement[];
  /** Kalusto in the browser demo. */
  resources?: Resource[];
  resourceBookings?: ResourceBooking[];
  /** Kohderekisteri and huoltosopimukset in the browser demo. */
  sites?: Site[];
  contracts?: ServiceContract[];
  /** A person's own view choices, by "name:key" (the browser demo has no user ids). */
  preferences?: Record<string, unknown>;
  purchaseInvoices?: PurchaseInvoice[];
  instalments?: (Instalment & { projectId: number })[];
  extraWorks?: (ExtraWork & { projectId: number; approvalToken?: string | null })[];
  customerMessages?: { id: number; projectId: number; kind: string; recipient: string; subject: string; body: string; sentByName: string | null; createdAt: string }[];
  /** Company details edited in demo mode; the seed company when absent. */
  company?: Company;
  /** Work boards; filled from the jobs the first time the board page is opened. */
  boards?: Board[];
  /** Job hub rows (contacts, diary, sign-offs, complaints, costs, files), each with its job's id. */
  jobHub?: DemoJobHub;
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

/** The job hub (see JobHub on the server). */
export type HubSummary = {
  contacts: number; subJobs: number; files: number; diaryEntries: number; signoffs: number; complaintsOpen: number;
  tasksDone: number; tasksTotal: number; unbilled: number | null; marginPercent: number | null; billingState: "NOTHING" | "TO_BILL" | "BILLED" | null;
  formsDone: number; formsTotal: number; ordersOpen?: number;
};
export type JobContact = { id: number; name: string; role: string | null; phone: string | null; email: string | null };
export type SubJob = { id: number; code: string; name: string; status: string; progressPercent: number };
export type DiaryEntry = { id: number; date: string; weather: string | null; workers: string | null; workDone: string | null; deviations: string | null; authorName: string | null; updatedAt: string };
export type DiarySuggestion = { date: string; workers: string; hours: number; workDone: string; materials: string };
export type Signoff = { id: number; kind: "HANDOVER" | "INSPECTION" | "EXTRA_WORK" | "OTHER"; description: string | null; signerName: string; signatureData: string; signedAt: string; recordedByName: string | null };
export type JobFile = { id: number; projectId: number; complaintId: number | null; folder: string; fileName: string; contentType: string; sizeBytes: number; uploadedByName: string | null; createdAt: string };
export type Complaint = {
  id: number; title: string; description: string | null; status: "OPEN" | "IN_PROGRESS" | "RESOLVED" | "REJECTED"; source: "STAFF" | "CUSTOMER";
  reporterName: string | null; reporterContact: string | null; resolution: string | null; createdAt: string; resolvedAt: string | null; files: JobFile[];
};
export type JobCost = { id: number; date: string; costType: string; description: string; amount: number };
export type BillingStatusPart = { key: string; label: string; total: number; billed: number; percent: number | null };
export type JobBillingStatus = { state: "NOTHING" | "TO_BILL" | "BILLED"; billingMode: string; lastInvoiceDate: string | null; unbilled: number; percent: number | null; parts: BillingStatusPart[] };
export type EconomyPart = { key: string; label: string; amount: number; percent: number | null };
export type JobEconomy = { value: number; invoiced: number; costs: number; margin: number; marginPercent: number | null; parts: EconomyPart[]; includesSubJobs: boolean; subJobs: number };

export type DemoJobHub = {
  contacts: (JobContact & { projectId: number })[];
  diary: (DiaryEntry & { projectId: number; authorId?: number })[];
  signoffs: (Signoff & { projectId: number })[];
  complaints: (Complaint & { projectId: number })[];
  costs: (JobCost & { projectId: number })[];
  files: (JobFile & { dataUrl: string })[];
  forms?: (JobForm & { projectId: number })[];
  orders?: PurchaseOrder[];
  formTemplates?: FormTemplate[];
};

/** Forms on jobs (see Forms on the server). */
export type FormField = { key: string; type: "heading" | "text" | "textarea" | "number" | "yesno" | "choice" | "date" | "photo" | "signature"; label: string; required: boolean; unit?: string | null; options?: string[] | null; help?: string | null };
export type FormTemplate = { key: string; name: string; industry: string; description: string | null; builtIn: boolean; fields: FormField[] };
export type JobForm = {
  id: number; templateKey: string; name: string; status: "DRAFT" | "DONE"; fields: FormField[]; values: Record<string, unknown>;
  createdByName: string | null; updatedByName: string | null; completedAt: string | null; updatedAt: string; missing: string[];
};

/** Purchase orders (see PurchaseOrders on the server). */
export type PurchaseOrderLine = { id?: number; materialId: number | null; description: string; quantity: number; unit: string | null; unitPrice: number | null; total?: number | null };
export type PurchaseOrder = {
  id: number; projectId: number; number: string; supplierName: string; supplierEmail: string | null; deliveryAddress: string | null;
  deliveryDate: string | null; notes: string | null; status: "DRAFT" | "SENT" | "CONFIRMED" | "RECEIVED" | "CANCELLED"; total: number;
  lines: PurchaseOrderLine[]; purchaseInvoiceId: number | null; purchaseInvoiceNumber: string | null; invoicedNet: number | null;
  difference: number | null; createdByName: string | null; sentAt: string | null; receivedAt: string | null; createdAt: string;
};

/** Kohderekisteri: a place at a customer where work is done (see ServiceContracts on the server). */
export type Site = { id: number; customerId: number; customerName: string; name: string; address: string | null; postalCode: string | null; city: string | null;
  accessInfo: string | null; notes: string | null };

/** Huoltosopimus: a recurring visit (a new job each time) and/or a recurring fee (a draft invoice). */
export type ServiceContract = { id: number; customerId: number; customerName: string; siteId: number | null; siteName: string | null; name: string;
  description: string | null; visitIntervalMonths: number | null; nextVisitDate: string | null; visitBudget: number | null;
  feeAmount: number | null; feeIntervalMonths: number | null; nextFeeDate: string | null; feeText: string | null;
  leadDays: number; active: boolean; lastVisitProjectId: number | null; lastFeeInvoiceId: number | null };

/** Kalusto: the company's equipment and vehicles, and their bookings on jobs (whole days). */
export type Resource = { id: number; name: string; kind: "EQUIPMENT" | "VEHICLE" | "OTHER"; identifier: string | null; notes: string | null; active: boolean };
export type ResourceBooking = { id: number; resourceId: number; resourceName: string; resourceKind: string; projectId: number; projectCode: string; projectName: string;
  startDate: string; endDate: string; note: string | null; createdByName: string | null };

/** Varasto: stock locations, stock per location and the movement log. */
export type StockLocation = { id: number; name: string; active: boolean };
export type StockItem = { materialId: number; name: string; sku: string; category: string | null; total: number; reorderPoint: number | null; unlocated: number;
  places: { locationId: number; locationName: string; quantity: number }[]; low: boolean };
export type StockMovement = { id: number; materialId: number; materialName: string; locationId: number | null; locationName: string | null; quantity: number;
  kind: "IN" | "OUT" | "MOVE" | "COUNT"; projectId: number | null; projectCode: string | null; note: string | null; createdByName: string | null; createdAt: string };

/** Hinnoittelusäännöt: a customer's discounts and agreed prices on materials. */
export type PriceRule = { id: number; customerId: number; category: string | null; materialId: number | null; materialName: string | null;
  discountPercent: number | null; fixedPrice: number | null; note: string | null };
export type CustomerPrice = { materialId: number; name: string; listPrice: number; price: number; rule: string | null };
