import type { Metadata } from "next";
import Link from "next/link";

export const metadata: Metadata = { title: "Yhdistä puhelin – Kenttä" };

/**
 * The "Yhdistä puhelin" QR code points here. With the Kenttä app installed the phone opens the app
 * instead (app links); without it, this page leads to Kenttä in the browser.
 */
export default function ConnectPage() {
  return (
    <main className="portal">
      <section className="portal-card">
        <p className="eyebrow">Kenttä puhelimeen</p>
        <h1>Avaa Kenttä</h1>
        <p>Jos Kenttä-sovellus on asennettu, tämä linkki avaa sen suoraan yrityksesi Kenttään.</p>
        <p>Ilman sovellusta Kenttä toimii selaimessa. Avaa se ja valitse selaimen valikosta &quot;Lisää kotinäytölle&quot;, niin se aukeaa kuin sovellus.</p>
        <Link className="primary-button review-link" href="/">Avaa Kenttä selaimessa</Link>
        <p className="hint">iPhone- ja Android-sovellukset App Storeen ja Google Playhin ovat tulossa.</p>
      </section>
    </main>
  );
}
