import { TECHNICIANS } from "./schedule";
import { BUILTIN_FORMS } from "./builtin-forms";
import type { BillingStatusPart, DemoDb, DemoJobHub, EconomyPart, FormField, FormTemplate, JobBillingStatus, JobEconomy, JobForm, Project, PurchaseOrder } from "./types";

/** The browser demo's job hub: the same rules as JobHub on the server, kept in the demo data. */

type Fail = (message: string, status?: number) => never;
type NextId = () => number;

const ME = { id: 1, name: "Demo Käyttäjä" };
const SIGNATURE = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAMgAAAAyCAAAAAA8Oss9AAABKElEQVR42u2YWQ6DMAxE5yS+/y1bqVKXFK9J3CI0+QPk5ZExscHtIgsEIQhBCEIQghCEIAQhCEGqS0QuACLPVTY6FYh8rAmj04C80qnkJVP0nSBjJsm03kY+SQEU6ZdnP/SuE0am99KeYakAtLtx2IOR4aYkPxSknIn/uF3+UB+cj+EyJEgXwDeLOJIInAb6Vd5aTIKKBiS5325Qr9oc1xEJZjQQydZ/ltFxvXVAviQNidVIYsNJU1Q51jqvFqcuyOqBa+5mV2OKrl7W0Hlbi422nlw9P/uGBbTNFtph3Tj2oG9GUhqBxgEO28vciLnN7dBdqCC7R50h5ka3rxQHl1icV388PtkdAKammL8NtHZ30f47qINDkyr/axGEIAQhCEEIQhCC9K07yR4QgOtz7YwAAAAASUVORK5CYII=";

function seed(db: DemoDb, nextId: NextId): DemoJobHub {
  const hub: DemoJobHub = { contacts: [], diary: [], signoffs: [], complaints: [], costs: [], files: [] };
  const today = new Date();
  const day = (offset: number) => new Date(today.getTime() - offset * 86400000).toISOString().slice(0, 10);
  const active = db.projects.filter((project) => project.status === "ACTIVE").slice(0, 2);
  active.forEach((project, index) => {
    hub.contacts.push(
      { id: nextId(), projectId: project.id, name: index === 0 ? "Isännöitsijä Ilona Mäkelä" : "Asukas Aatu Virtanen", role: index === 0 ? "Isännöitsijä" : "Asukas", phone: "040 123 4567", email: index === 0 ? "ilona@isannointi.example" : null },
      { id: nextId(), projectId: project.id, name: "Huoltomies Pekka", role: "Huoltoyhtiö", phone: "050 765 4321", email: null },
    );
    hub.diary.push(
      { id: nextId(), projectId: project.id, date: day(1), weather: "Pilvistä, -2 °C", workers: `${TECHNICIANS[0].name}, ${TECHNICIANS[1].name}`, workDone: "Vanhat putket purettu, uudet runkolinjat asennettu.", deviations: null, authorName: TECHNICIANS[0].name, updatedAt: new Date().toISOString() },
      { id: nextId(), projectId: project.id, date: day(2), weather: "Lunta, -6 °C", workers: TECHNICIANS[0].name, workDone: "Työmaan suojaukset ja purkutyöt.", deviations: "Seinästä löytyi vanha vesivahinko. Kuvat otettu, isännöitsijälle ilmoitettu.", authorName: TECHNICIANS[0].name, updatedAt: new Date().toISOString() },
    );
  });
  if (active[0]) {
    hub.signoffs.push({ id: nextId(), projectId: active[0].id, kind: "INSPECTION", description: "Painekoe tehty, ei vuotoja.", signerName: "Ilona Mäkelä", signatureData: SIGNATURE, signedAt: new Date(today.getTime() - 86400000).toISOString(), recordedByName: TECHNICIANS[0].name });
    hub.complaints.push({ id: nextId(), projectId: active[0].id, title: "Lattiakaivon kansi heiluu", description: "Asukas huomasi kannen heiluvan suihkun jälkeen.", status: "OPEN", source: "CUSTOMER", reporterName: "Aatu Virtanen", reporterContact: "040 555 1234", resolution: null, createdAt: new Date().toISOString(), resolvedAt: null, files: [] });
    hub.costs.push({ id: nextId(), projectId: active[0].id, date: day(3), costType: "EQUIPMENT", description: "Kuivainvuokra 3 vrk", amount: 180 });
  }
  return hub;
}

function sales(db: DemoDb, projectId: number) {
  const rate = (workTypeId: number) => db.workTypes.find((type) => type.id === workTypeId);
  const hours = db.timesheets.filter((entry) => entry.projectId === projectId);
  const materials = db.jobMaterials.filter((line) => line.projectId === projectId);
  const purchases = (db.purchaseInvoices ?? []).flatMap((invoice) => invoice.allocations).filter((allocation) => allocation.projectId === projectId);
  const extras = (db.extraWorks ?? []).filter((work) => work.projectId === projectId && work.status === "APPROVED" && work.amount !== null);
  const instalments = (db.instalments ?? []).filter((instalment) => instalment.projectId === projectId);
  return { rate, hours, materials, purchases, extras, instalments };
}

function percent(part: number, whole: number) {
  return whole === 0 ? null : Math.round((part / whole) * 100);
}

function round(value: number) {
  return Math.round(value * 100) / 100;
}

function billing(db: DemoDb, project: Project): JobBillingStatus {
  const data = sales(db, project.id);
  const parts: BillingStatusPart[] = [];
  const part = (key: string, label: string, total: number, billed: number) => parts.push({ key, label, total: round(total), billed: round(billed), percent: percent(billed, total) });
  if (project.billingMode === "FIXED_PRICE") {
    part("INSTALMENTS", "Maksuerät", data.instalments.reduce((sum, item) => sum + item.amount, 0), data.instalments.filter((item) => item.invoiceId).reduce((sum, item) => sum + item.amount, 0));
  } else {
    const hourValue = (entry: (typeof data.hours)[number]) => entry.totalHours * (data.rate(entry.workTypeId)?.hourlyRate ?? 0);
    part("HOURS", "Työt", data.hours.reduce((sum, entry) => sum + hourValue(entry), 0), data.hours.filter((entry) => entry.invoiceId || entry.billedOutside).reduce((sum, entry) => sum + hourValue(entry), 0));
    part("MATERIALS", "Materiaalit", data.materials.reduce((sum, line) => sum + line.quantity * line.unitPrice, 0),
      data.materials.filter((line) => line.invoiceId || line.billedOutside).reduce((sum, line) => sum + line.quantity * line.unitPrice, 0));
  }
  const billable = data.purchases.filter((allocation) => allocation.billable);
  const purchaseValue = (allocation: (typeof billable)[number]) => allocation.amount * (1 + (allocation.markupPercent ?? 0) / 100);
  part("PURCHASES", "Ostolaskut", billable.reduce((sum, item) => sum + purchaseValue(item), 0), billable.filter((item) => item.invoiceId || item.billedOutside).reduce((sum, item) => sum + purchaseValue(item), 0));
  part("EXTRA_WORK", "Lisätyöt", data.extras.reduce((sum, item) => sum + (item.amount ?? 0), 0), data.extras.filter((item) => item.invoiceNumber).reduce((sum, item) => sum + (item.amount ?? 0), 0));
  const total = parts.reduce((sum, item) => sum + item.total, 0);
  const billed = parts.reduce((sum, item) => sum + item.billed, 0);
  const unbilled = round(total - billed);
  const last = db.invoices.filter((invoice) => invoice.projectId === project.id).map((invoice) => invoice.issueDate).sort().pop() ?? null;
  return { state: total === 0 ? "NOTHING" : unbilled > 0 ? "TO_BILL" : "BILLED", billingMode: project.billingMode ?? "TIME_AND_MATERIAL", lastInvoiceDate: last, unbilled, percent: percent(billed, total), parts };
}

function economy(db: DemoDb, hub: DemoJobHub, project: Project, withSubJobs: boolean): JobEconomy {
  const children = db.projects.filter((item) => item.parentId === project.id);
  const scope = withSubJobs ? [project, ...children] : [project];
  let value = 0; let labour = 0; let material = 0; let bought = 0; let other = 0; let invoiced = 0;
  for (const job of scope) {
    const data = sales(db, job.id);
    const fixed = job.billingMode === "FIXED_PRICE";
    if (fixed) value += data.instalments.reduce((sum, item) => sum + item.amount, 0);
    for (const entry of data.hours) {
      const type = data.rate(entry.workTypeId);
      labour += entry.totalHours * (type?.costRate ?? 0);
      if (!fixed) value += entry.totalHours * (type?.hourlyRate ?? 0);
    }
    for (const line of data.materials) {
      material += line.quantity * (line.unitCost ?? line.unitPrice * 0.7);
      if (!fixed) value += line.quantity * line.unitPrice;
    }
    for (const allocation of data.purchases) {
      bought += allocation.amount;
      if (allocation.billable) value += allocation.amount * (1 + (allocation.markupPercent ?? 0) / 100);
    }
    value += data.extras.reduce((sum, item) => sum + (item.amount ?? 0), 0);
    for (const cost of hub.costs.filter((item) => item.projectId === job.id)) {
      if (cost.costType === "LABOUR") labour += cost.amount; else if (cost.costType === "MATERIAL") material += cost.amount; else other += cost.amount;
    }
    invoiced += db.invoices.filter((invoice) => invoice.projectId === job.id && invoice.status !== "DRAFT").reduce((sum, invoice) => sum + invoice.subtotal, 0);
  }
  const costs = labour + material + bought + other;
  const parts: EconomyPart[] = [
    { key: "LABOUR", label: "Työtunnit", amount: round(labour), percent: percent(labour, costs) },
    { key: "MATERIAL", label: "Materiaalit", amount: round(material), percent: percent(material, costs) },
    { key: "PURCHASES", label: "Ostolaskut", amount: round(bought), percent: percent(bought, costs) },
    { key: "OTHER", label: "Muut kulut", amount: round(other), percent: percent(other, costs) },
  ];
  return { value: round(value), invoiced: round(invoiced), costs: round(costs), margin: round(value - costs), marginPercent: percent(value - costs, value), parts, includesSubJobs: withSubJobs, subJobs: children.length };
}

function text(value: unknown, max: number, field: string, fail: Fail, required = false) {
  const trimmed = typeof value === "string" ? value.trim() : "";
  if (!trimmed) { if (required) fail(`${field} puuttuu.`); return null; }
  if (trimmed.length > max) fail(`${field} on liian pitkä (enintään ${max} merkkiä).`);
  return trimmed;
}

/** Handles /projects/{id}/(hub|contacts|...) in the browser demo; other paths are left alone. */
export function jobHubRequest(db: DemoDb, method: string, path: string, body: unknown, nextId: NextId, fail: Fail): { handled: boolean; result?: unknown } {
  const match = path.match(/^\/projects\/(\d+)\/(hub|contacts|sub-jobs|diary|signoffs|complaints|complaint-link|costs|files|billing-status|mark-billed|economy|forms|purchase-orders)(?:\/([^/?]+))?(?:\/([^/?]+))?(?:\?(.*))?$/);
  if (!match) return { handled: false };
  const projectId = Number(match[1]);
  const kind = match[2];
  const itemId = match[3] ? Number(match[3]) : null;
  const project = db.projects.find((item) => item.id === projectId) ?? fail("Työtä ei löydy.", 404);
  if (!db.jobHub) db.jobHub = seed(db, nextId);
  const hub = db.jobHub;
  const input = (body ?? {}) as Record<string, unknown>;
  const params = new URLSearchParams(match[5] ?? "");
  const mine = <T extends { projectId: number }>(rows: T[]) => rows.filter((row) => row.projectId === projectId);

  switch (kind) {
    case "hub": {
      const tasks = db.tasks.filter((task) => task.projectId === projectId && task.status !== "CANCELLED");
      const status = billing(db, project);
      const money = economy(db, hub, project, false);
      return { handled: true, result: {
        contacts: mine(hub.contacts).length, subJobs: db.projects.filter((item) => item.parentId === projectId).length,
        files: hub.files.filter((file) => file.projectId === projectId).length, diaryEntries: mine(hub.diary).length, signoffs: mine(hub.signoffs).length,
        complaintsOpen: mine(hub.complaints).filter((item) => item.status === "OPEN" || item.status === "IN_PROGRESS").length,
        tasksDone: tasks.filter((task) => task.status === "COMPLETED").length, tasksTotal: tasks.length,
        unbilled: status.unbilled, marginPercent: money.value === 0 ? null : money.marginPercent, billingState: status.state,
        formsDone: (hub.forms ?? []).filter((form) => form.projectId === projectId && form.status === "DONE").length,
        formsTotal: (hub.forms ?? []).filter((form) => form.projectId === projectId).length,
        ordersOpen: (hub.orders ?? []).filter((order) => order.projectId === projectId && ["DRAFT", "SENT", "CONFIRMED"].includes(order.status)).length,
      } };
    }
    case "contacts": {
      if (method === "GET") return { handled: true, result: mine(hub.contacts) };
      if (method === "POST") {
        const email = text(input.email, 320, "Sähköposti", fail);
        if (email && !/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(email)) fail("Tarkista sähköpostiosoite.");
        const row = { id: nextId(), projectId, name: text(input.name, 120, "Nimi", fail, true)!, role: text(input.role, 80, "Rooli", fail), phone: text(input.phone, 40, "Puhelin", fail), email };
        hub.contacts.push(row);
        return { handled: true, result: row };
      }
      if (method === "DELETE") { hub.contacts = hub.contacts.filter((row) => row.id !== itemId); return { handled: true, result: undefined }; }
      break;
    }
    case "sub-jobs": {
      if (method === "GET") return { handled: true, result: db.projects.filter((item) => item.parentId === projectId).map((item) => ({ id: item.id, code: item.code, name: item.name, status: item.status, progressPercent: item.progressPercent })) };
      if (method === "POST") {
        if (project.parentId) fail("Alatyölle ei voi lisätä omia alatöitä.");
        const id = nextId();
        const number = Math.max(1000, ...db.projects.map((item) => Number(item.code.replace(/\D/g, "")) || 0)) + 1;
        const child: Project = { ...project, id, code: `TY-${number}`, name: text(input.name, 255, "Nimi", fail, true)!, status: "PLANNING", progressPercent: 0, budget: 0,
          technicianId: null, scheduledStart: null, scheduledEnd: null, visitStatus: null, fieldNotes: null, checklist: [], photos: [], signatureName: null, signatureData: null, signedAt: null,
          parentId: project.id, parentCode: project.code, parentName: project.name };
        db.projects.push(child);
        return { handled: true, result: { id, code: child.code, name: child.name, status: child.status, progressPercent: 0 } };
      }
      break;
    }
    case "diary": {
      if (method === "GET" && itemId === null) return { handled: true, result: mine(hub.diary).sort((a, b) => b.date.localeCompare(a.date)) };
      if (method === "GET" && match[3] === "suggestion") {
        const date = params.get("date") ?? new Date().toISOString().slice(0, 10);
        const entries = db.timesheets.filter((entry) => entry.projectId === projectId && entry.workDate === date);
        const names = [...new Set(entries.map((entry) => TECHNICIANS.find((tech) => tech.id === entry.userId)?.name).filter(Boolean))];
        return { handled: true, result: { date, workers: names.join(", "), hours: entries.reduce((sum, entry) => sum + entry.totalHours, 0),
          workDone: [...new Set(entries.map((entry) => entry.description).filter(Boolean))].join("\n"), materials: "" } };
      }
      if (method === "POST") {
        const date = typeof input.date === "string" && input.date ? input.date : new Date().toISOString().slice(0, 10);
        const workDone = text(input.workDone, 4000, "Tehdyt työt", fail);
        const deviations = text(input.deviations, 4000, "Poikkeamat", fail);
        if (!workDone && !deviations) fail("Kirjoita tehdyt työt tai poikkeamat.");
        const existing = hub.diary.find((row) => row.projectId === projectId && row.date === date);
        const row = { id: existing?.id ?? nextId(), projectId, date, weather: text(input.weather, 200, "Sää", fail), workers: text(input.workers, 500, "Työntekijät", fail),
          workDone, deviations, authorName: ME.name, updatedAt: new Date().toISOString() };
        hub.diary = [...hub.diary.filter((item) => item.id !== row.id), row];
        return { handled: true, result: row };
      }
      if (method === "DELETE") { hub.diary = hub.diary.filter((row) => row.id !== itemId); return { handled: true, result: undefined }; }
      break;
    }
    case "signoffs": {
      if (method === "GET") return { handled: true, result: mine(hub.signoffs).sort((a, b) => b.signedAt.localeCompare(a.signedAt)) };
      if (method === "POST") {
        if (typeof input.signatureData !== "string" || !input.signatureData.startsWith("data:image/png;base64,")) fail("Allekirjoitus puuttuu.");
        const row = { id: nextId(), projectId, kind: (input.kind as "HANDOVER") ?? "HANDOVER", description: text(input.description, 2000, "Kuvaus", fail),
          signerName: text(input.signerName, 120, "Nimenselvennys", fail, true)!, signatureData: String(input.signatureData), signedAt: new Date().toISOString(), recordedByName: ME.name };
        hub.signoffs.push(row);
        return { handled: true, result: row };
      }
      if (method === "DELETE") { hub.signoffs = hub.signoffs.filter((row) => row.id !== itemId); return { handled: true, result: undefined }; }
      break;
    }
    case "complaints": {
      if (method === "GET") return { handled: true, result: mine(hub.complaints).sort((a, b) => b.createdAt.localeCompare(a.createdAt)) };
      if (method === "POST") {
        const row = { id: nextId(), projectId, title: text(input.title, 200, "Otsikko", fail, true)!, description: text(input.description, 4000, "Kuvaus", fail),
          status: "OPEN" as const, source: "STAFF" as const, reporterName: text(input.reporterName, 120, "Nimi", fail), reporterContact: text(input.reporterContact, 320, "Yhteystieto", fail),
          resolution: null, createdAt: new Date().toISOString(), resolvedAt: null, files: [] };
        hub.complaints.push(row);
        return { handled: true, result: row };
      }
      if (method === "PUT") {
        const row = hub.complaints.find((item) => item.id === itemId && item.projectId === projectId) ?? fail("Reklamaatiota ei löydy.", 404);
        const status = input.status as typeof row.status | undefined;
        const resolution = text(input.resolution, 4000, "Ratkaisu", fail);
        if (status) {
          const closing = status === "RESOLVED" || status === "REJECTED";
          if (closing && !resolution && !row.resolution) fail("Kirjoita, miten reklamaatio ratkaistiin.");
          row.status = status;
          row.resolvedAt = closing ? new Date().toISOString() : null;
        }
        if (resolution) row.resolution = resolution;
        return { handled: true, result: row };
      }
      break;
    }
    case "complaint-link":
      return fail("Asiakkaan reklamaatiolinkki toimii vain oikeassa palvelussa, ei selaimen demossa.");
    case "costs": {
      if (method === "GET") return { handled: true, result: mine(hub.costs).sort((a, b) => b.date.localeCompare(a.date)) };
      if (method === "POST") {
        const amount = Number(input.amount);
        if (!(amount > 0)) fail("Summan on oltava yli 0 €.");
        const row = { id: nextId(), projectId, date: typeof input.date === "string" && input.date ? input.date : new Date().toISOString().slice(0, 10),
          costType: String(input.costType ?? "OTHER"), description: text(input.description, 300, "Kuvaus", fail, true)!, amount: round(amount) };
        hub.costs.push(row);
        return { handled: true, result: row };
      }
      if (method === "DELETE") { hub.costs = hub.costs.filter((row) => row.id !== itemId); return { handled: true, result: undefined }; }
      break;
    }
    case "files": {
      if (method === "GET" && itemId === null) return { handled: true, result: hub.files.filter((file) => file.projectId === projectId).map((file) => ({ ...file, dataUrl: undefined })) };
      if (method === "GET") {
        const file = hub.files.find((item) => item.id === itemId && item.projectId === projectId) ?? fail("Tiedostoa ei löydy.", 404);
        return { handled: true, result: { dataUrl: file.dataUrl } };
      }
      if (method === "POST") {
        const upload = input.file as { name: string; type: string; size: number; dataUrl: string } | undefined;
        if (!upload) fail("Tiedosto puuttuu.");
        const total = hub.files.reduce((sum, file) => sum + file.sizeBytes, 0);
        if (total + upload!.size > 3_000_000) fail("Selaimen demon tiedostotila on täynnä. Poista tiedostoja tai palauta demotiedot.");
        const row = { id: nextId(), projectId, complaintId: null, folder: typeof input.folder === "string" && input.folder ? input.folder : "Yleiset", fileName: upload!.name,
          contentType: upload!.type, sizeBytes: upload!.size, uploadedByName: ME.name, createdAt: new Date().toISOString(), dataUrl: upload!.dataUrl };
        hub.files.push(row);
        return { handled: true, result: { ...row, dataUrl: undefined } };
      }
      if (method === "DELETE") { hub.files = hub.files.filter((row) => row.id !== itemId); return { handled: true, result: undefined }; }
      break;
    }
    case "billing-status":
      return { handled: true, result: billing(db, project) };
    case "mark-billed": {
      let marked = 0;
      if (project.billingMode !== "FIXED_PRICE") {
        for (const entry of db.timesheets) if (entry.projectId === projectId && !entry.invoiceId && !entry.billedOutside) { entry.billedOutside = true; marked++; }
        for (const line of db.jobMaterials) if (line.projectId === projectId && !line.invoiceId && !line.billedOutside) { line.billedOutside = true; marked++; }
      }
      for (const invoice of db.purchaseInvoices ?? []) for (const allocation of invoice.allocations) {
        if (allocation.projectId === projectId && allocation.billable && !allocation.invoiceId && !allocation.billedOutside) { allocation.billedOutside = true; marked++; }
      }
      return { handled: true, result: { marked } };
    }
    case "economy":
      return { handled: true, result: economy(db, hub, project, params.get("includeSubJobs") === "true") };
    case "purchase-orders": {
      hub.orders ??= [];
      const action = match[4];
      const mineOrders = hub.orders.filter((order) => order.projectId === projectId);
      const build = (order: PurchaseOrder | null) => {
        const supplierName = text(input.supplierName, 160, "Toimittaja", fail, true)!;
        const email = text(input.supplierEmail, 320, "Sähköposti", fail);
        if (email && !/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(email)) fail("Tarkista toimittajan sähköposti.");
        const rows = (Array.isArray(input.lines) ? input.lines : []) as { materialId?: number | null; description?: string | null; quantity?: number; unit?: string | null; unitPrice?: number | null }[];
        if (!rows.length) fail("Lisää tilaukselle vähintään yksi rivi.");
        const lines = rows.map((row, index) => {
          const material = row.materialId ? db.materials.find((item) => item.id === Number(row.materialId)) : undefined;
          const description = (row.description ?? "").trim() || (material ? `${material.sku} ${material.name}` : "");
          if (!description) fail("Jokaisella rivillä pitää olla tuote tai kuvaus.");
          if (!(Number(row.quantity) > 0)) fail(`Määrän on oltava yli 0: ${description}`);
          const unitPrice = row.unitPrice ?? material?.purchasePrice ?? null;
          return { id: index + 1, materialId: material?.id ?? null, description, quantity: Number(row.quantity), unit: row.unit ?? null, unitPrice,
            total: unitPrice === null ? null : round(unitPrice * Number(row.quantity)) };
        });
        const used = hub.orders!.map((item) => Number(item.number.replace(/\D/g, "")) || 0);
        const result: PurchaseOrder = {
          id: order?.id ?? nextId(), projectId, number: order?.number ?? `TIL-${Math.max(1000, ...used) + 1}`, supplierName, supplierEmail: email,
          deliveryAddress: text(input.deliveryAddress, 300, "Toimitusosoite", fail) ?? project.siteAddress, deliveryDate: text(input.deliveryDate, 10, "Päivä", fail),
          notes: text(input.notes, 2000, "Lisätiedot", fail), status: "DRAFT", total: round(lines.reduce((sum, line) => sum + (line.total ?? 0), 0)), lines,
          purchaseInvoiceId: null, purchaseInvoiceNumber: null, invoicedNet: null, difference: null, createdByName: ME.name, sentAt: null, receivedAt: null,
          createdAt: order?.createdAt ?? new Date().toISOString(),
        };
        return result;
      };
      if (method === "GET") return { handled: true, result: [...mineOrders].sort((a, b) => b.createdAt.localeCompare(a.createdAt)) };
      if (method === "POST" && itemId === null) { const order = build(null); hub.orders.push(order); return { handled: true, result: order }; }
      const order = mineOrders.find((item) => item.id === itemId) ?? fail("Tilausta ei löydy.", 404);
      if (method === "PUT" && !action) {
        if (order.status !== "DRAFT") fail("Lähetettyä tilausta ei voi enää muuttaa. Peru se ja tee uusi.", 409);
        Object.assign(order, build(order));
        return { handled: true, result: order };
      }
      if (method === "POST" && action === "send") {
        if (order.status !== "DRAFT") fail("Tilaus on jo lähetetty.", 409);
        order.status = "SENT"; order.sentAt = new Date().toISOString();
        return { handled: true, result: order };
      }
      if (method === "POST" && action === "status") {
        const status = String(input.status ?? "");
        if (status === "CONFIRMED" && order.status !== "SENT") fail("Vahvista vasta lähetetty tilaus.", 409);
        if (status !== "CONFIRMED" && status !== "CANCELLED") fail("Tuntematon tila.");
        order.status = status as PurchaseOrder["status"];
        return { handled: true, result: order };
      }
      if (method === "POST" && action === "receive") {
        if (order.status !== "SENT" && order.status !== "CONFIRMED") fail("Vastaanota vain lähetetty tilaus.", 409);
        let freeText = 0;
        for (const line of order.lines) {
          const material = line.materialId ? db.materials.find((item) => item.id === line.materialId) : undefined;
          if (material) {
            db.jobMaterials.push({ id: nextId(), projectId, materialId: material.id, name: material.name, sku: material.sku, quantity: line.quantity,
              unitPrice: material.salesPrice, unitCost: line.unitPrice ?? material.purchasePrice, budgetLineId: null, budgetLineCode: null, invoiceId: null });
          } else freeText += (line.unitPrice ?? 0) * line.quantity;
        }
        if (freeText > 0) hub.costs.push({ id: nextId(), projectId, date: new Date().toISOString().slice(0, 10), costType: "MATERIAL", description: `Tilaus ${order.number}, ${order.supplierName}`, amount: round(freeText) });
        order.status = "RECEIVED"; order.receivedAt = new Date().toISOString();
        return { handled: true, result: order };
      }
      if (method === "PUT" && action === "invoice") {
        const invoice = input.purchaseInvoiceId ? (db.purchaseInvoices ?? []).find((item) => item.id === Number(input.purchaseInvoiceId)) ?? fail("Ostolaskua ei löydy.") : null;
        order.purchaseInvoiceId = invoice?.id ?? null; order.purchaseInvoiceNumber = invoice?.invoiceNumber ?? null;
        order.invoicedNet = invoice?.netAmount ?? null; order.difference = invoice ? round(invoice.netAmount - order.total) : null;
        return { handled: true, result: order };
      }
      if (method === "DELETE") {
        if (order.status !== "DRAFT") fail("Vain luonnoksen voi poistaa. Peru lähetetty tilaus.", 409);
        hub.orders = hub.orders.filter((item) => item.id !== order.id);
        return { handled: true, result: undefined };
      }
      break;
    }
    case "forms": {
      hub.forms ??= [];
      const action = match[4];
      if (method === "GET") return { handled: true, result: hub.forms.filter((form) => form.projectId === projectId).sort((a, b) => b.updatedAt.localeCompare(a.updatedAt)) };
      if (method === "POST" && itemId === null) {
        const template = templates(hub).find((item) => item.key === input.templateKey) ?? fail("Lomakepohjaa ei löydy.", 404);
        const form = { id: nextId(), projectId, templateKey: template.key, name: template.name, status: "DRAFT" as const, fields: template.fields, values: {},
          createdByName: ME.name, updatedByName: ME.name, completedAt: null, updatedAt: new Date().toISOString(), missing: [] as string[] };
        form.missing = missing(form.fields, form.values);
        hub.forms.push(form);
        return { handled: true, result: form };
      }
      const form = hub.forms.find((item) => item.id === itemId && item.projectId === projectId) ?? fail("Lomaketta ei löydy.", 404);
      if (method === "PUT") {
        for (const [key, value] of Object.entries(input)) {
          if (!form.fields.some((field) => field.key === key)) fail(`Tuntematon kenttä: ${key}`);
          const field = form.fields.find((item) => item.key === key)!;
          if (value === null || value === "" || (Array.isArray(value) && value.length === 0)) { delete form.values[key]; continue; }
          if (field.type === "number") {
            const number = Number(String(value).replace(",", "."));
            if (!Number.isFinite(number)) fail(`${field.label}: kirjoita luku.`);
            form.values[key] = number;
          } else if (field.type === "choice" && !(field.options ?? []).includes(String(value))) fail(`${field.label}: valitse jokin vaihtoehdoista.`);
          else form.values[key] = value;
        }
        form.missing = missing(form.fields, form.values);
        form.updatedAt = new Date().toISOString();
        return { handled: true, result: form };
      }
      if (method === "POST" && action === "complete") {
        if (form.missing.length) fail(`Täytä vielä: ${form.missing.join(", ")}.`);
        form.status = "DONE"; form.completedAt = new Date().toISOString();
        return { handled: true, result: form };
      }
      if (method === "POST" && action === "reopen") { form.status = "DRAFT"; form.completedAt = null; return { handled: true, result: form }; }
      if (method === "DELETE") { hub.forms = hub.forms.filter((item) => item.id !== form.id); return { handled: true, result: undefined }; }
      break;
    }
  }
  return fail("Tuntematon pyyntö.", 404);
}

function missing(fields: FormField[], values: Record<string, unknown>) {
  return fields.filter((field) => field.required && field.type !== "heading").filter((field) => {
    const value = values[field.key];
    return value === undefined || value === null || value === "" || (Array.isArray(value) && value.length === 0);
  }).map((field) => field.label);
}

function templates(hub: DemoJobHub): FormTemplate[] {
  return [...(hub.formTemplates ?? []), ...BUILTIN_FORMS];
}

/** /form-templates in the browser demo. */
export function formTemplateRequest(db: DemoDb, method: string, path: string, body: unknown, nextId: NextId, fail: Fail): { handled: boolean; result?: unknown } {
  const match = path.match(/^\/form-templates(?:\/(\d+))?$/);
  if (!match) return { handled: false };
  db.jobHub ??= seed(db, nextId);
  const hub = db.jobHub;
  hub.formTemplates ??= [];
  const input = (body ?? {}) as { name?: string; description?: string; fields?: FormField[] };
  if (method === "GET") return { handled: true, result: templates(hub) };
  if (method === "DELETE") { hub.formTemplates = hub.formTemplates.filter((item) => item.key !== `company:${match[1]}`); return { handled: true, result: undefined }; }
  const name = text(input.name, 120, "Lomakkeen nimi", fail, true)!;
  const fields = (input.fields ?? []).map((field, index) => ({ ...field, key: field.key || `f${index + 1}`, label: (field.label ?? "").trim() }));
  if (!fields.length) fail("Lisää lomakkeelle vähintään yksi kenttä.");
  if (fields.some((field) => !field.label)) fail("Jokaisella kentällä pitää olla nimi.");
  if (fields.some((field) => field.type === "choice" && (field.options ?? []).length < 2)) fail("Valintakentällä pitää olla vähintään kaksi vaihtoehtoa.");
  const key = match[1] ? `company:${match[1]}` : `company:${nextId()}`;
  const template: FormTemplate = { key, name, industry: "OMA", description: text(input.description, 500, "Kuvaus", fail), builtIn: false, fields };
  hub.formTemplates = [...hub.formTemplates.filter((item) => item.key !== key), template];
  return { handled: true, result: template };
}

export type { JobForm };
