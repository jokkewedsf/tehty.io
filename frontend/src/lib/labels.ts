export const statusLabel: Record<string, string> = {
  ACTIVE: "Aktiivinen",
  PLANNING: "Suunnittelu",
  LEAD: "Liidi",
  ON_HOLD: "Pidossa",
  COMPLETED: "Valmis",
  CANCELLED: "Peruttu",
  REQUEST: "Tarjouspyyntö",
  DRAFT: "Luonnos",
  SENT: "Lähetetty",
  ACCEPTED: "Hyväksytty",
  REJECTED: "Hylätty",
  ARCHIVED: "Arkistoitu",
  OVERDUE: "Erääntynyt",
  PAID: "Maksettu",
  NOT_STARTED: "Aloittamatta",
  IN_PROGRESS: "Käynnissä",
  WAITING: "Odottaa",
  LOW: "Matala",
  NORMAL: "Normaali",
  HIGH: "Korkea",
  URGENT: "Kiireellinen",
  COMPANY: "Yritys",
  PRIVATE: "Yksityinen",
  GOVERNMENT: "Julkinen",
  SUBMITTED: "Kirjattu",
  APPROVED: "Hyväksytty",
  REJECTED_TS: "Hylätty",
  SCHEDULED: "Ajoitettu",
  EN_ROUTE: "Matkalla",
  ON_SITE: "Työmaalla",
  DONE: "Valmis",
};

/** The company's own names for job statuses (Asetukset > Työt); set when the settings load. */
let jobStatusNames: Record<string, string> = {};
const JOB_STATUSES = new Set(["LEAD", "PLANNING", "ACTIVE", "ON_HOLD", "COMPLETED", "CANCELLED"]);

export function setJobStatusNames(names: Record<string, string>) {
  jobStatusNames = names ?? {};
}

export function labelStatus(value: string | null | undefined): string {
  if (!value) return "—";
  if (JOB_STATUSES.has(value) && jobStatusNames[value]) return jobStatusNames[value];
  return statusLabel[value] ?? value;
}

export function statusClass(value: string | null | undefined): string {
  const normalized = (value ?? "").toLowerCase().replace(/_/g, "-");
  if (normalized === "active" || normalized === "in-progress" || normalized === "paid") return "active";
  if (normalized === "completed" || normalized === "accepted") return "completed";
  if (normalized === "overdue" || normalized === "urgent" || normalized === "at-risk") return "at-risk";
  return "planning";
}
