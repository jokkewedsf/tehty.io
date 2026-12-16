"use client";

import { FormEvent, useState } from "react";
import { ShieldCheck } from "lucide-react";
import { currentSession, fileBlobUrl, logout, request } from "@/lib/api";
import { Field } from "./ui";

function save(url: string, name: string) {
  const link = document.createElement("a");
  link.href = url;
  link.download = name;
  document.body.appendChild(link);
  link.click();
  link.remove();
  setTimeout(() => URL.revokeObjectURL(url), 10_000);
}

/** Asetukset > Tietosuoja: everyone downloads their own data; the owner exports or deletes the whole company. */
export function PrivacyCard({ isOwner, companyName }: { isOwner: boolean; companyName: string }) {
  const demo = currentSession()?.mode !== "api";
  const [busy, setBusy] = useState("");
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [confirm, setConfirm] = useState("");

  async function download(path: string, name: string) {
    setBusy(path);
    setError("");
    setNotice("");
    try {
      save(await fileBlobUrl(path), name);
      setNotice("Lataus alkoi.");
    } catch (e) {
      setError(e instanceof Error ? e.message : "Lataus epäonnistui");
    } finally {
      setBusy("");
    }
  }

  async function remove(event: FormEvent) {
    event.preventDefault();
    setBusy("delete");
    setError("");
    try {
      await request("POST", "/admin/company/delete", { confirmName: confirm.trim() });
      logout();
      window.location.reload();
    } catch (e) {
      setError(e instanceof Error ? e.message : "Poisto epäonnistui");
      setBusy("");
    }
  }

  const today = new Date().toISOString().slice(0, 10);
  return (
    <section className="panel" aria-labelledby="privacy-settings">
      <h2 id="privacy-settings"><ShieldCheck size={18} aria-hidden="true" /> Tietojen lataus ja poisto</h2>
      {demo ? (
        <p className="hint">Selaimen demossa tiedot ovat vain tässä selaimessa, joten vientiä ja poistoa ei voi kokeilla täällä.</p>
      ) : (
        <>
          <p className="hint">Lataa kaikki sinusta tallennetut tiedot: perustiedot, tunnit, poissaolot, kulukorvaukset ja tapahtumasi.</p>
          <div className="row-actions">
            <button type="button" className="ghost-button" disabled={busy !== ""} onClick={() => download("/me/export", `omat-tiedot-${today}.json`)}>
              {busy === "/me/export" ? "Ladataan…" : "Lataa omat tietoni"}
            </button>
          </div>
          {isOwner && (
            <>
              <h3>Yrityksen tiedot</h3>
              <p className="hint">Kaikki yrityksen tiedot ZIP-tiedostona: asiakkaat, työt, tunnit, laskut, tiedostot ja muut. Salasanat ja salatut tunnukset jätetään pois.</p>
              <div className="row-actions">
                <button type="button" className="ghost-button" disabled={busy !== ""} onClick={() => download("/admin/company/export", `kentta-${today}.zip`)}>
                  {busy === "/admin/company/export" ? "Kootaan…" : "Vie yrityksen tiedot"}
                </button>
              </div>
              <h3>Poista yritys</h3>
              <p className="hint">
                Yritys ja sen käyttäjät poistuvat käytöstä heti. Tiedot voidaan vielä palauttaa 30 päivän ajan pyytämällä tuelta, ja sen jälkeen ne poistetaan pysyvästi.
                Vie tiedot ensin, jos tarvitset niitä.
              </p>
              <form onSubmit={remove} className="form-stack">
                <Field label={`Kirjoita yrityksen nimi vahvistukseksi: ${companyName}`}>
                  <input value={confirm} onChange={(e) => setConfirm(e.target.value)} autoComplete="off" />
                </Field>
                <div className="row-actions">
                  <button type="submit" className="ghost-button danger" disabled={busy !== "" || confirm.trim() !== companyName.trim()}>
                    {busy === "delete" ? "Poistetaan…" : "Poista yritys"}
                  </button>
                </div>
              </form>
            </>
          )}
        </>
      )}
      {error && <p className="form-error" role="alert">{error}</p>}
      {notice && <p className="hint" role="status">{notice}</p>}
    </section>
  );
}
