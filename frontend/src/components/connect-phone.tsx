"use client";

import { useEffect, useState } from "react";
import QRCode from "qrcode";
import { request } from "@/lib/api";
import { MAIN_SERVER, nativeServer, normaliseServer, switchServer } from "@/lib/native";
import { Modal } from "./ui";

/** User menu > Yhdistä puhelin: a QR code of this company's Kenttä link. Scanned with the phone camera it opens the app (or Kenttä in the browser). */
export function ConnectPhone({ onClose }: { onClose: () => void }) {
  const link = `${window.location.origin}${process.env.NEXT_PUBLIC_BASE_PATH ?? ""}/yhdista/`;
  const [svg, setSvg] = useState("");
  const [note, setNote] = useState("");
  useEffect(() => {
    void QRCode.toString(link, { type: "svg", margin: 1, width: 220, color: { dark: "#15202b", light: "#ffffff" } }).then(setSvg);
  }, [link]);
  return (
    <Modal title="Yhdistä puhelin" kicker="Kenttä-sovellus" onClose={onClose}>
      <p className="hint">Skannaa koodi puhelimen kameralla. Jos Kenttä-sovellus on asennettu, se avautuu valmiiksi yrityksesi Kenttään; muuten Kenttä avautuu selaimessa, josta sen voi lisätä kotinäytölle.</p>
      {/* The SVG is generated here from our own link, not from user content. */}
      <div className="qr-box" role="img" aria-label={`QR-koodi: ${link}`} dangerouslySetInnerHTML={{ __html: svg }} />
      <p className="qr-link">{link}</p>
      <div className="modal-actions">
        <button className="ghost-button" type="button" onClick={() => void request("POST", "/me/devices/test")
          .then(() => setNote("Testi-ilmoitus lähetetty puhelimiisi, joissa sovellus on kirjautuneena."))
          .catch((e: unknown) => setNote(e instanceof Error ? e.message : "Ilmoitusta ei voitu lähettää"))}>Lähetä testi-ilmoitus</button>
        <button className="primary-button" type="button" onClick={onClose}>Valmis</button>
      </div>
      {note && <p className="hint" role="status">{note}</p>}
    </Modal>
  );
}

/** Login screen in the native app: which company's Kenttä this is, and a way to change it. */
export function NativeServerLine() {
  const server = nativeServer() ?? MAIN_SERVER;
  const host = new URL(server).host;
  return (
    <p className="login-switch">
      {server === MAIN_SERVER ? "Kirjaudu sähköpostilla, niin sovellus löytää yrityksesi." : `Yritys: ${host}`}{" "}
      <button type="button" className="link-button" onClick={() => {
        const answer = window.prompt("Yrityksesi Kenttä-osoite (esim. yritys.tehty.io)", server === MAIN_SERVER ? "" : host);
        if (answer === null) return;
        const origin = answer.trim() === "" ? null : normaliseServer(answer);
        if (answer.trim() !== "" && !origin) { window.alert("Osoite ei kelpaa."); return; }
        switchServer(origin);
      }}>{server === MAIN_SERVER ? "Anna yrityksen osoite" : "Vaihda"}</button>
    </p>
  );
}
