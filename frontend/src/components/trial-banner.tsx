"use client";

import { usePlan } from "@/lib/plan";

/** For the owner and office: the trial ends soon, or has ended. */
export function TrialBanner({ onOpen }: { onOpen: () => void }) {
  const { plan } = usePlan();
  if (!plan || plan.plan !== "TRIAL" || !plan.trialEndsAt) return null;
  const days = Math.ceil((new Date(plan.trialEndsAt).getTime() - Date.now()) / 86400000);
  if (!plan.trialExpired && days > 7) return null;
  return (
    <div className="trial-banner" role="status">
      <span>{plan.trialExpired ? "Kokeilu on päättynyt. Tiedot ovat tallessa; valitse paketti, niin kaikki ominaisuudet ja tekoäly palaavat käyttöön."
        : `Kokeilua on jäljellä ${days} ${days === 1 ? "päivä" : "päivää"}.`}</span>
      <button type="button" className="primary-button" onClick={onOpen}>Valitse paketti</button>
    </div>
  );
}
