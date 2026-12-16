import { COMPANY, addDays, householdCredit, money, quoteTotals, todayIso, viitenumero } from "./money";
import { addDaysIso, blankVisit, formatStamp } from "./schedule";
import type { DemoDb, Invoice, InvoiceLine, Project, PurchaseInvoice, Quote } from "./types";

function quoteRow(id: number, quoteNumber: string, title: string, status: string, customerId: number, customerName: string, customerType: string, totals: ReturnType<typeof quoteTotals>, validityDate: string, convertedProjectId: number | null, shareToken: string | null = null): Quote {
  return {
    id,
    quoteNumber,
    title,
    status,
    customerId,
    customerName,
    customerType,
    labourAmount: totals.labourAmount,
    materialAmount: totals.materialAmount,
    subtotal: totals.subtotal,
    vat: totals.vat,
    totalAmount: totals.totalAmount,
    marginPercent: totals.marginPercent,
    validityDate,
    paymentTerms: COMPANY.paymentTerms,
    convertedProjectId,
    shareToken,
    responseName: null,
    responseComment: null,
    respondedAt: null,
  };
}

const DEMO_VERSION = 12;

const line = (kind: InvoiceLine["kind"], description: string, amount: number, workShare: number, quantity = 1, unit: string | null = "erä"): InvoiceLine =>
  ({ kind, description, quantity, unit, unitPrice: money(amount / quantity), amount: money(amount), workShare: money(workShare) });

function invoice(partial: Omit<Invoice, "reference" | "sellerName" | "sellerBusinessId" | "householdCredit" | "subtotal" | "vat" | "total"> & { subtotal?: number; vat?: number; total?: number }): Invoice {
  // Invoices are built from lines, as the backend builds them.
  const lines = partial.lines ?? [
    ...(partial.labourNet > 0 ? [line("LABOUR", "Työ", partial.labourNet, partial.labourNet)] : []),
    ...(partial.materialNet > 0 ? [line("MATERIAL", "Materiaalit", partial.materialNet, 0)] : []),
  ];
  const subtotal = money(partial.labourNet + partial.materialNet);
  const vat = money(subtotal * 0.255);
  const total = money(subtotal + vat);
  const credit = householdCredit(partial.labourNet, partial.customerType === "PRIVATE");
  const digits = partial.number.replace(/\D/g, "");
  return {
    ...partial,
    lines,
    subtotal,
    vat,
    total,
    householdCredit: credit.estimate,
    reference: viitenumero(digits),
    sellerName: COMPANY.name,
    sellerBusinessId: COMPANY.businessId,
  };
}

function project(id: number, code: string, name: string, clientName: string, customerId: number, status: string, budget: number, progressPercent: number, siteAddress: string, description: string, startDate: string, endDate: string, technicianId: number | null, scheduledStart: string | null, scheduledEnd: string | null, visitStatus: string | null): Project {
  return {
    ...blankVisit(),
    id,
    code,
    name,
    clientName,
    customerId,
    status,
    budget,
    progressPercent,
    siteAddress,
    description,
    startDate,
    endDate,
    technicianId,
    scheduledStart,
    scheduledEnd,
    visitStatus,
  };
}

/** A stored demo purchase invoice; the store fills in the derived fields when it is read. */
function purchase(id: number, supplierName: string, invoiceNumber: string, invoiceDate: string, netAmount: number, vatAmount: number,
                  reverseCharge: boolean, description: string, allocations: { id: number; projectId: number; budgetLineId: number | null; amount: number; billable?: boolean; markupPercent?: number; description?: string }[]): PurchaseInvoice {
  return {
    id, supplierName, supplierBusinessId: null, invoiceNumber, invoiceDate, dueDate: addDays(invoiceDate, 14),
    netAmount, vatAmount, total: money(netAmount + vatAmount), reverseCharge, description,
    allocatedAmount: 0, unallocatedAmount: 0, status: "OPEN",
    allocations: allocations.map((item) => ({ description: null, ...item, projectCode: "", projectName: "", budgetLineCode: null, budgetLineName: null })),
  };
}

export function buildSeed(): DemoDb {
  const today = todayIso();
  const heat = quoteTotals(8200, 6460, 0);
  const electric = quoteTotals(2400, 1100, 0);
  const terrace = quoteTotals(1680, 510, 0);
  const office = quoteTotals(2100, 490, 0);

  return {
    version: DEMO_VERSION,
    nextId: 200,
    customers: [
      { id: 1, name: "Kallio & Co.", type: "COMPANY", status: "ACTIVE", email: "hello@kallio.example", phone: "09 4241 110", city: "Helsinki", address: "Agricolankatu 12, 00530 Helsinki", businessId: "2617416-4" },
      { id: 2, name: "Pohjoinen Kulma Oy", type: "COMPANY", status: "ACTIVE", email: "huolto@pohjoinenkulma.example", phone: "040 552 1180", city: "Helsinki", address: "Pasilanraitio 5, 00240 Helsinki", businessId: "1948372-7" },
      { id: 3, name: "Mira Salonen", type: "PRIVATE", status: "ACTIVE", email: "mira@example.com", phone: "050 551 5474", city: "Espoo", address: "Suvelantie 8, 02760 Espoo", businessId: null },
      { id: 4, name: "Helsingin Kiinteistöt Oy", type: "COMPANY", status: "ACTIVE", email: "projects@helsinginkiinteistot.example", phone: "09 681 220", city: "Helsinki", address: "Punavuorenkatu 2, 00120 Helsinki", businessId: "0832145-8" },
    ],
    projects: [
      { ...project(1, "TY-2408", "Ilmalämpöpumpun asennus", "Kallio & Co.", 1, "ACTIVE", heat.totalAmount, 72, "Agricolankatu 12, 00530 Helsinki", "Ilma-vesilämpöpumpun asennus ja käyttöönotto.", addDays(today, -20), addDays(today, 14), 2, formatStamp(today, 8 * 60), formatStamp(today, 11 * 60 + 30), "SCHEDULED"), billingMode: "FIXED_PRICE" as const, workSharePercent: null, category: "Asennustyö" },
      { ...project(2, "TY-2411", "Sähkötöiden vikakorjaus", "Pohjoinen Kulma Oy", 2, "PLANNING", electric.totalAmount, 34, "Pasilanraitio 5, 00240 Helsinki", "Vikavirtasuojien ja pistorasioiden korjaus.", addDays(today, -4), addDays(today, 21), null, null, null, null), category: "Suunnittelu" },
      { ...project(3, "TY-2397", "Terassin vesieristys", "Mira Salonen", 3, "ACTIVE", terrace.totalAmount, 58, "Suvelantie 8, 02760 Espoo", "Terassin vedeneristys ja kaadot.", addDays(today, -12), addDays(today, 10), 3, formatStamp(today, 13 * 60), formatStamp(today, 16 * 60), "SCHEDULED"), category: "Rakentaminen" },
      { ...project(4, "TY-2389", "Toimistokiinteistön huolto", "Helsingin Kiinteistöt Oy", 4, "COMPLETED", office.totalAmount, 100, "Punavuorenkatu 2, 00120 Helsinki", "Ilmanvaihdon kausihuolto.", addDays(today, -40), addDays(today, -2), 4, formatStamp(addDaysIso(today, -1), 8 * 60), formatStamp(addDaysIso(today, -1), 11 * 60), "DONE"), category: "Asennustyö" },
    ],
    quotes: [
      quoteRow(1, "TAR-2408", "Ilmalämpöpumpun asennus", "SENT", 1, "Kallio & Co.", "COMPANY", heat, addDays(today, 21), null, "demo-kallio"),
      quoteRow(2, "TAR-2411", "Sähkötöiden vikakorjaus", "DRAFT", 2, "Pohjoinen Kulma Oy", "COMPANY", electric, addDays(today, 14), null),
      quoteRow(3, "TAR-2397", "Terassin vesieristys", "ACCEPTED", 3, "Mira Salonen", "PRIVATE", terrace, addDays(today, 7), 3),
      quoteRow(4, "TAR-2389", "Toimistokiinteistön huolto", "ACCEPTED", 4, "Helsingin Kiinteistöt Oy", "COMPANY", office, addDays(today, -5), 4),
    ],
    tasks: [
      { id: 1, title: "Vahvista materiaalitoimitus", description: "Lämpöpumpun sisäyksikkö saapuu torstaina.", status: "IN_PROGRESS", priority: "HIGH", dueDate: today, projectId: 1, projectName: "Ilmalämpöpumpun asennus", estimatedHours: 2 },
      { id: 2, title: "Lähetä Kallion päivitetty tarjous", description: "Lisää käyttöönoton tunnit.", status: "NOT_STARTED", priority: "URGENT", dueDate: today, projectId: 1, projectName: "Ilmalämpöpumpun asennus", estimatedHours: 1 },
      { id: 3, title: "Lisää työmaakuvat", description: "Terassin kaadot ennen pinnoitetta.", status: "NOT_STARTED", priority: "NORMAL", dueDate: addDays(today, 1), projectId: 3, projectName: "Terassin vesieristys", estimatedHours: 1 },
      { id: 4, title: "Hyväksy viikon tunnit", description: "Viikko 49, Punavuoren huolto.", status: "COMPLETED", priority: "NORMAL", dueDate: addDays(today, 2), projectId: 4, projectName: "Toimistokiinteistön huolto", estimatedHours: 0.5 },
    ],
    materials: [
      { id: 1, name: "Lämpöpumpun suodatinsarja", sku: "MAT-102", category: "LVI", supplier: "Tuotela", purchasePrice: 18.9, salesPrice: 32.5, vat: 25.5, stockQuantity: 24, reorderPoint: 8 },
      { id: 2, name: "Sähkökaluste, matta musta", sku: "MAT-087", category: "Sähkö", supplier: "Sähkö-Tukku", purchasePrice: 42, salesPrice: 69, vat: 25.5, stockQuantity: 18, reorderPoint: 6 },
      { id: 3, name: "Vedeneristysmatto", sku: "MAT-064", category: "Rakennus", supplier: "Rakennustarvike", purchasePrice: 28.5, salesPrice: 49.9, vat: 25.5, stockQuantity: 40, reorderPoint: 10 },
      { id: 4, name: "Lattialämmityksen termostaatti", sku: "MAT-031", category: "LVI", supplier: "Tuotela", purchasePrice: 51, salesPrice: 89, vat: 25.5, stockQuantity: 6, reorderPoint: 4 },
    ],
    workTypes: [
      { id: 1, name: "Asennustyö", hourlyRate: 58.5, costRate: 36 },
      { id: 2, name: "Kunnossapito", hourlyRate: 52, costRate: 32 },
      { id: 3, name: "Suunnittelu", hourlyRate: 75, costRate: 45 },
    ],
    products: [
      { code: "A-100", name: "Seinäpaneeli 1200×3000", unitPrice: 18.9 },
      { code: "A-200", name: "Kattovilla 150 mm", unitPrice: 21.5 },
    ],
    timesheets: [
      { id: 1, userId: 2, invoiceId: 1, projectId: 1, workTypeId: 1, workTypeName: "Asennustyö", workDate: addDays(today, -2), startTime: "08:00", endTime: "15:30", totalHours: 7, status: "SUBMITTED", description: "Ulkoyksikön asennus ja läpiviennit" },
      { id: 2, userId: 3, invoiceId: 3, projectId: 3, workTypeId: 1, workTypeName: "Asennustyö", workDate: addDays(today, -1), startTime: "09:00", endTime: "14:00", totalHours: 5, status: "SUBMITTED", description: "Terassin pohjan vedeneristys", budgetLineId: 101, budgetLineCode: "1610" },
      { id: 3, userId: 4, projectId: 4, workTypeId: 2, workTypeName: "Kunnossapito", workDate: today, startTime: "08:00", endTime: "11:30", totalHours: 3.5, status: "SUBMITTED", description: "Ilmanvaihdon loppukatselmus" },
    ],
    jobMaterials: [
      { id: 1, invoiceId: 1, projectId: 1, materialId: 1, name: "Lämpöpumpun suodatinsarja", sku: "MAT-102", quantity: 2, unitPrice: 32.5 },
      { id: 2, invoiceId: 3, projectId: 3, materialId: 3, name: "Vedeneristysmatto", sku: "MAT-064", quantity: 8, unitPrice: 49.9, unitCost: 28.5, budgetLineId: 102, budgetLineCode: "1620" },
    ],
    budgetLines: [
      { id: 101, projectId: 3, code: "1610", name: "Vedeneristystyö", costType: "LABOUR", budgetAmount: 900, budgetHours: 20 },
      { id: 102, projectId: 3, code: "1620", name: "Vedeneristysmateriaalit", costType: "MATERIAL", budgetAmount: 400, budgetHours: null },
      { id: 103, projectId: 3, code: "1690", name: "Työmaan yleiskulut", costType: "OTHER", budgetAmount: 120, budgetHours: null },
    ],
    purchaseInvoices: [
      purchase(111, "Rakennustarvike Oy", "RT-88412", addDays(today, -6), 142.4, 36.31, false, "Pohjuste ja saumanauha",
        [{ id: 112, projectId: 3, budgetLineId: 102, amount: 142.4 }]),
      purchase(114, "Sähkö-Tukku Oy", "ST-55120", addDays(today, -3), 186, 47.43, false, "Lämpöpumpun syöttökaapeli ja suojakytkin",
        [{ id: 115, projectId: 1, budgetLineId: null, amount: 186, billable: true, markupPercent: 15, description: "Syöttökaapeli ja suojakytkin" }]),
      purchase(113, "Pinnoitus Laine Oy", "PL-2026-118", addDays(today, -2), 480, 0, true, "Terassin pinnoitus, aliurakka", []),
    ],
    instalments: [
      { id: 121, projectId: 1, position: 1, name: "Laitteet toimitettu työmaalle", amount: 6060, plannedDate: addDays(today, -3), invoiceId: 1, invoiceNumber: "L-1048" },
      { id: 122, projectId: 1, position: 2, name: "Asennus valmis", amount: 5600, plannedDate: addDays(today, 7), invoiceId: null, invoiceNumber: null },
      { id: 123, projectId: 1, position: 3, name: "Käyttöönotto ja luovutus", amount: 3000, plannedDate: addDays(today, 14), invoiceId: null, invoiceNumber: null },
    ],
    extraWorks: [
      { id: 131, projectId: 1, title: "Lisäputkitus 6 m", description: "Ulkoyksikön paikka siirtyi asiakkaan pyynnöstä.", amount: 380, workSharePercent: 70,
        status: "APPROVED", shared: true, approvalToken: null, decisionName: "Jari Kallio", decidedAt: addDays(today, -1) + "T10:15:00", createdBy: "Mika Korhonen", createdAt: addDays(today, -2) + "T14:20:00", invoiceNumber: null },
      { id: 132, projectId: 1, title: "Kondenssiveden lämmityskaapeli", description: "Estää poistoputken jäätymisen talvella.", amount: 240, workSharePercent: 50,
        status: "PENDING", shared: true, approvalToken: "demo-lisatyo", decisionName: null, decidedAt: null, createdBy: "Mika Korhonen", createdAt: addDays(today, -1) + "T11:05:00", invoiceNumber: null },
      { id: 133, projectId: 3, title: "Lattiakaivon korotus", description: "Kaato ei riitä nykyisellä kaivon korkeudella.", amount: null, workSharePercent: 100,
        status: "PENDING", shared: false, approvalToken: null, decisionName: null, decidedAt: null, createdBy: "Mika Korhonen", createdAt: today + "T09:40:00", invoiceNumber: null },
    ],
    invoices: [
      invoice({ id: 1, number: "L-1048", status: "SENT", issueDate: addDays(today, -3), dueDate: addDays(today, 11), paymentTerms: COMPANY.paymentTerms, customerId: 1, customerName: "Kallio & Co.", customerType: "COMPANY", projectId: 1, projectName: "Ilmalämpöpumpun asennus", labourNet: 0, materialNet: 6060,
        lines: [line("INSTALMENT", "Maksuerä 1/3: Laitteet toimitettu työmaalle", 6060, 0)] }),
      invoice({ id: 2, number: "L-1047", status: "OVERDUE", issueDate: addDays(today, -30), dueDate: addDays(today, -9), paymentTerms: COMPANY.paymentTerms, customerId: 2, customerName: "Pohjoinen Kulma Oy", customerType: "COMPANY", projectId: 2, projectName: "Sähkötöiden vikakorjaus", labourNet: 960, materialNet: 240 }),
      invoice({ id: 3, number: "L-1046", status: "PAID", issueDate: addDays(today, -12), dueDate: addDays(today, 2), paymentTerms: COMPANY.paymentTerms, customerId: 3, customerName: "Mira Salonen", customerType: "PRIVATE", projectId: 3, projectName: "Terassin vesieristys", labourNet: 1680, materialNet: 399.2 }),
      invoice({ id: 4, number: "L-1045", status: "DRAFT", issueDate: today, dueDate: addDays(today, 14), paymentTerms: COMPANY.paymentTerms, customerId: 4, customerName: "Helsingin Kiinteistöt Oy", customerType: "COMPANY", projectId: 4, projectName: "Toimistokiinteistön huolto", labourNet: 780, materialNet: 120 }),
    ],
  };
}

export const DEMO_USERS = [
  { email: "admin@demo.local", password: "admin123", name: "Emilia Laine", role: "OWNER", tenantId: "1", userId: 1 },
  { email: "field@demo.local", password: "field123", name: "Mika Korhonen", role: "TECHNICIAN", tenantId: "1", userId: 2 },
];
