/** Finnish display formats: 15.12.2026, 3,5 h. Raw ISO values stay in data and form fields. */

/** "2026-12-15" or an ISO time → "15.12.2026"; anything else is shown as it is. */
export function fiDate(value: string | null | undefined): string {
  if (!value) return "";
  const m = /^(\d{4})-(\d{2})-(\d{2})/.exec(value);
  if (!m) return value;
  return `${Number(m[3])}.${Number(m[2])}.${m[1]}`;
}

/** A number with a decimal comma and at most the given decimals: 3.5 → "3,5". */
export function fiNumber(value: number | null | undefined, decimals = 2): string {
  if (value == null || Number.isNaN(value)) return "";
  return value.toLocaleString("fi-FI", { maximumFractionDigits: decimals });
}
