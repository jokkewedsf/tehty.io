"use client";

import { AlertTriangle, ChevronRight, Clock, FileText, Flag, Receipt, Wallet } from "lucide-react";
import type { Invoice, Project, Quote, TimesheetRow } from "@/lib/types";
import { todayIso, addDays } from "@/lib/money";
import { useData } from "@/lib/use-data";
import { workedMinutes, type ClockView } from "./work-clock";

type Item = { key: string; icon: React.ReactNode; text: string; open: string; tone?: "bad" };

/**
 * Vaatii huomiota: the few things to do today, each one tap from where it is done. The office sees
 * approvals, billing, overdue invoices, quote follow-ups and close delivery dates; everyone sees a
 * work clock left running.
 */
export function Attention({ office, onOpen }: { office: boolean; onOpen: (section: string) => void }) {
  const today = todayIso();
  const monthAgo = addDays(today, -31);
  const clock = useData<ClockView>("/clock");
  const hours = useData<TimesheetRow[]>(office ? `/timesheets?from=${monthAgo}&to=${today}` : null);
  const toInvoice = useData<number[]>(office ? "/projects/to-invoice" : null);
  const invoices = useData<Invoice[]>(office ? "/invoices" : null);
  const quotes = useData<Quote[]>(office ? "/quotes" : null);
  const projects = useData<Project[]>(office ? "/projects" : null);
  const absences = useData<{ status: string }[]>(office ? `/workforce/absences?from=${monthAgo}&to=${addDays(today, 90)}` : null);
  const expenses = useData<{ status: string }[]>(office ? `/workforce/expenses?from=${monthAgo}&to=${today}` : null);

  const items: Item[] = [];
  const c = clock.data;
  if (c?.running && workedMinutes(c) > 10 * 60) {
    items.push({ key: "clock", icon: <Clock size={18} />, text: `Työaika on ollut käynnissä yli 10 h (${c.projectCode}). Muista lopettaa.`, open: "Koti", tone: "bad" });
  }
  if (office) {
    const unapproved = (hours.data ?? []).filter((h) => h.status === "SUBMITTED").length;
    if (unapproved) items.push({ key: "hours", icon: <Clock size={18} />, text: `${unapproved} tuntikirjausta odottaa hyväksyntää`, open: "Tunnit" });
    const pending = (absences.data ?? []).filter((a) => a.status === "PENDING").length + (expenses.data ?? []).filter((x) => x.status === "PENDING").length;
    if (pending) items.push({ key: "claims", icon: <Wallet size={18} />, text: `${pending} poissaoloa tai kulukorvausta odottaa hyväksyntää`, open: "Tunnit" });
    const billable = (toInvoice.data ?? []).length;
    if (billable) items.push({ key: "bill", icon: <Receipt size={18} />, text: `${billable} ${billable === 1 ? "työ odottaa" : "työtä odottaa"} laskutusta`, open: "Työt" });
    const overdue = (invoices.data ?? []).filter((i) => i.status === "OVERDUE");
    if (overdue.length) {
      const sum = overdue.reduce((total, i) => total + i.total, 0).toLocaleString("fi-FI", { style: "currency", currency: "EUR" });
      items.push({ key: "overdue", icon: <AlertTriangle size={18} />, text: `${overdue.length} erääntynyttä laskua, yhteensä ${sum}`, open: "Laskut", tone: "bad" });
    }
    const followUps = (quotes.data ?? []).filter((q) => q.followUpDate && q.followUpDate <= today && !["ACCEPTED", "REJECTED", "ARCHIVED"].includes(q.status)).length;
    if (followUps) items.push({ key: "quotes", icon: <FileText size={18} />, text: `${followUps} tarjouksen yhteydenottopäivä on tänään tai mennyt`, open: "Tarjoukset" });
    const due = (projects.data ?? []).filter((p) => p.details?.deliveryDate && p.details.deliveryDate <= addDays(today, 7)
      && p.status !== "COMPLETED" && p.status !== "CANCELLED");
    for (const p of due.slice(0, 3)) {
      const late = p.details!.deliveryDate! < today;
      items.push({ key: `due-${p.id}`, icon: <Flag size={18} />, text: `${p.code} ${p.name}: toimitusaika ${late ? "ylittynyt" : ""} ${new Date(`${p.details!.deliveryDate}T00:00:00`).toLocaleDateString("fi-FI")}`.replace("  ", " "),
        open: "Työt", tone: late ? "bad" : undefined });
    }
  }
  if (items.length === 0) return null;
  return (
    <section className="panel attention" aria-labelledby="attention-title">
      <h2 id="attention-title">Vaatii huomiota</h2>
      <ul>
        {items.map((item) => (
          <li key={item.key}>
            <button type="button" className={item.tone === "bad" ? "attention-row bad" : "attention-row"} onClick={() => onOpen(item.open)}>
              <span className="attention-icon" aria-hidden="true">{item.icon}</span><span>{item.text}</span><ChevronRight size={16} aria-hidden="true" />
            </button>
          </li>
        ))}
      </ul>
    </section>
  );
}
