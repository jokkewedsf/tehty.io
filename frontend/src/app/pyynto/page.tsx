"use client";

import { Suspense, useEffect, useState, type FormEvent } from "react";
import { publicRequest } from "@/lib/api";

type FormView = { companyName: string; logoDataUrl: string | null; phone: string | null; email: string | null; intro: string | null; services: string[]; thanks: string | null };

/**
 * Tarjouspyyntö: the form a company puts on its own website (as a link or in an iframe). A request
 * goes into Kenttä as a quote request and the office is told.
 */
function RequestForm() {
  const [key, setKey] = useState("");
  const [form, setForm] = useState<FormView | null>(null);
  const [error, setError] = useState("");
  const [sent, setSent] = useState("");
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    const value = new URLSearchParams(window.location.search).get("f") || "";
    setKey(value);
    if (!value) { setError("Lomakkeen osoitteesta puuttuu tunniste."); return; }
    publicRequest<FormView>("GET", `/portal/form/${encodeURIComponent(value)}`).then(setForm).catch((e) => setError(e instanceof Error ? e.message : "Lomake ei ole käytössä."));
  }, []);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const data = new FormData(event.currentTarget);
    const text = (name: string) => String(data.get(name) ?? "").trim();
    setBusy(true);
    setError("");
    try {
      const result = await publicRequest<{ message: string }>("POST", `/portal/form/${encodeURIComponent(key)}`, {
        name: text("name"), email: text("email"), phone: text("phone"), address: text("address"), postalCode: text("postalCode"), city: text("city"),
        service: text("service"), description: text("description"), preferredDate: text("preferredDate") || null, website: text("website"),
      });
      setSent(result.message);
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Lähetys epäonnistui");
    } finally {
      setBusy(false);
    }
  }

  if (!form) return <main className="portal request-page"><p className={error ? "form-error" : ""}>{error || "Ladataan…"}</p></main>;
  return (
    <main className="portal request-page">
      <header className="portal-brand">
        {/* eslint-disable-next-line @next/next/no-img-element -- a data URL from the company settings */}
        {form.logoDataUrl ? <img className="company-logo" src={form.logoDataUrl} alt="" /> : null}
        <div><strong>{form.companyName}</strong><span>{[form.phone, form.email].filter(Boolean).join(" · ")}</span></div>
      </header>
      <section className="portal-card">
        <h1>Tarjouspyyntö</h1>
        {sent ? (
          <p className="portal-result" role="status">{sent}</p>
        ) : (
          <form className="portal-form" onSubmit={(e) => void submit(e)}>
            <p className="hint">{form.intro || "Kerro, mitä tarvitset. Palaamme asiaan pian."}</p>
            {form.services.length > 0 && (
              <label>Palvelu<select name="service" defaultValue="">{[<option key="" value="">Valitse…</option>, ...form.services.map((s) => <option key={s} value={s}>{s}</option>)]}</select></label>
            )}
            <label>Mitä tarvitset?<textarea name="description" required rows={4} maxLength={2000} /></label>
            <div className="form-row">
              <label>Nimi<input name="name" required maxLength={120} autoComplete="name" /></label>
              <label>Puhelin<input name="phone" type="tel" maxLength={40} autoComplete="tel" /></label>
            </div>
            <label>Sähköposti<input name="email" type="email" maxLength={200} autoComplete="email" /></label>
            <label>Kohteen osoite<input name="address" maxLength={300} autoComplete="street-address" /></label>
            <div className="form-row">
              <label>Postinumero<input name="postalCode" inputMode="numeric" maxLength={10} autoComplete="postal-code" /></label>
              <label>Postitoimipaikka<input name="city" maxLength={100} autoComplete="address-level2" /></label>
            </div>
            <label>Toivottu ajankohta (valinnainen)<input name="preferredDate" type="date" /></label>
            {/* Left empty by people; bots fill it. */}
            <label className="hp" aria-hidden="true">Kotisivu<input name="website" tabIndex={-1} autoComplete="off" /></label>
            <p className="hint">Anna puhelin tai sähköposti, jotta voimme vastata. Tietoja käytetään vain yhteydenottoosi vastaamiseen.</p>
            {error && <p className="form-error" role="alert">{error}</p>}
            <div className="portal-actions"><button className="primary-button" type="submit" disabled={busy}>Lähetä pyyntö</button></div>
          </form>
        )}
      </section>
      <p className="portal-footer">Lomakkeen tarjoaa Kenttä</p>
    </main>
  );
}

export default function RequestPage() {
  return <Suspense fallback={<main className="portal"><p>Ladataan…</p></main>}><RequestForm /></Suspense>;
}
