"use client";

import { Suspense, useEffect, useState } from "react";
import { publicRequest } from "@/lib/api";
import { formatEuro } from "@/lib/money";
import type { Company } from "@/lib/types";

type ExtraWorkView = {
  title: string;
  description: string | null;
  amount: number;
  vat: number;
  total: number;
  status: "PENDING" | "APPROVED" | "REJECTED";
  decisionName: string | null;
  projectName: string;
  siteAddress: string | null;
  seller: Company;
};

/** The customer's page for approving or rejecting extra work (lisätyö) on their job. */
function ExtraWorkApproval() {
  const [token, setToken] = useState("");
  const [data, setData] = useState<ExtraWorkView | null>(null);
  const [error, setError] = useState("");
  const [name, setName] = useState("");
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    const value = new URLSearchParams(window.location.search).get("t") || "";
    setToken(value);
    if (!value) {
      setError("Linkistä puuttuu tunniste.");
      return;
    }
    publicRequest<ExtraWorkView>("GET", `/portal/extra-work/${encodeURIComponent(value)}`)
      .then(setData)
      .catch((reason: unknown) => setError(reason instanceof Error ? reason.message : "Linkki ei ole voimassa"));
  }, []);

  const respond = async (decision: "ACCEPTED" | "REJECTED") => {
    setSaving(true);
    setError("");
    try {
      setData(await publicRequest<ExtraWorkView>("POST", `/portal/extra-work/${encodeURIComponent(token)}/respond`, { decision, name }));
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : "Vastauksen tallennus epäonnistui");
    } finally {
      setSaving(false);
    }
  };

  if (!data && !error) return <main className="portal"><p>Ladataan lisätyötä…</p></main>;
  if (!data) return <main className="portal"><p className="form-error">{error}</p></main>;
  return (
    <main className="portal">
      <header className="portal-brand">
        <div><strong>{data.seller.name}</strong><span>{[data.seller.phone, data.seller.email].filter(Boolean).join(" · ")}</span></div>
      </header>
      <section className="portal-card">
        <p className="eyebrow">Lisätyö · {data.projectName}</p>
        <h1>{data.title}</h1>
        {data.description && <p>{data.description}</p>}
        {data.siteAddress && <p>{data.siteAddress}</p>}
        <div className="kv"><span>Hinta, alv 0</span><b>{formatEuro(data.amount)}</b></div>
        <div className="kv"><span>ALV 25,5 %</span><b>{formatEuro(data.vat)}</b></div>
        <div className="kv"><span>Yhteensä</span><b>{formatEuro(data.total)}</b></div>
        <p className="credit-note">Lisätyö laskutetaan työn seuraavalla laskulla. Y-tunnus {data.seller.businessId}.</p>
        {data.status !== "PENDING" ? (
          <p className="portal-result">{data.status === "APPROVED" ? "Lisätyö on hyväksytty" : "Lisätyö on hylätty"}{data.decisionName ? ` · ${data.decisionName}` : ""}</p>
        ) : (
          <form className="portal-form" onSubmit={(event) => { event.preventDefault(); void respond("ACCEPTED"); }}>
            <label>Nimesi<input value={name} onChange={(event) => setName(event.target.value)} required placeholder="Etunimi Sukunimi" /></label>
            {error && <p className="form-error">{error}</p>}
            <div className="portal-actions">
              <button className="primary-button" type="submit" disabled={saving}>Hyväksy lisätyö</button>
              <button className="ghost-button" type="button" disabled={saving || !name.trim()} onClick={() => void respond("REJECTED")}>Hylkää</button>
            </div>
          </form>
        )}
      </section>
    </main>
  );
}

export default function Page() {
  return <Suspense><ExtraWorkApproval /></Suspense>;
}
