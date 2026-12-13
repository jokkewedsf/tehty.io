"use client";

import { Sparkles } from "lucide-react";
import { useData } from "@/lib/use-data";
import { useAi } from "./ai";
import { StateMessage } from "./ui";

type Run = { id: number; featureLabel: string; projectId: number | null; userName: string | null; model: string | null; status: string; error: string | null;
  costEur: number; credits: number; durationMs: number; decision: string | null; decidedBy: string | null; createdAt: string };

const STATUS: Record<string, string> = { OK: "Luonnos tehty", ERROR: "Virhe", REFUSED: "Ei tehty", INVALID: "Viallinen luonnos" };
const DECISION: Record<string, string> = { ACCEPTED: "Käytetty", EDITED: "Käytetty muokattuna", REJECTED: "Hylätty" };

/** Asetukset > Tekoäly: this month's use against the limit, and every AI draft with who used or discarded it. */
export function AiUsageView() {
  const ai = useAi();
  const runs = useData<Run[]>("/ai/runs?limit=200");
  const status = ai.status;
  const credits = status?.credits;
  const percent = credits && credits.included > 0 ? Math.min(100, Math.round((credits.used / credits.included) * 100)) : 0;
  return (
    <div className="page-content">
      <div className="module-heading">
        <div>
          <p className="eyebrow">Asetukset</p>
          <h1>Tekoäly</h1>
          <p className="subheading">Tekoäly tekee luonnoksia: työraportteja, tarjouksia, laskujen tarkistuksia ja ostolaskujen luentaa. Ihminen tarkistaa jokaisen luonnoksen ennen tallennusta. Yrityksenne tietoja ei käytetä mallien koulutukseen.</p>
        </div>
      </div>
      {status && (
        <section className="panel">
          <h2><Sparkles size={16} aria-hidden="true" /> Tämä kuukausi</h2>
          {!status.available && status.reason && <p className="form-error">{status.reason}</p>}
          <p>{credits ? `${Math.max(0, credits.included - credits.used)} luonnoskrediittiä jäljellä (${credits.used} / ${credits.included} käytetty${credits.packBalance ? `, lisäpaketeissa ${credits.packBalance}` : ""})` : ""} · {status.runsThisMonth} luonnosta</p>
          <div className="ai-meter" role="meter" aria-valuemin={0} aria-valuemax={100} aria-valuenow={percent} aria-label="Kiintiöstä käytetty">
            <span style={{ width: `${percent}%` }} />
          </div>
          <p className="hint">Krediitit uusiutuvat kuun alussa. Lisää saa kohdasta Asetukset &gt; Paketti.</p>
        </section>
      )}
      <section className="panel">
        <h2>Loki</h2>
        <StateMessage loading={runs.loading && !runs.data} error={runs.error} onRetry={() => void runs.reload()} />
        {runs.data?.length === 0 && <p className="hint">Tekoälyä ei ole vielä käytetty.</p>}
        {runs.data && runs.data.length > 0 && (
          <table className="platform-table">
            <thead><tr><th>Aika</th><th>Toiminto</th><th>Käyttäjä</th><th>Tulos</th><th>Päätös</th><th>Krediitit</th></tr></thead>
            <tbody>
              {runs.data.map((run) => (
                <tr key={run.id}>
                  <td>{new Date(run.createdAt).toLocaleString("fi-FI", { day: "numeric", month: "numeric", hour: "2-digit", minute: "2-digit" })}</td>
                  <td>{run.featureLabel}</td>
                  <td>{run.userName ?? "–"}</td>
                  <td title={run.error ?? undefined}>{STATUS[run.status] ?? run.status}</td>
                  <td>{run.decision ? `${DECISION[run.decision] ?? run.decision}${run.decidedBy ? ` (${run.decidedBy})` : ""}` : run.status === "OK" ? "Avoin" : "–"}</td>
                  <td>{run.credits}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </section>
    </div>
  );
}
