import { defaultAgreement, type Agreement } from "./tes";

/** The company's settings (Asetukset), as the server keeps them (CompanySettings). */
export type CompanySettings = {
  invoicing: { secondIban: string | null; secondBic: string | null; website: string | null; lateInterest: number; purchaseMarginPercent: number;
    hideProductCodes: boolean; reminderText: string; tradeNames: string[] };
  time: { roundingMinutes: number; defaultStart: string; defaultEnd: string; lunchMinutes: number; autoLunch: boolean; preventOverlap: boolean;
    requireDescription: boolean; kmExtras: string[] };
  calendar: { dayStart: string; dayEnd: string; categories: { name: string; color: string }[] };
  jobs: { statusLabels: Record<string, string>; hiddenFromTechnicians: string[]; divisions: string[] };
  sms: { dayBeforeReminder: boolean; sender: string | null };
  reviews: { reviewUrl: string | null };
  /** Käyttöoikeudet: what field workers may do beyond their own work; the server enforces each. */
  permissions: { techCreateJobs: boolean; techSeeAllJobs: boolean; techAddMaterials: boolean };
  /** Palkanmaksukausi and liukuman seurantajakso. */
  payroll: { payPeriod: "MONTH" | "TWO_WEEKS" | "WEEK"; payPeriodStart: string | null; flexPeriod: "WEEK" | "MONTH" | "QUARTER" | "YEAR" };
  /** Poissaolo- ja kulukorvauslajit: names, payroll codes and which are in use; own kinds are C1, C2 … */
  kinds: { absences: Kind[]; expenses: Kind[] };
  /** Työehtosopimus: rules for supplements and holiday accrual; template NONE when not in use. */
  agreement: Agreement;
  /** Tarjousten muistutukset: e-mails to the customer when a sent quote has no answer. */
  quoteFollowUp: QuoteFollowUp;
};

export type QuoteFollowUp = { enabled: boolean; firstDays: number; secondDays: number; text: string };

export const DEFAULT_FOLLOW_UP = "Hei! Lähetimme teille tarjouksen. Ehditkö jo katsoa sen? Voit hyväksyä tarjouksen alla olevasta linkistä, "
  + "tai vastata tähän viestiin, jos haluat muuttaa jotain.";

export type Kind = { code: string; label: string; payrollCode: string | null; enabled: boolean };

export const DEFAULT_ABSENCE_KINDS: Kind[] = [
  { code: "SICK", label: "Sairauspoissaolo", payrollCode: null, enabled: true }, { code: "CHILD_SICK", label: "Lapsen sairaus", payrollCode: null, enabled: true },
  { code: "HOLIDAY", label: "Vuosiloma", payrollCode: null, enabled: true }, { code: "TIME_OFF", label: "Vapaa (pekkas/liukuma)", payrollCode: null, enabled: true },
  { code: "UNPAID", label: "Palkaton vapaa", payrollCode: null, enabled: true }, { code: "OTHER", label: "Muu poissaolo", payrollCode: null, enabled: true },
];
export const DEFAULT_EXPENSE_KINDS: Kind[] = [
  { code: "KM", label: "Kilometrikorvaus", payrollCode: null, enabled: true }, { code: "DAILY_FULL", label: "Kokopäiväraha", payrollCode: null, enabled: true },
  { code: "DAILY_PARTIAL", label: "Osapäiväraha", payrollCode: null, enabled: true }, { code: "MEAL", label: "Ateriakorvaus", payrollCode: null, enabled: true },
  { code: "RECEIPT", label: "Kuitti (oma osto)", payrollCode: null, enabled: true },
];

/** The next free own code (C1, C2 …) across both lists. */
export function nextOwnCode(lists: Kind[][]): string {
  const used = new Set(lists.flat().map((kind) => kind.code));
  for (let n = 1; n < 100; n++) if (!used.has(`C${n}`)) return `C${n}`;
  return "C99";
}

export const DEFAULT_REMINDER = "Hei! Laskunne on erääntynyt. Pyydämme maksamaan laskun pikaisesti laskun viitenumeroa käyttäen. Jos olette jo maksaneet laskun, tämä muistutus on aiheeton.";

export function defaultSettings(): CompanySettings {
  return {
    invoicing: { secondIban: null, secondBic: null, website: null, lateInterest: 8, purchaseMarginPercent: 0, hideProductCodes: false, reminderText: DEFAULT_REMINDER, tradeNames: [] },
    time: { roundingMinutes: 0, defaultStart: "08:00", defaultEnd: "16:00", lunchMinutes: 30, autoLunch: false, preventOverlap: false, requireDescription: false,
      kmExtras: ["Peräkärry", "Yli 80 kg kuorma", "Raskas kuorma"] },
    calendar: { dayStart: "07:00", dayEnd: "17:00", categories: [{ name: "Suunnittelu", color: "#14b8a6" }, { name: "Asennustyö", color: "#3b82f6" },
      { name: "Purkutyö", color: "#f59e0b" }, { name: "Rakentaminen", color: "#22c55e" }] },
    jobs: { statusLabels: {}, hiddenFromTechnicians: [], divisions: [] },
    sms: { dayBeforeReminder: false, sender: null },
    reviews: { reviewUrl: null },
    permissions: { techCreateJobs: true, techSeeAllJobs: true, techAddMaterials: true },
    payroll: { payPeriod: "MONTH", payPeriodStart: null, flexPeriod: "MONTH" },
    kinds: { absences: DEFAULT_ABSENCE_KINDS, expenses: DEFAULT_EXPENSE_KINDS },
    agreement: defaultAgreement(),
    quoteFollowUp: { enabled: false, firstDays: 3, secondDays: 7, text: DEFAULT_FOLLOW_UP },
  };
}
