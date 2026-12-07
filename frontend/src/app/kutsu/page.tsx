"use client";

import { FormEvent, Suspense, useEffect, useState } from "react";
import { acceptInvite, fetchInvite, type InviteDetails } from "@/lib/api";

function AcceptInvite() {
  const [token, setToken] = useState("");
  const [invite, setInvite] = useState<InviteDetails | null>(null);
  const [error, setError] = useState("");
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    const value = new URLSearchParams(window.location.search).get("token") || "";
    setToken(value);
    if (!value) {
      setError("Linkistä puuttuu kutsun tunniste.");
      return;
    }
    fetchInvite(value).then(setInvite).catch((reason: unknown) => {
      setError(reason instanceof Error ? reason.message : "Kutsu ei ole voimassa");
    });
  }, []);

  const submit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    const password = String(form.get("password") || "");
    if (password !== String(form.get("password2") || "")) {
      setError("Salasanat eivät täsmää");
      return;
    }
    setSaving(true);
    setError("");
    try {
      await acceptInvite(token, password);
      window.location.href = "../";
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : "Kutsun hyväksyminen epäonnistui");
      setSaving(false);
    }
  };

  return (
    <main className="app-shell login-shell">
      <div className="login-screen">
        <div className="login-card">
          <h1>Kenttä</h1>
          {invite ? (
            <>
              <p>Hei {invite.firstName}! {invite.company} kutsui sinut Kenttään. Valitse salasana tunnukselle {invite.email}.</p>
              <form className="login-form" onSubmit={(event) => void submit(event)}>
                <input type="email" name="username" autoComplete="username" value={invite.email} readOnly hidden />
                <label>Salasana (vähintään 10 merkkiä)<input name="password" type="password" autoComplete="new-password" minLength={10} required /></label>
                <label>Salasana uudelleen<input name="password2" type="password" autoComplete="new-password" minLength={10} required /></label>
                {error && <p className="form-error">{error}</p>}
                <button className="primary-button" type="submit" disabled={saving}>{saving ? "Tallennetaan…" : "Ota tunnus käyttöön"}</button>
              </form>
            </>
          ) : (
            <p className={error ? "form-error" : undefined}>{error || "Ladataan kutsua…"}</p>
          )}
        </div>
      </div>
    </main>
  );
}

export default function Page() {
  return <Suspense><AcceptInvite /></Suspense>;
}
