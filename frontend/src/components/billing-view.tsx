"use client";

import { useState } from "react";
import { Check, Sparkles } from "lucide-react";
import { request } from "@/lib/api";
import { formatEuro } from "@/lib/money";
import { FEATURE_LABEL, type PlanFeature } from "@/lib/plan";
import { useData } from "@/lib/use-data";
import { StateMessage } from "./ui";

type PlanView = { key: string; label: string; monthlyPrice: number; yearlyMonthlyPrice: number; includedUsers: number; extraUserPrice: number;
  aiCredits: number; storageGb: number; features: PlanFeature[]; selfService: boolean; setupFee: number };
type Balance = { included: number; used: number; packBalance: number; topupEnabled: boolean; topupCeilingEur: number | null; topupUsedEur: number; available: number };
type Summary = { plan: string; planLabel: string; interval: "MONTHLY" | "YEARLY"; trialExpired: boolean; trialEndsAt: string | null; users: number;
  includedUsers: number; features: PlanFeature[]; ai: Balance; aiPackPrice: number; aiPackCredits: number; aiTopupPricePerCredit: number;
  nextInvoice: { description: string; amount: number }[]; nextInvoiceTotal: number; plans: PlanView[]; canChange: boolean };

const ALL_FEATURES: PlanFeature[] = ["PURCHASES", "PURCHASE_ORDERS", "CONTRACT_BILLING", "OWN_FORMS", "CALENDAR_SYNC", "BOARDS", "MAP", "INTEGRATIONS", "CUSTOM_DOMAIN"];

/** Asetukset > Paketti: the plan, users, AI drafts left this month, packs and top-up, and the next invoice. */
export function BillingView() {
  const data = useData<Summary>("/billing");
  const [interval, setInterval] = useState<"MONTHLY" | "YEARLY" | null>(null);
  const [ceiling, setCeiling] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const s = data.data;
  const chosenInterval = interval ?? s?.interval ?? "MONTHLY";

  async function act(work: () => Promise<unknown>, done: string) {
    setBusy(true);
    setError("");
    setNotice("");
    try {
      await work();
      await data.reload();
      setNotice(done);
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Toiminto epäonnistui");
    } finally {
      setBusy(false);
    }
  }

  const left = s ? Math.max(0, s.ai.included - s.ai.used) : 0;
  const percent = s && s.ai.included > 0 ? Math.min(100, Math.round((s.ai.used / s.ai.included) * 100)) : 100;

  return (
    <div className="page-content billing-page">
      <div className="module-heading">
        <div>
          <p className="eyebrow">Asetukset</p>
          <h1>Paketti</h1>
          <p className="subheading">Kuukausihinta sisältää käyttäjät ja tekoälyluonnokset. Hinnat alv 0 %. Laskutetaan kuukausittain, vuosilaskutuksessa kaksi kuukautta veloituksetta.</p>
        </div>
      </div>
      <StateMessage loading={data.loading && !s} error={data.error} onRetry={() => void data.reload()} />
      {s && (
        <>
          <section className="panel billing-now" aria-labelledby="billing-now">
            <h2 id="billing-now">Nyt käytössä: {s.planLabel}</h2>
            {s.plan === "TRIAL" && !s.trialExpired && s.trialEndsAt && <p>Kokeilu päättyy {new Date(s.trialEndsAt).toLocaleDateString("fi-FI")}. Kokeilussa ovat käytössä Pro-paketin ominaisuudet.</p>}
            {s.trialExpired && <p className="form-error">Kokeilu on päättynyt. Valitse paketti alta: tiedot säilyvät, ja Pro-ominaisuudet sekä tekoäly palaavat käyttöön heti.</p>}
            <div className="billing-figures">
              <div><span>Käyttäjät</span><b>{s.users} / {s.includedUsers}</b><small>{s.users > s.includedUsers ? `${s.users - s.includedUsers} lisäkäyttäjää` : "sisältyy pakettiin"}</small></div>
              <div><span>Tekoälyluonnokset tässä kuussa</span><b>{left} jäljellä</b><small>{s.ai.used} / {s.ai.included} käytetty{s.ai.packBalance > 0 ? ` · lisäpaketeissa ${s.ai.packBalance}` : ""}</small>
                <span className="ai-meter" role="meter" aria-label="Tekoälyluonnoksia käytetty" aria-valuemin={0} aria-valuemax={100} aria-valuenow={percent}><span style={{ width: `${percent}%` }} /></span></div>
              <div><span>Seuraava lasku</span><b>{formatEuro(s.nextInvoiceTotal)}</b><small>{s.nextInvoice.map((line) => line.description).join(", ") || "Ei laskutettavaa"}</small></div>
            </div>
          </section>

          <section className="panel" aria-labelledby="billing-ai">
            <h2 id="billing-ai"><Sparkles size={16} aria-hidden="true" /> Tekoälyluonnokset</h2>
            <p className="hint">Yksi luonnos käyttää 1–4 luonnoskrediittiä: kevyet tekstit 1, kuvista ja PDF-laskuista tehdyt enemmän. Kun kuukauden krediitit loppuvat, käytetään lisäpaketit ja sitten automaattinen lisäys, jos se on päällä. Ilman näitä tekoäly odottaa seuraavaa kuukautta.</p>
            <div className="hub-actions">
              <button type="button" className="ai-button" disabled={!s.canChange || busy || s.plan === "TRIAL"}
                onClick={() => { if (window.confirm(`Ostetaanko ${s.aiPackCredits} luonnoskrediittiä hintaan ${formatEuro(s.aiPackPrice)}? Summa tulee seuraavalle laskulle.`)) void act(() => request("POST", "/billing/ai-packs"), "Lisäpaketti lisätty."); }}>
                Osta {s.aiPackCredits} krediittiä, {formatEuro(s.aiPackPrice)}
              </button>
            </div>
            <form className="billing-topup" onSubmit={(event) => {
              event.preventDefault();
              const value = Number((ceiling || String(s.ai.topupCeilingEur ?? "")).replace(",", "."));
              void act(() => request("PUT", "/billing/ai-topup", { enabled: true, ceilingEur: value }), "Automaattinen lisäys on päällä.");
            }}>
              <p><b>Automaattinen lisäys:</b> {s.ai.topupEnabled ? `päällä, enintään ${formatEuro(s.ai.topupCeilingEur ?? 0)} kuussa (käytetty ${formatEuro(s.ai.topupUsedEur)})` : "pois päältä"}.
                {" "}Hinta {formatEuro(s.aiTopupPricePerCredit)} / krediitti.</p>
              {s.canChange && (
                <div className="inline-add">
                  <label htmlFor="topup-ceiling">Enintään € kuussa</label>
                  <input id="topup-ceiling" inputMode="decimal" value={ceiling} placeholder={String(s.ai.topupCeilingEur ?? "20")} onChange={(event) => setCeiling(event.target.value)} />
                  <button type="submit" className="ghost-button" disabled={busy}>{s.ai.topupEnabled ? "Muuta" : "Ota käyttöön"}</button>
                  {s.ai.topupEnabled && <button type="button" className="ghost-button" disabled={busy}
                    onClick={() => void act(() => request("PUT", "/billing/ai-topup", { enabled: false }), "Automaattinen lisäys on pois päältä.")}>Poista käytöstä</button>}
                </div>
              )}
            </form>
          </section>

          <section className="panel" aria-labelledby="billing-plans">
            <div className="hub-card-head">
              <h2 id="billing-plans">Paketit</h2>
              <div className="invoice-filters" role="group" aria-label="Laskutusväli">
                <button type="button" aria-pressed={chosenInterval === "MONTHLY"} className={chosenInterval === "MONTHLY" ? "active" : ""} onClick={() => setInterval("MONTHLY")}>Kuukausittain</button>
                <button type="button" aria-pressed={chosenInterval === "YEARLY"} className={chosenInterval === "YEARLY" ? "active" : ""} onClick={() => setInterval("YEARLY")}>Vuosittain</button>
              </div>
            </div>
            <div className="plan-cards">
              {s.plans.map((plan) => {
                const current = plan.key === s.plan && chosenInterval === s.interval;
                return (
                  <article key={plan.key} className={plan.key === s.plan ? "plan-card current" : "plan-card"}>
                    <h3>{plan.label}</h3>
                    <p className="plan-price"><b>{formatEuro(chosenInterval === "YEARLY" ? plan.yearlyMonthlyPrice : plan.monthlyPrice)}</b> / kk</p>
                    {plan.setupFee > 0 && <p className="hint">Käyttöönotto {formatEuro(plan.setupFee)} kertamaksu. Oma palvelin ja tietokanta, me ylläpidämme ja päivitämme.</p>}
                    <ul>
                      <li><Check size={14} aria-hidden="true" /> {plan.includedUsers} käyttäjää, lisäkäyttäjä {formatEuro(plan.extraUserPrice)}</li>
                      <li><Check size={14} aria-hidden="true" /> {plan.aiCredits} tekoälykrediittiä / kk</li>
                      <li><Check size={14} aria-hidden="true" /> {plan.storageGb} Gt tiedostoille</li>
                      {ALL_FEATURES.map((feature) => (
                        <li key={feature} className={plan.features.includes(feature) ? "" : "off"}>
                          {plan.features.includes(feature) ? <Check size={14} aria-hidden="true" /> : <span aria-hidden="true">–</span>} {FEATURE_LABEL[feature]}
                          {!plan.features.includes(feature) && <span className="sr-only"> (ei sisälly)</span>}
                        </li>
                      ))}
                    </ul>
                    {s.canChange && !plan.selfService && plan.key !== s.plan && <p className="hint"><b>Sovitaan myynnin kanssa.</b> Ota yhteyttä, niin teemme tarjouksen.</p>}
                    {s.canChange && (plan.selfService || plan.key === s.plan) && (
                      <button type="button" className={current ? "ghost-button" : "primary-button"} disabled={busy || current}
                        onClick={() => { if (window.confirm(`Vaihdetaanko paketiksi ${plan.label} (${chosenInterval === "YEARLY" ? "vuosilaskutus" : "kuukausilaskutus"})?`)) void act(() => request("PUT", "/billing/plan", { plan: plan.key, interval: chosenInterval }), `Paketti vaihdettu: ${plan.label}.`); }}>
                        {current ? "Käytössä" : `Valitse ${plan.label}`}
                      </button>
                    )}
                  </article>
                );
              })}
            </div>
            {!s.canChange && <p className="hint">Pakettia voi vaihtaa yrityksen omistaja.</p>}
          </section>
          {notice && <p className="hint" role="status">{notice}</p>}
          {error && <p className="form-error" role="alert">{error}</p>}
        </>
      )}
    </div>
  );
}
