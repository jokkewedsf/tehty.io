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
};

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
  };
}
