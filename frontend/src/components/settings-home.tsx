"use client";

import { useState, type ReactNode } from "react";
import { ArrowLeft, BellRing, Globe, Scale, BookOpenCheck, Bot, ListChecks, CalendarClock, KeyRound, Building2, CalendarDays, CalendarRange, ChevronRight, ClipboardCheck, Clock, Code2, CreditCard, Flag, MessageSquareText, Package,
  Plug, Receipt, Search, ShieldCheck, Tag, Upload, Users, Wallet } from "lucide-react";
import type { Section } from "@/lib/navigation";

/**
 * Asetukset as one clear list, the way trade apps such as Jobi do it: every topic is a card with a
 * plain description, grouped by what it is about, and opens as its own page. No tabs inside tabs.
 */
export type SettingsTopic = {
  id: string;
  title: string;
  text: string;
  icon: ReactNode;
  group: string;
  /** A page of its own (Käyttäjät), or a topic shown on the Asetukset page itself. */
  section: Section;
  part?: string;
  /** Only for these people; the rest do not see the card. */
  needs?: "owner" | "office";
};

const size = 20;
export const SETTINGS_TOPICS: SettingsTopic[] = [
  { id: "company", group: "Yritys", section: "Asetukset", part: "company", icon: <Building2 size={size} />, title: "Yrityksen tiedot", text: "Nimi, Y-tunnus, osoite, tilinumero ja maksuehto. Näkyvät tarjouksissa ja laskuissa." },
  { id: "billing", group: "Yritys", section: "Paketti", icon: <CreditCard size={size} />, title: "Paketti ja käyttö", text: "Käytössä oleva paketti, käyttäjämäärä ja tekoälyn kulutus." },
  { id: "privacy", group: "Yritys", section: "Asetukset", part: "privacy", icon: <ShieldCheck size={size} />, title: "Tietosuoja", text: "Lataa yrityksen tai omat tiedot. Yrityksen poistaminen." },

  { id: "users", group: "Henkilöstö", section: "Käyttäjät", icon: <Users size={size} />, title: "Käyttäjät ja oikeudet", text: "Kutsu työntekijät ja valitse, mitä kukin näkee ja saa muuttaa." },
  { id: "time", group: "Henkilöstö", section: "Asetukset", part: "time", needs: "office", icon: <Clock size={size} />, title: "Työaika", text: "Tuntien pyöristys, ruokatauko, oletusajat ja kilometrikorvaukset." },
  { id: "permissions", group: "Henkilöstö", section: "Asetukset", part: "permissions", needs: "office", icon: <KeyRound size={size} />, title: "Käyttöoikeudet", text: "Mitä asentajat saavat tehdä: uudet työt, kaikki työt näkyvissä, uudet materiaalit." },
  { id: "payroll", group: "Henkilöstö", section: "Asetukset", part: "payroll", needs: "office", icon: <CalendarClock size={size} />, title: "Palkanmaksu ja liukuma", text: "Palkanmaksukausi ja jakso, jolta tuntisaldo (liukuma) lasketaan." },
  { id: "kinds", group: "Henkilöstö", section: "Asetukset", part: "kinds", needs: "office", icon: <ListChecks size={size} />, title: "Poissaolo- ja kulukorvauslajit", text: "Lajien nimet, palkkalajikoodit palkka-aineistoon ja yrityksen omat lajit." },
  { id: "agreement", group: "Henkilöstö", section: "Asetukset", part: "agreement", needs: "office", icon: <Scale size={size} />, title: "Työehtosopimus (TES)", text: "Alan TES-pohja: ylityöt, ilta-, yö- ja sunnuntailisät sekä lomapäiväkertymä lasketaan automaattisesti." },
  { id: "pay", group: "Henkilöstö", section: "Palkat", icon: <Wallet size={size} />, title: "Palkat", text: "Tuntipalkat, palkkalajit ja verotiedot palkanlaskentaan." },

  { id: "pricing", group: "Työt ja hinnat", section: "Asetukset", part: "pricing", icon: <Tag size={size} />, title: "Työlajit ja hinnat", text: "Tuntihinnat ja työlajit, joilla tunnit kirjataan ja laskutetaan." },
  { id: "materials", group: "Työt ja hinnat", section: "Materiaalit", icon: <Package size={size} />, title: "Materiaalit", text: "Tuoterekisteri, ostohinnat ja myyntikatteet." },
  { id: "jobs", group: "Työt ja hinnat", section: "Asetukset", part: "jobs", needs: "office", icon: <Flag size={size} />, title: "Töiden tilat ja toimialat", text: "Tilojen omat nimet, mitkä tilat asentaja näkee, ja toimialat." },
  { id: "calendar", group: "Työt ja hinnat", section: "Asetukset", part: "calendar", needs: "office", icon: <CalendarRange size={size} />, title: "Työkalenteri", text: "Työpäivän alku ja loppu sekä töiden värit aikataulussa." },
  { id: "forms", group: "Työt ja hinnat", section: "Lomakepohjat", icon: <ClipboardCheck size={size} />, title: "Lomakkeet", text: "Tarkastus-, käyttöönotto- ja luovutuslomakkeiden pohjat." },

  { id: "invoicing", group: "Laskutus ja asiakkaat", section: "Asetukset", part: "invoicing", needs: "office", icon: <Receipt size={size} />, title: "Laskutus", text: "Laskun tilit, viivästyskorko, aputoiminimet ja maksumuistutus." },
  { id: "quote-follow-up", group: "Laskutus ja asiakkaat", section: "Asetukset", part: "quoteFollowUp", needs: "office", icon: <BellRing size={size} />, title: "Tarjousten muistutukset", text: "Automaattinen muistutus asiakkaalle, jos lähetettyyn tarjoukseen ei ole vastattu." },
  { id: "portal", group: "Laskutus ja asiakkaat", section: "Asetukset", part: "portal", needs: "office", icon: <Globe size={size} />, title: "Kotisivun lomake ja asiakasportaali", text: "Tarjouspyyntölomake kotisivuille ja asiakkaiden oma portaali: tarjoukset, käynnit, laskut ja uudet pyynnöt." },
  { id: "messages", group: "Laskutus ja asiakkaat", section: "Asetukset", part: "messages", needs: "office", icon: <MessageSquareText size={size} />, title: "Asiakasviestit", text: "Tekstiviestimuistutukset asiakkaalle ja arvostelulinkki." },

  { id: "bookkeeping", group: "Yhteydet muihin ohjelmiin", section: "Asetukset", part: "bookkeeping", needs: "office", icon: <BookOpenCheck size={size} />, title: "Kirjanpitäjä ja kirjanpitoaineisto", text: "Maksuttomat tunnukset kirjanpitäjälle ja jakson laskut CSV-tiedostona." },
  { id: "calendars", group: "Yhteydet muihin ohjelmiin", section: "Kalenteri", icon: <CalendarDays size={size} />, title: "Google- ja Outlook-kalenteri", text: "Työkäynnit omaan kalenteriin." },
  { id: "integrations", group: "Yhteydet muihin ohjelmiin", section: "Integraatiot", icon: <Plug size={size} />, title: "Integraatiot", text: "Kirjanpito, verkkolaskut, palkat ja pankki." },
  { id: "import", group: "Yhteydet muihin ohjelmiin", section: "Tuonti", icon: <Upload size={size} />, title: "Tietojen tuonti", text: "Asiakkaat ja hinnastot Excelistä tai CSV-tiedostosta." },
  { id: "api", group: "Yhteydet muihin ohjelmiin", section: "Rajapinta", icon: <Code2 size={size} />, title: "Rajapinta ja Zapier", text: "API-avaimet ja automaatiot muihin palveluihin." },

  { id: "ai", group: "Tekoäly", section: "Tekoäly", icon: <Bot size={size} />, title: "Tekoäly", text: "Mitä tekoäly saa tehdä, ja paljonko sitä on käytetty." },
];

/** The topics this person may open: the page must be allowed and the role must fit. */
export function topicsFor(allowed: (section: Section) => boolean, office: boolean, owner: boolean, hasPart: (part: string) => boolean): SettingsTopic[] {
  return SETTINGS_TOPICS.filter((topic) => allowed(topic.section)
    && (topic.needs !== "office" || office) && (topic.needs !== "owner" || owner)
    && (!topic.part || hasPart(topic.part)));
}

export function SettingsHome({ topics, company, onOpen }: { topics: SettingsTopic[]; company: string; onOpen: (topic: SettingsTopic) => void }) {
  const [query, setQuery] = useState("");
  const q = query.trim().toLowerCase();
  const found = topics.filter((topic) => !q || `${topic.title} ${topic.text} ${topic.group}`.toLowerCase().includes(q));
  const groups = [...new Set(found.map((topic) => topic.group))];
  return (
    <div className="page-content module-page settings-home">
      <div className="module-heading">
        <div><p className="eyebrow">{company}</p><h1>Asetukset</h1><p className="subheading">Valitse, mitä haluat määrittää. Jokainen aihe aukeaa omaksi sivukseen.</p></div>
      </div>
      <label className="settings-search"><Search size={18} aria-hidden="true" />
        <input value={query} onChange={(event) => setQuery(event.target.value)} placeholder="Hae asetuksista, esim. tilinumero tai ruokatauko" aria-label="Hae asetuksista" />
      </label>
      {groups.length === 0 && <p className="empty-state">Ei osumia. Kokeile toista sanaa.</p>}
      {groups.map((group) => (
        <section key={group} className="settings-group" aria-labelledby={`settings-${group}`}>
          <h2 id={`settings-${group}`}>{group}</h2>
          <ul className="settings-cards">
            {found.filter((topic) => topic.group === group).map((topic) => (
              <li key={topic.id}>
                <button type="button" className="settings-card" onClick={() => onOpen(topic)}>
                  <span className="settings-card-icon" aria-hidden="true">{topic.icon}</span>
                  <span className="settings-card-text"><b>{topic.title}</b><span>{topic.text}</span></span>
                  <ChevronRight size={18} className="settings-card-go" aria-hidden="true" />
                </button>
              </li>
            ))}
          </ul>
        </section>
      ))}
    </div>
  );
}

/** "Kaikki asetukset" above every settings page, so the way back is always the same. */
export function SettingsBack({ onBack }: { onBack: () => void }) {
  return (
    <div className="settings-back">
      <button type="button" className="link-button" onClick={onBack}><ArrowLeft size={16} aria-hidden="true" /> Kaikki asetukset</button>
    </div>
  );
}

/** A topic shown on the Asetukset page: its title and description, then its form. */
export function SettingsTopicPage({ topic, children }: { topic: SettingsTopic; children: ReactNode }) {
  return (
    <div className="page-content module-page settings-topic">
      <div className="module-heading">
        <div><p className="eyebrow">Asetukset · {topic.group}</p><h1>{topic.title}</h1><p className="subheading">{topic.text}</p></div>
      </div>
      {children}
    </div>
  );
}
