"use client";

import { FormEvent, useState } from "react";
import { request } from "@/lib/api";
import { useData } from "@/lib/use-data";
import { Field, StateMessage } from "./ui";
import { PlanNotice } from "./plan-notice";

type Domain = { id: number; domain: string; verified: boolean; txtName: string; txtValue: string; cnameTarget: string | null };
type Address = { slug: string; url: string | null; baseDomain: string; domains: Domain[] };

/** The company's address (<slug>.tehty.io) and its own domains. Owners only. */
export function AddressPanel() {
  const address = useData<Address>("/admin/address");
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [saving, setSaving] = useState(false);
  const run = async (action: () => Promise<string | void>) => {
    setSaving(true);
    setError("");
    setNotice("");
    try {
      const done = await action();
      if (done) setNotice(done);
      await address.reload();
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : "Tallennus epäonnistui");
    } finally {
      setSaving(false);
    }
  };
  const data = address.data;

  const changeSlug = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const slug = String(new FormData(event.currentTarget).get("slug") || "");
    void run(async () => {
      const saved = await request<Address>("PUT", "/admin/address", { slug });
      return `Osoite on nyt ${saved.url ?? saved.slug}. Vanha osoite ohjaa uuteen.`;
    });
  };
  const addDomain = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const form = event.currentTarget;
    const domain = String(new FormData(form).get("domain") || "");
    void run(async () => {
      await request("POST", "/admin/domains", { domain });
      form.reset();
      return "Verkkotunnus lisätty. Lisää alla näkyvät DNS-tietueet ja tarkista sitten.";
    });
  };

  return (
    <section className="panel address-panel">
      <div className="panel-heading"><div><p className="section-kicker">Osoite</p><h2>Yrityksen osoite</h2></div></div>
      <StateMessage loading={address.loading && !data} error={address.error} onRetry={() => void address.reload()} />
      {data && (
        <>
          {data.url
            ? <p className="address-current"><a href={data.url}>{data.url}</a><span>Käyttäjät kirjautuvat tässä osoitteessa. Sen voi tallentaa puhelimen kotinäytölle.</span></p>
            : <p className="subheading">Yrityskohtaiset osoitteet eivät ole käytössä tällä palvelimella (APP_BASE_DOMAIN puuttuu). Tunnus: {data.slug}</p>}
          <form className="inline-form slug-form" onSubmit={changeSlug}>
            <Field label="Vaihda osoite">
              <span className="slug-input">
                <input name="slug" defaultValue={data.slug} key={data.slug} pattern="[a-z0-9-]{3,40}" required aria-describedby="slug-hint" />
                {data.baseDomain && <em>.{data.baseDomain}</em>}
              </span>
            </Field>
            <button className="ghost-button" type="submit" disabled={saving}>Vaihda</button>
          </form>
          <p className="subheading" id="slug-hint">Pienet kirjaimet a–z, numerot ja väliviiva, 3–40 merkkiä. Vanha osoite ohjaa uuteen.</p>

          <h3 className="purchase-subhead">Oma verkkotunnus</h3>
          <PlanNotice feature="CUSTOM_DOMAIN" />
          <p className="subheading">Esimerkiksi app.yrityksesi.fi. Lisää verkkotunnus, tee DNS-palveluusi alla näkyvät kaksi tietuetta ja tarkista.</p>
          {data.domains.map((domain) => (
            <div className="domain-row" key={domain.id}>
              <div className="domain-head">
                <b>{domain.domain}</b>
                <span className={domain.verified ? "purchase-status allocated" : "purchase-status"}>{domain.verified ? "Käytössä" : "Odottaa tarkistusta"}</span>
              </div>
              {!domain.verified && (
                <dl className="dns-records">
                  <dt>TXT</dt><dd><code>{domain.txtName}</code> → <code>{domain.txtValue}</code></dd>
                  {domain.cnameTarget && <><dt>CNAME</dt><dd><code>{domain.domain}</code> → <code>{domain.cnameTarget}</code></dd></>}
                </dl>
              )}
              <div className="row-actions">
                {!domain.verified && (
                  <button className="primary-button small-button" type="button" disabled={saving}
                    onClick={() => void run(async () => { await request("POST", `/admin/domains/${domain.id}/verify`); return `${domain.domain} on nyt käytössä.`; })}>Tarkista</button>
                )}
                <button className="ghost-button small-button" type="button" disabled={saving}
                  onClick={() => void run(async () => { await request("DELETE", `/admin/domains/${domain.id}`); })}>Poista</button>
              </div>
            </div>
          ))}
          <form className="inline-form slug-form" onSubmit={addDomain}>
            <Field label="Verkkotunnus"><input name="domain" placeholder="app.yrityksesi.fi" required /></Field>
            <button className="ghost-button" type="submit" disabled={saving}>Lisää verkkotunnus</button>
          </form>
          {error && <p className="form-error">{error}</p>}
          {notice && <p className="form-success">{notice}</p>}
        </>
      )}
    </section>
  );
}
