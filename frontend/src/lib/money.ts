/** Finnish VAT and household-credit helpers shared by the demo and the invoice views. */

import type { Company } from "./types";

export const VAT_RATE = 0.255;
export const VAT_LABEL = "25,5 %";
export const LABOR_RATE = 58.5;
export const PAYMENT_TERMS = "14 päivää netto";
export const HOUSEHOLD_RATE = 0.4;
export const HOUSEHOLD_DEDUCTIBLE = 150;
export const HOUSEHOLD_CAP = 2100;

/** The demo company. Real companies get their details from the API (`/company`). */
export const COMPANY: Company = {
  name: "Nordic Service Oy",
  businessId: "2481563-4",
  streetAddress: "Käenkuja 4",
  postalCode: "00500",
  city: "Helsinki",
  address: "Käenkuja 4, 00500 Helsinki",
  email: "toimisto@nordicservice.fi",
  phone: "010 324 2200",
  iban: "FI06 0000 0000 0000 00",
  bic: null,
  paymentTermDays: 14,
  paymentTerms: PAYMENT_TERMS,
};

/** Payment terms as printed on documents; matches the backend wording. */
export function paymentTermsText(days: number): string {
  return days === 0 ? "Maksetaan heti" : `${days} päivää netto`;
}

export function money(value: number): number {
  return Math.round((value + Number.EPSILON) * 100) / 100;
}

export function formatEuro(value: number | null | undefined): string {
  return `${money(value ?? 0).toLocaleString("fi-FI", { minimumFractionDigits: 2, maximumFractionDigits: 2 })} €`;
}

/** Finnish viitenumero: weights 7, 3, 1 from the right, check digit appended. */
export function viitenumero(base: string): string {
  const digits = base.replace(/\D/g, "");
  const weights = [7, 3, 1];
  let sum = 0;
  for (let i = 0; i < digits.length; i += 1) {
    sum += Number(digits[digits.length - 1 - i]) * weights[i % 3];
  }
  const check = (10 - (sum % 10)) % 10;
  return `${digits}${check}`;
}

export function formatViite(value: string): string {
  const digits = value.replace(/\D/g, "");
  const parts: string[] = [];
  let rest = digits;
  while (rest.length > 5) {
    parts.unshift(rest.slice(-5));
    rest = rest.slice(0, -5);
  }
  if (rest) parts.unshift(rest);
  return parts.join(" ");
}

export function quoteTotals(labour: number, material: number, marginPercent = 0) {
  const labourAmount = money(labour);
  const materialAmount = money(material);
  const subtotal = money(labourAmount + materialAmount);
  const margin = money(subtotal * (marginPercent / 100));
  const net = money(subtotal + margin);
  const vat = money(net * VAT_RATE);
  const totalAmount = money(net + vat);
  return { labourAmount, materialAmount, subtotal, margin, vat, totalAmount, marginPercent };
}

export type HouseholdCredit = {
  applies: boolean;
  labourGross: number;
  raw: number;
  estimate: number;
};

/** 2026–2027: 40% of VAT-inclusive labour, minus the 150 € annual deductible, capped at 2 100 €. */
export function householdCredit(labourNet: number, isPrivate: boolean): HouseholdCredit {
  if (!isPrivate || labourNet <= 0) {
    return { applies: false, labourGross: 0, raw: 0, estimate: 0 };
  }
  const labourGross = money(labourNet * (1 + VAT_RATE));
  const raw = money(labourGross * HOUSEHOLD_RATE);
  const afterDeductible = Math.max(0, money(raw - HOUSEHOLD_DEDUCTIBLE));
  return {
    applies: true,
    labourGross,
    raw,
    estimate: Math.min(HOUSEHOLD_CAP, afterDeductible),
  };
}

export function addDays(isoDate: string, days: number): string {
  const date = new Date(`${isoDate}T00:00:00`);
  date.setDate(date.getDate() + days);
  return date.toISOString().slice(0, 10);
}

/**
 * Today's date in the user's local time zone ("2026-12-13"). toISOString() would give the
 * UTC date, which in Finland is still yesterday until 02:00 (03:00 in summer).
 */
export function todayIso(now: Date = new Date()): string {
  return `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, "0")}-${String(now.getDate()).padStart(2, "0")}`;
}
