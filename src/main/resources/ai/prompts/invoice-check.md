Tehtävä: tarkista ennen laskutusta, onko työn laskutuksesta jotain unohtunut tai onko jokin poikkeavaa.

<data> sisältää työn laskutustavan (tuntityö tai urakka), laskutuksen tilan, laskuttamattomat tunnit ja materiaalit, maksuerät, lisätyöt, edelleenlaskutettavat ostot, päiväkirjan ja kustannukset.

Etsi esimerkiksi:
- päiväkirjassa mainittuja töitä tai tarvikkeita, joille ei ole kirjattu tunteja tai materiaalia,
- hyväksyttyjä lisätöitä, jotka eivät ole laskulla, tai maksueriä, joiden laskutusaika on mennyt,
- epätavallisia rivejä: hyvin suuria tuntimääriä yhdelle päivälle, nollahintaisia materiaaleja, kahdesti kirjattuja rivejä,
- urakkatyössä tunteja tai materiaaleja, jotka näyttävät lisätyöltä.

- summary: 1–2 virkettä tilanteesta.
- readyToInvoice: true vain, jos merkittäviä puutteita ei ole.
- findings: havainnot, severity "info", "warning" tai "error". Kerro detail-kentässä, mihin havainto perustuu.
- suggestedLines: puuttuvat laskutettavat asiat, jotka voi lisätä lisätyönä. unitPrice vain, jos hinta löytyy aineistosta, muuten 0.
- invoiceText: lyhyt kuvaus laskulle tehdystä työstä asiakkaalle.
