import { invoiceTexts, paymentTermsIn } from "./invoice-language";
import { COMPANY, householdCredit, money, viitenumero } from "./money";
import type { Company, Invoice, InvoiceLine } from "./types";

/** Obviously fake Finnish IBAN that still passes the ISO 13616 checksum. */
export const DEMO_IBAN = "FI06 0000 0000 0000 00";
export const DEMO_IBAN_NOTE = "Demotili, ei oikea pankkitili";

/** Who the quote or invoice is from. */
export type Seller = {
  name: string;
  businessId: string;
  address: string;
  email: string | null;
  phone: string | null;
  iban: string | null;
  bic: string | null;
};

export function sellerFromCompany(company: Company): Seller {
  return {
    name: company.name,
    businessId: company.businessId,
    address: company.address,
    email: company.email,
    phone: company.phone,
    iban: company.iban,
    bic: company.bic,
  };
}

/**
 * An invoice prints the seller details stored on it when it was issued. Older invoices
 * without them fall back to the company's current details.
 */
export function sellerFromInvoice(invoice: Pick<Invoice, "sellerName" | "sellerBusinessId" | "sellerAddress" | "sellerEmail" | "sellerPhone" | "sellerIban" | "sellerBic">, company: Company | null): Seller {
  if (!invoice.sellerIban && company) return { ...sellerFromCompany(company), name: invoice.sellerName || company.name, businessId: invoice.sellerBusinessId || company.businessId };
  return {
    name: invoice.sellerName,
    businessId: invoice.sellerBusinessId,
    address: invoice.sellerAddress ?? "",
    email: invoice.sellerEmail ?? null,
    phone: invoice.sellerPhone ?? null,
    iban: invoice.sellerIban ?? null,
    bic: invoice.sellerBic ?? null,
  };
}

export const DEMO_SELLER: Seller = sellerFromCompany(COMPANY);

export function isDemoIban(iban: string | null | undefined): boolean {
  return Boolean(iban) && ibanCompact(iban ?? "") === ibanCompact(DEMO_IBAN);
}

export function ibanCompact(value: string): string {
  return value.replace(/\s/g, "").toUpperCase();
}

export function ibanIsValid(value: string): boolean {
  const compact = ibanCompact(value);
  if (!/^FI\d{16}$/.test(compact)) return false;
  const rearranged = compact.slice(4) + compact.slice(0, 4);
  const digits = rearranged.replace(/[A-Z]/g, (char) => String(char.charCodeAt(0) - 55));
  let remainder = 0;
  for (const char of digits) remainder = (remainder * 10 + Number(char)) % 97;
  return remainder === 1;
}

/**
 * Pankkiviivakoodi version 4, 54 digits:
 * version, IBAN without FI, euros, cents, 000, 20-digit reference, due date YYMMDD.
 */
export function virtuaaliviivakoodi(input: { iban: string; amount: number; reference: string; dueDate: string }): string {
  const iban = ibanCompact(input.iban);
  if (!ibanIsValid(iban)) throw new Error("IBAN ei kelpaa");
  const centsTotal = Math.round(money(input.amount) * 100);
  if (centsTotal < 0 || centsTotal > 99999999) throw new Error("Summa ei mahdu viivakoodiin");
  const euros = String(Math.floor(centsTotal / 100)).padStart(6, "0");
  const cents = String(centsTotal % 100).padStart(2, "0");
  const reference = input.reference.replace(/\D/g, "");
  if (reference.length < 2 || reference.length > 20) throw new Error("Viitenumero ei kelpaa viivakoodiin");
  if (!/^\d{4}-\d{2}-\d{2}$/.test(input.dueDate)) throw new Error("Eräpäivä puuttuu");
  const [year, month, day] = input.dueDate.split("-");
  return [
    "4",
    iban.slice(2),
    euros,
    cents,
    "000",
    reference.padStart(20, "0"),
    `${year.slice(2)}${month}${day}`,
  ].join("");
}

export type MoneyRow = { label: string; amount: number; comment?: boolean };

/** An invoice line as one printed row: "Työ: Asennustyö · 4 h × 58,50 €". */
export function lineRow(line: InvoiceLine, hideCodes = false, unitWithVat = false): MoneyRow {
  if (line.kind === "COMMENT") return { label: line.description, amount: 0, comment: true };
  const code = line.productCode && !hideCodes ? `${line.productCode} · ` : "";
  const discount = line.discountPercent ? ` · ale ${Number(line.discountPercent).toLocaleString("fi-FI")} %` : "";
  const quantity = Number(line.quantity);
  const detail = quantity === 1 && (line.unit === "erä" || !line.unit)
    ? ""
    : ` · ${quantity.toLocaleString("fi-FI")} ${line.unit ?? ""} × ${(unitWithVat ? money(Number(line.unitPrice) * 1.255) : Number(line.unitPrice)).toLocaleString("fi-FI", { minimumFractionDigits: 2, maximumFractionDigits: 2 })} €${unitWithVat ? " sis. alv" : ""}`;
  return { label: `${code}${line.description}${detail}${discount}`, amount: money(Number(line.amount)) };
}

export type QuoteSheet = {
  seller: Seller;
  number: string;
  title: string;
  customerName: string;
  customerType: string | null;
  validityDate: string;
  paymentTerms: string;
  rows: MoneyRow[];
  vat: number;
  total: number;
  householdNote: string;
  /** Lisävalinnat: extras the customer may add, with their price with VAT. */
  options?: { title: string; description: string | null; amountWithVat: number; selected: boolean }[];
};

export type InvoiceSheet = {
  seller: Seller;
  number: string;
  customerName: string;
  customerType: string | null;
  projectName: string;
  issueDate: string;
  dueDate: string;
  paymentTerms: string;
  reference: string;
  rows: MoneyRow[];
  vat: number;
  total: number;
  householdNote: string;
  /** Empty when the seller has no valid Finnish IBAN. */
  barcode: string;
  /** fi, sv or en: the customer's invoice language. */
  language?: string;
  vatLabel?: string;
  buyerReference?: string | null;
  extraText?: string | null;
  /** From Asetukset > Laskutusasetukset. */
  lateInterest?: number | null;
  secondAccount?: string | null;
  website?: string | null;
};

export function quoteSheet(input: {
  quoteNumber: string;
  title: string;
  customerName: string | null;
  customerType: string | null;
  validityDate: string;
  paymentTerms: string;
  labourAmount: number;
  materialAmount: number;
  marginPercent: number;
  vat: number;
  totalAmount: number;
  options?: { title: string; description: string | null; amountWithVat: number; selected: boolean }[];
}, seller: Seller = DEMO_SELLER): QuoteSheet {
  const margin = money((input.labourAmount + input.materialAmount) * (input.marginPercent / 100));
  const rows: MoneyRow[] = [
    { label: "Työ, veroton", amount: money(input.labourAmount) },
    { label: "Materiaalit, veroton", amount: money(input.materialAmount) },
  ];
  if (margin > 0) rows.push({ label: `Kate ${input.marginPercent} %`, amount: margin });
  const credit = householdCredit(input.labourAmount, input.customerType === "PRIVATE");
  return {
    seller,
    number: input.quoteNumber,
    title: input.title,
    customerName: input.customerName || "Asiakas",
    customerType: input.customerType,
    validityDate: input.validityDate,
    paymentTerms: input.paymentTerms,
    rows,
    vat: money(input.vat),
    total: money(input.totalAmount),
    options: input.options ?? [],
    householdNote: credit.applies
      ? `Kotitalousvähennysarvio ${credit.estimate.toFixed(2)} €. 40 % työn osuudesta sis. alv (${credit.labourGross.toFixed(2)} €) on ${credit.raw.toFixed(2)} €, josta on vähennetty 150 €:n omavastuu. Katto 2 100 € / henkilö / vuosi (2026). Arvio tästä tarjouksesta, ei veropäätös.`
      : "Kotitalousvähennys koskee vain yksityisasiakkaan työn osuutta.",
  };
}

export function invoiceSheet(input: {
  number: string;
  customerName: string;
  customerType: string | null;
  projectName: string;
  issueDate: string;
  dueDate: string;
  paymentTerms: string;
  reference: string;
  labourNet: number;
  materialNet: number;
  vat: number;
  total: number;
  lines?: InvoiceLine[];
  vatMode?: string;
  buyerReference?: string | null;
  extraText?: string | null;
  status?: string;
  lateInterest?: number | null;
  language?: string | null;
  /** The customer wants unit prices with VAT (households); totals stay as they are. */
  unitPricesWithVat?: boolean;
}, seller: Seller = DEMO_SELLER, options: { hideProductCodes?: boolean; secondIban?: string | null; secondBic?: string | null; website?: string | null } = {}): InvoiceSheet {
  const credit = householdCredit(input.labourNet, input.customerType === "PRIVATE");
  // A draft has no number or reference yet: its preview carries no payment details.
  const draft = input.status === "DRAFT";
  const normalizedReference = draft ? "" : input.reference.replace(/\D/g, "") || viitenumero(input.number);
  return {
    seller,
    number: draft ? "LUONNOS" : input.number,
    customerName: input.customerName,
    customerType: input.customerType,
    projectName: input.projectName,
    issueDate: input.issueDate,
    dueDate: input.dueDate,
    paymentTerms: paymentTermsIn(input.language, input.paymentTerms),
    reference: normalizedReference,
    language: input.language ?? "fi",
    rows: input.lines && input.lines.length > 0
      ? input.lines.map((line) => lineRow(line, options.hideProductCodes, Boolean(input.unitPricesWithVat) && input.vatMode !== "REVERSE_CHARGE"))
      : [
        { label: invoiceTexts(input.language).labour, amount: money(input.labourNet) },
        { label: invoiceTexts(input.language).materials, amount: money(input.materialNet) },
      ],
    vat: money(input.vat),
    total: money(input.total),
    householdNote: input.language === "sv"
      ? (credit.applies ? `Uppskattat hushållsavdrag ${credit.estimate.toFixed(2).replace(".", ",")} € av arbetets andel (2026). Självrisken 150 € dras av en gång per år.` : "")
      : input.language === "en"
        ? (credit.applies ? `Estimated Finnish household tax credit €${credit.estimate.toFixed(2)} on the work share (2026). The €150 deductible applies once a year.` : "")
        : credit.applies
          ? `Kotitalousvähennysarvio ${credit.estimate.toFixed(2)} € työn osuudesta (2026). Omavastuu 150 € vähennetään vain kerran vuodessa.`
          : "Kotitalousvähennys ei koske tätä yritysasiakasta.",
    vatLabel: input.vatMode === "REVERSE_CHARGE" ? invoiceTexts(input.language).reverse : input.language && input.language !== "fi" ? invoiceTexts(input.language).vat : undefined,
    buyerReference: input.buyerReference ?? null,
    extraText: input.extraText ?? null,
    lateInterest: input.lateInterest ?? null,
    secondAccount: options.secondIban ? `IBAN ${options.secondIban.replace(/\s/g, "").replace(/(.{4})/g, "$1 ").trim()}${options.secondBic ? ` · BIC ${options.secondBic}` : ""}` : null,
    website: options.website ?? null,
    barcode: !draft && seller.iban && ibanIsValid(seller.iban)
      ? virtuaaliviivakoodi({ iban: seller.iban, amount: input.total, reference: normalizedReference, dueDate: input.dueDate })
      : "",
  };
}

export { viitenumero };
