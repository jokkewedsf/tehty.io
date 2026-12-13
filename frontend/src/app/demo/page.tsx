"use client";

import { Suspense, useEffect, useState } from "react";
import { demoLogin } from "@/lib/api";

/** Opens a sales demo from its share link: /demo/?k=<token>, with &rooli=asentaja for the phone view. */
function OpenDemo() {
  const [error, setError] = useState("");

  useEffect(() => {
    const params = new URLSearchParams(window.location.search);
    const token = params.get("k") || "";
    if (!token) {
      setError("Linkistä puuttuu demon tunniste.");
      return;
    }
    demoLogin(token, params.get("rooli") === "asentaja")
      .then(() => { window.location.href = "../"; })
      .catch((reason: unknown) => setError(reason instanceof Error ? reason.message : "Demolinkki ei ole voimassa"));
  }, []);

  return (
    <main className="app-shell login-shell">
      <div className="login-screen">
        <div className="login-card">
          <h1>Kenttä-demo</h1>
          {error
            ? <><p className="form-error">{error}</p><p className="subheading">Pyydä myyjältä uusi linkki. Demot ovat voimassa rajatun ajan.</p></>
            : <p>Avataan esittelyympäristöä…</p>}
        </div>
      </div>
    </main>
  );
}

export default function DemoPage() {
  return <Suspense><OpenDemo /></Suspense>;
}
