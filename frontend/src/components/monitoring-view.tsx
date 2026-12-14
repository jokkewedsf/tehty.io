"use client";

import { useState } from "react";
import { request } from "@/lib/api";
import { useData } from "@/lib/use-data";
import { StateMessage } from "./ui";

type ErrorRow = { id: number; tenantId: number | null; company: string | null; exception: string; message: string | null; location: string | null;
  method: string | null; path: string | null; requestId: string | null; occurrences: number; firstSeen: string; lastSeen: string; resolved: boolean };
type CompanyUsage = { tenantId: number; company: string; requests: number; apiRequests: number; errors: number; slowRequests: number; averageMillis: number; lastDay: string };
type DayUsage = { day: string; requests: number; apiRequests: number; errors: number; slowRequests: number };
type Overview = { errors: ErrorRow[]; companies: CompanyUsage[]; days: DayUsage[]; openErrors: number };

const num = (n: number) => n.toLocaleString("fi-FI");
const time = (iso: string) => new Date(iso).toLocaleString("fi-FI", { day: "numeric", month: "numeric", hour: "2-digit", minute: "2-digit" });
const short = (name: string) => name.split(".").pop() ?? name;

/** Ylläpito > Seuranta: server errors grouped by cause, and how much each company uses the service. */
export function PlatformMonitoring() {
  const [days, setDays] = useState(30);
  const data = useData<Overview>(`/platform/monitoring?days=${days}`);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const o = data.data;
  const total = (key: "requests" | "apiRequests" | "errors" | "slowRequests") => (o?.days ?? []).reduce((sum, d) => sum + d[key], 0);

  async function resolve(id: number) {
    setBusy(true);
    setError("");
    try {
      await request("POST", `/platform/monitoring/errors/${id}/resolve`);
      await data.reload();
    } catch (e) {
      setError(e instanceof Error ? e.message : "Merkintä epäonnistui");
    } finally {
      setBusy(false);
    }
  }

  return (
    <>
      <div className="platform-toolbar">
        <div className="invoice-filters" role="group" aria-label="Aikaväli">
          {[1, 7, 30, 90].map((d) => (
            <button key={d} type="button" className={days === d ? "active" : ""} onClick={() => setDays(d)}>{d === 1 ? "Tänään" : `${d} pv`}</button>
          ))}
        </div>
      </div>
      <StateMessage loading={data.loading && !o} error={data.error} onRetry={() => void data.reload()} />
      {o && (
        <>
          <div className="summary-grid">
            <div className="summary-card"><span>Pyynnöt</span><strong>{num(total("requests"))}</strong><small>{num(total("apiRequests"))} rajapinnan kautta</small></div>
            <div className="summary-card"><span>Palvelinvirheet</span><strong>{num(total("errors"))}</strong><small>{o.openErrors} avointa virhettä</small></div>
            <div className="summary-card"><span>Hitaat pyynnöt</span><strong>{num(total("slowRequests"))}</strong><small>yli 2 sekuntia</small></div>
            <div className="summary-card"><span>Aktiiviset yritykset</span><strong>{o.companies.length}</strong><small>käyttäneet palvelua</small></div>
          </div>

          <section className="panel">
            <h2>Avoimet virheet</h2>
            {error && <p className="form-error" role="alert">{error}</p>}
            {o.errors.length === 0 ? <p className="hint">Ei avoimia virheitä. Palvelinvirheet ryhmitellään tänne syyn mukaan.</p> : (
              <ul className="error-list">
                {o.errors.map((e) => (
                  <li key={e.id}>
                    <div>
                      <span><b>{short(e.exception)}</b>{e.message ? `: ${e.message}` : ""}</span>
                      <span className="hint">
                        {e.occurrences} kertaa · viimeksi {time(e.lastSeen)} · {e.company ?? "ei yritystä"}{e.path ? ` · ${e.method} ${e.path}` : ""}
                      </span>
                      {e.location && <code>{e.location}</code>}
                      {e.requestId && <span className="hint">Pyynnön tunnus lokissa: {e.requestId}</span>}
                    </div>
                    <button type="button" className="ghost-button" disabled={busy} onClick={() => void resolve(e.id)}>Merkitse korjatuksi</button>
                  </li>
                ))}
              </ul>
            )}
          </section>

          <section className="panel table-wrap">
            <h2>Käyttö yrityksittäin</h2>
            {o.companies.length === 0 ? <p className="hint">Ei käyttöä valitulla aikavälillä.</p> : (
              <div className="table-scroll">
                <table className="platform-table">
                  <thead><tr><th>Yritys</th><th>Pyynnöt</th><th>Rajapinta</th><th>Virheet</th><th>Hitaat</th><th>Keskim. vasteaika</th><th>Viimeksi</th></tr></thead>
                  <tbody>
                    {o.companies.map((c) => (
                      <tr key={c.tenantId}>
                        <td><b>{c.company}</b></td>
                        <td>{num(c.requests)}</td>
                        <td>{num(c.apiRequests)}</td>
                        <td className={c.errors > 0 ? "negative" : ""}>{num(c.errors)}</td>
                        <td>{num(c.slowRequests)}</td>
                        <td>{num(c.averageMillis)} ms</td>
                        <td>{new Date(c.lastDay).toLocaleDateString("fi-FI")}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </section>
        </>
      )}
    </>
  );
}
