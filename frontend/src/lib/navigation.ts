import type { MessageKey } from "./messages";

/** A page of the app. The ids are internal (Finnish); labels come from the messages. */
export type Section = "Koti" | "Oma päivä" | "Työt" | "Taulut" | "Aikataulu" | "Kartta" | "Tehtävät" | "Asiakkaat" | "Tarjoukset"
  | "Laskut" | "Ostolaskut" | "Tunnit" | "Raportit" | "Asetukset" | "Sopimukset" | "Kalusto" | "Varasto" | "Materiaalit" | "Lomakepohjat" | "Käyttäjät" | "Kalenteri" | "Tekoäly" | "Tuonti" | "Integraatiot" | "Rajapinta" | "Palkat" | "Paketti" | "Ylläpito";

export type GroupId = "home" | "day" | "work" | "customers" | "money" | "settings" | "platform";

/**
 * The main menu: at most six groups for any company user (platform admins get a seventh). Related
 * pages are tabs inside their group.
 */
export const GROUPS: { id: GroupId; label: MessageKey; sections: Section[] }[] = [
  { id: "home", label: "nav.home", sections: ["Koti"] },
  { id: "day", label: "nav.day", sections: ["Oma päivä"] },
  { id: "work", label: "nav.work", sections: ["Työt", "Taulut", "Aikataulu", "Kartta", "Kalusto", "Varasto", "Tehtävät"] },
  { id: "customers", label: "nav.customers", sections: ["Asiakkaat", "Tarjoukset", "Sopimukset"] },
  { id: "money", label: "nav.money", sections: ["Laskut", "Ostolaskut", "Tunnit", "Raportit"] },
  { id: "settings", label: "nav.settings", sections: ["Asetukset", "Materiaalit", "Lomakepohjat", "Käyttäjät", "Palkat", "Kalenteri", "Tekoäly", "Tuonti", "Integraatiot", "Rajapinta", "Paketti"] },
  { id: "platform", label: "nav.platform", sections: ["Ylläpito"] },
];

export type VisibleGroup = { id: GroupId; label: MessageKey; sections: Section[] };

/**
 * The groups a user sees: each with only the pages they may open. A group with one page is labelled
 * by that page (a technician's "Talous" is just "Tunnit").
 */
export function visibleGroups(allowed: (section: Section) => boolean): VisibleGroup[] {
  return GROUPS
    .map((group) => ({ ...group, sections: group.sections.filter(allowed) }))
    .filter((group) => group.sections.length > 0)
    .map((group) => group.sections.length === 1 && group.id !== "settings"
      ? { ...group, label: `section.${group.sections[0]}` as MessageKey }
      : group);
}

export function groupOf(groups: VisibleGroup[], section: Section): VisibleGroup | undefined {
  return groups.find((group) => group.sections.includes(section));
}
