# Sales demos

A demo is its own company filled with realistic Finnish sample data for one industry. It is marked **DEMO** everywhere, never sends email, can be put back to its starting state with one click, and is deleted automatically when it expires (14 days by default, at most 90).

## Preparing a demo (2 minutes)

Tip: in *Uusi demo*, open *Täytä yrityksen tiedoista tekoälyllä* and paste the prospect's website text; the form fills itself and you check it.


1. Log in as a platform admin and open **Ylläpito > Uusi demo**.
2. Choose the industry: LVI ja putkityöt, Sähkötyöt, Rakentaminen ja remontit or Kiinteistöhuolto.
3. Optional, to make it feel like the prospect's own system:
   - **Yrityksen nimi, Y-tunnus, logo:** shown in the app and on invoices.
   - **Paikkakunta:** customers and sites move to that town.
   - **Palvelut:** one per line; they become the first work types.
   - **Esimerkkiasiakkaat:** one per line, e.g. their real reference customers' names; they replace the sample customers (names ending in Oy, As Oy, Ky… become company customers).
   - **Hintataso:** edullinen (−10 %), tavallinen or korkea (+15 %) on hourly rates, sales prices and contract amounts.
4. **Luo demo**. Copy the share link (it is shown once; *Uusi jakolinkki* makes a new one and stops the old one).

The share link logs the opener in as the owner without a password. Add `&rooli=asentaja` to open the technician's phone view. Send the link to the prospect after the meeting so they can try it themselves.

## The 10-minute demo

The demo opens with **Esittelykierros**, a guided tour that moves through these steps. Start it again any time from the blue DEMO bar.

| Min | Where | Show | Say |
| --- | --- | --- | --- |
| 0–1 | Koti | Today's visits, unbilled hours, overdue invoices | "Aamulla näet yhdellä silmäyksellä, mitä tänään tapahtuu ja missä on rahaa kiinni." |
| 1–2 | Asiakkaat | Housing companies, businesses, private customers | "Kotitalousvähennys lasketaan yksityisasiakkaille automaattisesti." |
| 2–3 | Tarjoukset | The pipeline: requests from the phone, web and Urakkamaailma, each with an owner and a follow-up date; price a request; open the sent quote with *Asiakkaan näkymä* | "Yhtään tarjouspyyntöä ei unohdu: jokaisella on vastuuhenkilö ja seuraava yhteydenottopäivä, ja näet voittoprosenttisi." |
| 3–5 | Työt | Open the active job: the tiles show what needs attention. Show *Päiväkirja*, *Reklamaatiot* (a customer complaint with status), *Laskutus* (billing status) and *Kannattavuus* (value, costs, margin) | "Kaikki työn asiat ovat yhdessä paikassa, ja näet heti, mitä on laskuttamatta ja paljonko työ tuottaa." |
| 5–6 | Taulut, then Aikataulu | On the board, drag a new request to *Sovittu*; then in the schedule drag a job to another technician | "Kaikki työt näkyvät taululla, ja asentaja näkee aikataulun muutoksen heti puhelimessaan ja omassa kalenterissaan." |
| 6–7 | Oma päivä (or the `&rooli=asentaja` link on a phone) | Open today's visit: timer, checklist, photos, extra work, signature | "Asentaja kirjaa kaiken työmaalla, ja toimisto näkee sen saman tien." |
| 7–8 | Tunnit | Approve the week's hours | "Hyväksytyt tunnit menevät laskulle ja palkanlaskentaan." |
| 8–9 | Laskut | Open an invoice: reference number, bank barcode, VAT 25.5 %, household credit; download the PDF | "Lasku on valmis lähetettäväksi suoraan työstä." |
| 9–10 | Raportit | Job margins | "Näet jokaisen työn katteen ja sen, missä budjetti ylittyy." |

If the prospect asks about AI (or there is time left), show three drafts. Each takes 10–60 seconds; in the browser-only demo they are sample drafts:

- *Päiväkirja > Kirjoita muistiinpanoista*: dictate a sentence or two and attach a photo. "Asentaja sanelee pari lausetta autossa, ja päiväkirja on valmis tarkistettavaksi."
- *Laskutus > Tarkista ennen laskutusta*: "Ennen laskua tekoäly kertoo, onko jotain jäänyt laskuttamatta."
- *Tarjoukset > Pyyntö tekstistä*: paste an email or an Urakkamaailma listing. "Tarjouspyyntö on valmiina sekunneissa, kysymyksineen."

Always point at the *Tekoälyn luonnos* label: "Tekoäly ehdottaa, ihminen päättää."

Finish with: "Kokeile vapaasti. *Palauta alkutilanne* tuo demon takaisin alkuperäiseen tilaan."

## Rules

- A demo is a separate company with `demo = true`; it never shares data with real customers. Its people have `.invalid` email addresses, and the email outbox never sends to those.
- Anyone logged in to a demo can reset it (**Palauta alkutilanne**); platform admins can also reset, extend (+14 days), make a new link or delete it in Ylläpito.
- Expired demos are deleted with all their data by a nightly job.

## The data format

Templates live in `src/main/resources/demo-templates/*.json` in the `tenant-seed.v1` format (`TenantSeed`). Dates are days relative to the import day, so a demo is always current. `SeedValidator` lists every problem with its path; `SeedImporter` creates everything in one transaction through the app's own services. The same format is what an AI-generated demo will produce (Phase 5).
