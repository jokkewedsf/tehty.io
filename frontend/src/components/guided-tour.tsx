"use client";

import { useEffect, useState } from "react";

/** One stop of the demo tour: a section to open, an element to point at and what to say about it. */
type Step = { section: string; target?: string; title: string; text: string };

const STEPS: Step[] = [
  { section: "Koti", target: ".jobber-summary", title: "Päivän tilanne yhdellä silmäyksellä",
    text: "Kotinäkymässä näkyvät tämän päivän käynnit, käynnissä olevat työt, laskuttamattomat tunnit ja erääntyneet laskut. Kortista pääsee suoraan asiaan." },
  { section: "Asiakkaat", target: ".module-list", title: "Asiakkaat ja kohteet",
    text: "Taloyhtiöt, yritykset ja kotitaloudet samassa rekisterissä. Yksityisasiakkaille Kenttä laskee kotitalousvähennysarvion automaattisesti." },
  { section: "Tarjoukset", target: ".module-list", title: "Tarjouksesta työksi",
    text: "Tarjous lasketaan työlajien hinnoista ja materiaaleista. Asiakas hyväksyy sen omasta linkistään, ja hyväksytystä tarjouksesta syntyy työ yhdellä napilla." },
  { section: "Työt", target: ".module-list", title: "Kaikki työt yhdessä paikassa",
    text: "Avaa työ: välilehdillä ovat tunnit ja materiaalit, laskutus (maksuerät ja lisätyöt) sekä kustannusseuranta Talo80-riveittäin." },
  { section: "Aikataulu", target: ".cal-layout", title: "Kalenterit ja asentajat",
    text: "Vedä työ asentajalle viikkokalenterissa. Päällekkäiset käynnit näkyvät heti, ja asentaja näkee ne omassa päivässään." },
  { section: "Oma päivä", target: ".day-page", title: "Asentajan puhelin",
    text: "Asentaja näkee päivän käynnit, navigoi kohteeseen, ottaa ajan, kuittaa tarkistuslistan, ottaa kuvat ja kirjaa lisätyön, jonka asiakas hyväksyy omasta linkistään." },
  { section: "Tunnit", target: ".hours-toolbar", title: "Tunnit hyväksyntään",
    text: "Viikon tunnit kaikilta asentajilta yhdellä silmäyksellä. Toimisto hyväksyy ne laskutukseen ja palkanlaskentaan." },
  { section: "Laskut", target: ".invoice-layout", title: "Suomalainen lasku valmiina",
    text: "Lasku syntyy työn tunneista ja materiaaleista tai urakan maksuerästä: viitenumero, virtuaaliviivakoodi, ALV 25,5 % ja kotitalousvähennys. Erääntyneet erottuvat heti." },
  { section: "Raportit", target: ".report-table", title: "Kannattaako työ?",
    text: "Jokaisen työn myynti, kustannukset ja kate yhdessä taulukossa. Näet, mitkä työt tuottavat ja missä budjetti ylittyy." },
  { section: "Koti", title: "Kokeile vapaasti",
    text: "Kaikki tässä demossa on keksittyä. Lisää, muuta ja poista mitä haluat: Palauta alkutilanne yläpalkista palauttaa demon milloin tahansa." },
];

/** A short guided tour through the demo, about ten minutes when talked through. */
export function GuidedTour({ onNavigate, onClose }: { onNavigate: (section: string) => void; onClose: () => void }) {
  const [index, setIndex] = useState(0);
  const step = STEPS[index];

  useEffect(() => {
    onNavigate(step.section);
    let marked: Element | null = null;
    // The section renders after navigation; mark its element once it is there.
    const timer = window.setTimeout(() => {
      marked = step.target ? document.querySelector(step.target) : null;
      marked?.classList.add("tour-highlight");
      marked?.scrollIntoView({ behavior: "smooth", block: "center" });
    }, 350);
    return () => {
      window.clearTimeout(timer);
      marked?.classList.remove("tour-highlight");
    };
  }, [index, step.section, step.target, onNavigate]);

  return (
    <aside className="tour-card" role="dialog" aria-label="Esittelykierros" aria-live="polite">
      <p className="section-kicker">Esittelykierros · {index + 1}/{STEPS.length}</p>
      <h2>{step.title}</h2>
      <p>{step.text}</p>
      <div className="tour-progress" aria-hidden="true"><i style={{ width: `${((index + 1) / STEPS.length) * 100}%` }} /></div>
      <div className="modal-actions">
        <button className="ghost-button" type="button" onClick={onClose}>Lopeta</button>
        <span className="tour-spacer" />
        {index > 0 && <button className="ghost-button" type="button" onClick={() => setIndex(index - 1)}>Edellinen</button>}
        {index < STEPS.length - 1
          ? <button className="primary-button" type="button" onClick={() => setIndex(index + 1)}>Seuraava</button>
          : <button className="primary-button" type="button" onClick={onClose}>Valmis</button>}
      </div>
    </aside>
  );
}
