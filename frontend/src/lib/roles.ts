/** A user's role in their company. Mirrors the backend's Role enum. */
export type Role = "OWNER" | "OFFICE" | "TECHNICIAN" | "READ_ONLY";

export const ROLE_LABEL: Record<Role, string> = {
  OWNER: "Omistaja",
  OFFICE: "Toimisto",
  TECHNICIAN: "Asentaja",
  READ_ONLY: "Vain luku",
};

export const ROLE_HINT: Record<Role, string> = {
  OWNER: "Kaikki, myös käyttäjät ja yrityksen tiedot",
  OFFICE: "Tarjoukset, työt, laskutus ja raportit",
  TECHNICIAN: "Oma päivä, tunnit, materiaalit ja kuvat",
  READ_ONLY: "Näkee toimiston tiedot, ei voi muuttaa mitään. Maksuton – sopii kirjanpitäjälle",
};

/** Roles from before the four-role model, kept in older sessions. */
const LEGACY: Record<string, Role> = { ADMIN: "OWNER", FIELD_WORKER: "TECHNICIAN" };

export function normalizeRole(role: string | null | undefined): Role {
  if (role && role in ROLE_LABEL) return role as Role;
  return (role && LEGACY[role]) || "TECHNICIAN";
}

/** Sees the office's data: quotes, invoices, purchases, reports and everyone's hours. */
export function seesOfficeData(role: string): boolean {
  return normalizeRole(role) !== "TECHNICIAN";
}

/** Manages users and the company's details. */
export function isOwner(role: string): boolean {
  return normalizeRole(role) === "OWNER";
}

export function isReadOnly(role: string): boolean {
  return normalizeRole(role) === "READ_ONLY";
}
