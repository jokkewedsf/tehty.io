/**
 * Browser demo of the newest features: bank statement import (with a sample statement for the demo's
 * open invoices), the construction site report, and "Yhdistä puhelin". Mirrors the server's rules in a
 * simple form; the server is the real thing.
 */
import { COMPANY } from "./money";
import { demoPeople, demoTaxNumber } from "./demo-jobi";
import type { DemoDb, Invoice } from "./types";

type Fail = (message: string, status?: number) => never;
type Site = { siteKey: string | null; address: string | null; builderName: string | null; builderBusinessId: string | null; mainContractor: boolean;
  mainContractorName: string | null; mainContractorBusinessId: string | null; totalValue: number | null; start: string | null; end: string | null;
  contracts: { name: string; businessId: string | null; contractValue: number | null; start: string | null; end: string | null; invoicedByMonth: Record<string, number> }[];
  workers: { name: string; taxNumber: string | null; employerName: string | null; employerBusinessId: string | null; start: string | null; end: string | null }[] };
type Recent = { archiveIds: string[]; sites: Record<string, Site> };
type Payment = { archiveId: string; bookingDate: string; amount: number; reference: string | null; payerName: string | null };

function state(db: DemoDb): Recent {
  const holder = db as DemoDb & { recent?: Recent };
  holder.recent ??= { archiveIds: [], sites: {} };
  return holder.recent;
}

const round = (v: number) => Math.round(v * 100) / 100;
const company = (db: DemoDb) => db.company ?? COMPANY;
const normalise = (ref: string | null | undefined) => {
  if (!ref) return null;
  let r = ref.replace(/\s/g, "").toUpperCase();
  if (r.startsWith("RF") && r.length > 4) r = r.slice(4);
  r = r.replace(/^0+/, "");
  return r || null;
};
const validId = (v: string | null | undefined) => {
  if (!v || !/^\d{7}-\d$/.test(v)) return false;
  const w = [7, 9, 10, 5, 8, 4, 2];
  const sum = v.slice(0, 7).split("").reduce((acc, d, i) => acc + Number(d) * w[i], 0);
  const rest = sum % 11;
  if (rest === 1) return false;
  return Number(v[8]) === (rest === 0 ? 0 : 11 - rest);
};
const fiDate = (iso: string | null) => (iso ? `${Number(iso.slice(8, 10))}.${Number(iso.slice(5, 7))}.${iso.slice(0, 4)}` : "");
const csvDataUrl = (text: string) => ({ dataUrl: `data:text/csv;charset=utf-8,${encodeURIComponent(`﻿${text}`)}` });

export function recentRequest(db: DemoDb, method: string, path: string, query: URLSearchParams, body: unknown, role: string, fail: Fail):
  { handled: boolean; result?: unknown } {
  const record = (body ?? {}) as Record<string, unknown>;
  const office = role === "OWNER" || role === "OFFICE";

  // ---- Yhdistä puhelin --------------------------------------------------------------------------
  if (path === "/me/devices/test" && method === "POST") fail("Selaimen demo ei lähetä ilmoituksia; Kenttä-sovelluksessa ilmoitus tulisi puhelimeen.", 409);

  // ---- Bank statements --------------------------------------------------------------------------
  if (path === "/invoices/payments/sample" && method === "GET") {
    if (!office) fail("Maksut kirjaa toimisto.", 403);
    return { handled: true, result: { dataUrl: `data:text/xml;charset=utf-8,${encodeURIComponent(sampleStatement(db))}` } };
  }
  if (path === "/invoices/payments/import" && method === "POST") {
    if (!office) fail("Maksut kirjaa toimisto.", 403);
    const file = record.file as { dataUrl?: string } | undefined;
    if (!file?.dataUrl) fail("Valitse pankin tiliote tai viitesiirtotiedosto.");
    const payments = parse(decode(file!.dataUrl!), fail);
    return { handled: true, result: book(db, payments, query.get("save") === "true") };
  }
  if (path === "/invoices/payments/unmatched") return { handled: true, result: [] };

  // ---- Construction site report -----------------------------------------------------------------
  const site = path.match(/^\/projects\/(\d+)\/construction-site$/);
  if (site) {
    if (!office) fail("Rakentamisilmoituksen tekee toimisto.", 403);
    const id = Number(site[1]);
    if (method === "GET") return { handled: true, result: siteFor(db, id) };
    if (method === "PUT") {
      const next = record as unknown as Site;
      for (const w of next.workers ?? []) if (w.taxNumber && !/^\d{12}$/.test(w.taxNumber.replace(/\s/g, ""))) fail(`${w.name}: veronumerossa on 12 numeroa.`);
      for (const c of next.contracts ?? []) if (c.businessId && !validId(c.businessId)) fail(`${c.name}: Y-tunnus ei kelpaa.`);
      if (next.builderBusinessId && !validId(next.builderBusinessId)) fail("Rakennuttajan Y-tunnus ei kelpaa.");
      const clean = { ...next, contracts: (next.contracts ?? []).filter((c) => c.name?.trim()), workers: (next.workers ?? []).filter((w) => w.name?.trim()) };
      state(db).sites[String(id)] = clean;
      return { handled: true, result: clean };
    }
  }
  const report = path.match(/^\/projects\/(\d+)\/construction-report(\.csv)?$/);
  if (report && method === "GET") {
    if (!office) fail("Rakentamisilmoituksen tekee toimisto.", 403);
    const month = query.get("month") ?? "";
    if (!/^\d{4}-\d{2}$/.test(month)) fail("Kuukausi muodossa VVVV-KK.");
    const r = buildReport(db, Number(report[1]), month);
    return { handled: true, result: report[2] ? csvDataUrl(csv(r)) : r };
  }
  return { handled: false };
}

// ---- Bank statements ------------------------------------------------------------------------------

function decode(dataUrl: string): string {
  const [head, data] = dataUrl.split(",", 2);
  if (head.includes(";base64")) {
    const bin = atob(data);
    const bytes = Uint8Array.from(bin, (c) => c.charCodeAt(0));
    const text = new TextDecoder("utf-8").decode(bytes);
    return text.includes("�") ? new TextDecoder("iso-8859-1").decode(bytes) : text;
  }
  return decodeURIComponent(data);
}

function parse(text: string, fail: Fail): Payment[] {
  const t = text.replace(/^﻿/, "").trimStart();
  if (t.startsWith("<")) {
    const doc = new DOMParser().parseFromString(t, "application/xml");
    if (doc.getElementsByTagName("parsererror").length) fail("Tiedostoa ei voitu lukea tiliotteena (XML).");
    const child = (el: Element | null, name: string) => (el ? Array.from(el.children).find((c) => c.localName === name) ?? null : null);
    const path = (el: Element | null, ...names: string[]) => names.reduce<Element | null>((acc, n) => child(acc, n), el);
    const out: Payment[] = [];
    Array.from(doc.getElementsByTagNameNS("*", "Ntry")).forEach((entry, i) => {
      if (child(entry, "CdtDbtInd")?.textContent !== "CRDT") return;
      const booked = (path(entry, "BookgDt", "Dt")?.textContent ?? new Date().toISOString()).slice(0, 10);
      const entryRef = child(entry, "AcctSvcrRef")?.textContent ?? null;
      const amount = Number(child(entry, "Amt")?.textContent ?? 0);
      const tx = path(entry, "NtryDtls", "TxDtls");
      out.push({ archiveId: entryRef ?? `camt-${booked}-${amount}-${i}`, bookingDate: booked, amount,
        reference: path(tx, "RmtInf", "Strd", "CdtrRefInf", "Ref")?.textContent?.trim() ?? null,
        payerName: path(tx, "RltdPties", "Dbtr", "Nm")?.textContent?.trim() ?? null });
    });
    return out;
  }
  const out: Payment[] = [];
  for (const raw of t.split(/\r?\n/)) {
    const line = raw.replace(/\s+$/, "");
    if (line[0] !== "3" && line[0] !== "5") continue;
    if (line.length < 87) fail("Viitesiirtotiedoston rivi on liian lyhyt.");
    const d = line.slice(15, 21);
    const amount = Number(line.slice(77, 87)) / 100 * (line[87] === "1" ? -1 : 1);
    out.push({ archiveId: line.slice(27, 43).trim() || `ktl-${out.length}`, bookingDate: `20${d.slice(0, 2)}-${d.slice(2, 4)}-${d.slice(4, 6)}`, amount,
      reference: line.slice(43, 63).trim().replace(/^0+/, "") || null, payerName: line.slice(63, 75).trim() || null });
  }
  if (!out.length) fail("Tiedostoa ei tunnistettu. Tuo pankin tiliote (camt.053 / camt.054, XML) tai viitesiirtotiedosto.");
  return out;
}

function book(db: DemoDb, payments: Payment[], save: boolean) {
  const s = state(db);
  const seen = new Set(s.archiveIds);
  const paidSoFar = new Map<number, number>();
  let matched = 0, paid = 0, unknown = 0, duplicates = 0, matchedAmount = 0;
  const rows = payments.map((p) => {
    const base = { archiveId: p.archiveId, bookingDate: p.bookingDate, amount: p.amount, reference: p.reference, payerName: p.payerName };
    if (seen.has(p.archiveId)) { duplicates++; return { ...base, invoiceId: null, invoiceNumber: null, customerName: null, invoiceTotal: null, paidAfter: null, outcome: "DUPLICATE" }; }
    seen.add(p.archiveId);
    const invoice = db.invoices.find((i) => normalise(i.reference) === normalise(p.reference));
    if (!invoice || invoice.status === "DRAFT") {
      unknown++;
      return { ...base, invoiceId: null, invoiceNumber: invoice?.number ?? null, customerName: null, invoiceTotal: null, paidAfter: null, outcome: invoice ? "NOT_SENT" : "UNKNOWN" };
    }
    const before = paidSoFar.get(invoice.id) ?? invoice.paidAmount ?? (invoice.status === "PAID" ? invoice.total : 0);
    const after = round(before + p.amount);
    paidSoFar.set(invoice.id, after);
    const outcome = p.amount < 0 ? "CORRECTION" : after === round(invoice.total) ? "PAID" : after < invoice.total ? "PARTIAL" : "OVERPAID";
    matched++;
    matchedAmount = round(matchedAmount + p.amount);
    if (outcome === "PAID" || outcome === "OVERPAID") paid++;
    if (save) apply(invoice, after, p.bookingDate);
    return { ...base, invoiceId: invoice.id, invoiceNumber: invoice.number, customerName: invoice.customerName, invoiceTotal: invoice.total, paidAfter: after, outcome };
  });
  if (save) s.archiveIds = Array.from(seen);
  return { saved: save, rows, matched, paid, unknown, duplicates, matchedAmount };
}

function apply(invoice: Invoice, after: number, date: string) {
  invoice.paidAmount = after;
  if (after >= invoice.total) {
    if (invoice.status !== "PAID") invoice.paidOn = date;
    invoice.status = "PAID";
  }
}

/** A camt.053 statement paying the demo's open invoices: one in full, one half, and a payment with no invoice. */
function sampleStatement(db: DemoDb): string {
  const open = db.invoices.filter((i) => i.status === "SENT" || i.status === "OVERDUE");
  const today = new Date().toISOString().slice(0, 10);
  const stamp = Date.now().toString(36);
  const entries: string[] = [];
  const esc = (v: string) => v.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;");
  const entry = (n: number, amount: number, ref: string, payer: string) =>
    `<Ntry><Amt Ccy="EUR">${amount.toFixed(2)}</Amt><CdtDbtInd>CRDT</CdtDbtInd><Sts>BOOK</Sts><BookgDt><Dt>${today}</Dt></BookgDt><AcctSvcrRef>DEMO-${stamp}-${n}</AcctSvcrRef>`
    + `<NtryDtls><TxDtls><RltdPties><Dbtr><Nm>${esc(payer)}</Nm></Dbtr></RltdPties><RmtInf><Strd><CdtrRefInf><Ref>${esc(ref)}</Ref></CdtrRefInf></Strd></RmtInf></TxDtls></NtryDtls></Ntry>`;
  if (open[0]) entries.push(entry(1, open[0].total, open[0].reference, open[0].customerName));
  if (open[1]) entries.push(entry(2, round(open[1].total / 2), open[1].reference, open[1].customerName));
  entries.push(entry(3, 45, "77777", "Tuntematon Maksaja"));
  return `<?xml version="1.0" encoding="UTF-8"?>\n<Document xmlns="urn:iso:std:iso:20022:tech:xsd:camt.053.001.02"><BkToCstmrStmt><Stmt>${entries.join("")}</Stmt></BkToCstmrStmt></Document>\n`;
}

// ---- Construction site report ---------------------------------------------------------------------

function siteFor(db: DemoDb, projectId: number): Site {
  const saved = state(db).sites[String(projectId)];
  if (saved) return saved;
  const p = db.projects.find((x) => x.id === projectId);
  const c = company(db);
  return { siteKey: null, address: p?.siteAddress ?? null, builderName: p?.clientName ?? null, builderBusinessId: null, mainContractor: true,
    mainContractorName: c.name, mainContractorBusinessId: c.businessId, totalValue: p?.budget ?? null, start: null, end: null, contracts: [], workers: [] };
}

type Report = ReturnType<typeof buildReport>;

function buildReport(db: DemoDb, projectId: number, month: string) {
  const site = siteFor(db, projectId);
  const c = company(db);
  const first = `${month}-01`;
  const last = `${month}-31`;
  const problems: string[] = [];
  const required = site.totalValue == null || site.totalValue > 15000;
  if (!required) problems.push("Rakennushankkeen arvo on enintään 15 000 € (alv 0): ilmoitusvelvollisuutta ei yleensä ole.");
  if (!site.siteKey) problems.push("Työmaan tunniste puuttuu (rakennuttajalta tai pääurakoitsijalta saatu työmaan yksilöivä tunniste).");
  if (!site.address) problems.push("Työmaan osoite puuttuu.");
  if (!site.builderName || !validId(site.builderBusinessId)) problems.push("Rakennuttajan nimi tai Y-tunnus puuttuu tai on virheellinen.");

  const entries = db.timesheets.filter((t) => t.projectId === projectId);
  const byUser = new Map<number, typeof entries>();
  entries.forEach((t) => { const u = t.userId ?? 0; byUser.set(u, [...(byUser.get(u) ?? []), t]); });
  const workers: { name: string; taxNumber: string | null; employerName: string | null; employerBusinessId: string | null; start: string | null; end: string | null; hoursThisMonth: number | null; ownStaff: boolean }[] = [];
  byUser.forEach((list, userId) => {
    const hours = round(list.filter((t) => t.workDate >= first && t.workDate <= last).reduce((a, t) => a + t.totalHours, 0));
    if (!hours) return;
    const name = demoPeople().find((p) => p.id === userId)?.name ?? "Työntekijä";
    const tax = demoTaxNumber(db, userId);
    if (!tax) problems.push(`${name}: veronumero puuttuu (Asetukset > Palkat).`);
    const dates = list.map((t) => t.workDate).sort();
    workers.push({ name, taxNumber: tax, employerName: c.name, employerBusinessId: c.businessId, start: dates[0], end: dates[dates.length - 1], hoursThisMonth: hours, ownStaff: true });
  });
  for (const w of site.workers) {
    if ((w.start && w.start > last) || (w.end && w.end < first)) continue;
    if (!w.taxNumber || !/^\d{12}$/.test(w.taxNumber.replace(/\s/g, ""))) problems.push(`${w.name}: veronumero puuttuu tai on virheellinen.`);
    if (!validId(w.employerBusinessId)) problems.push(`${w.name}: työnantajan Y-tunnus puuttuu tai on virheellinen.`);
    workers.push({ ...w, hoursThisMonth: null, ownStaff: false });
  }
  const contracts = site.contracts
    .filter((k) => ((!k.start || k.start <= last) && (!k.end || k.end >= first)) || k.invoicedByMonth?.[month] != null)
    .map((k) => {
      if (!validId(k.businessId)) problems.push(`${k.name}: aliurakoitsijan Y-tunnus puuttuu tai on virheellinen.`);
      return { name: k.name, businessId: k.businessId, contractValue: k.contractValue, start: k.start, end: k.end, invoicedThisMonth: k.invoicedByMonth?.[month] ?? null };
    });
  if (!workers.length) problems.push("Kuukaudelta ei ole työntekijöitä: ei kirjattuja tunteja eikä käsin lisättyjä työntekijöitä.");
  const [y, m] = month.split("-").map(Number);
  const due = new Date(Date.UTC(y, m + 1, 5)).toISOString().slice(0, 10);
  return { month, dueDate: due, required, site, workers, contracts, problems };
}

function csv(r: Report): string {
  const cell = (v: string | number | null | undefined) => (v == null ? "" : String(v).includes(";") ? `"${String(v).replace(/"/g, '""')}"` : String(v));
  const amount = (v: number | null) => (v == null ? "" : v.toFixed(2).replace(".", ","));
  const lines = [`Ilmoituskuukausi;${r.month}`, `Työmaan tunniste;${cell(r.site.siteKey)}`, `Työmaan osoite;${cell(r.site.address)}`,
    `Rakennuttaja;${cell(r.site.builderName)};${cell(r.site.builderBusinessId)}`, `Pääurakoitsija;${cell(r.site.mainContractorName)};${cell(r.site.mainContractorBusinessId)}`, "",
    "TYÖNTEKIJÄT", "Nimi;Veronumero;Työnantaja;Työnantajan Y-tunnus;Työskentely alkoi;Työskentely päättyi;Tunnit kuukaudessa",
    ...r.workers.map((w) => [cell(w.name), cell(w.taxNumber), cell(w.employerName), cell(w.employerBusinessId), fiDate(w.start), fiDate(w.end),
      w.hoursThisMonth == null ? "" : String(w.hoursThisMonth).replace(".", ",")].join(";")),
    "", "ALIURAKAT", "Aliurakoitsija;Y-tunnus;Urakan arvo (alv 0);Alkoi;Päättyi;Laskutettu kuukaudessa",
    ...r.contracts.map((k) => [cell(k.name), cell(k.businessId), amount(k.contractValue), fiDate(k.start), fiDate(k.end), amount(k.invoicedThisMonth)].join(";"))];
  return lines.join("\n") + "\n";
}
