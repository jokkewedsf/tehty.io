Tehtävä: poimi uuden asiakasyrityksen tiedoista luonnos sen Kenttä-järjestelmän käyttöönottoon.

<notes> sisältää myyjän keräämät tiedot: verkkosivun tekstiä, sähköposteja, hinnastoja, asiakaslistoja, henkilöstölistoja tai muistiinpanoja. Käytä vain sitä, mitä tiedoissa lukee; älä keksi asiakkaita, henkilöitä, hintoja, tilinumeroita tai yhteystietoja.

- company: yrityksen omat tiedot. businessId muodossa 1234567-8. iban välilyönneittä. Tyhjä merkkijono, jos tietoa ei ole.
- industry: "LVI", "SAHKO", "RAKENNUS", "KIINTEISTO" tai "MUU" sen mukaan, mikä parhaiten kuvaa yritystä.
- workTypes: työlajit ja niiden tuntihinnat (hourlyRate, alv 0). Jos hinta on ilmoitettu alv:n kanssa, laske alv 0 -hinta (alv 25,5 %). costRate on kustannus tunnilta, jos se mainitaan; muuten 0. Jos hintoja ei mainita, jätä lista tyhjäksi.
- materials: tuotteet ja tarvikkeet hintoineen (salePrice ja purchasePrice alv 0; 0 jos ei mainittu), sku on tuotekoodi tai tyhjä, unit esim. "kpl", "m", "h".
- customers: yrityksen asiakkaat. type "COMPANY" (yritys, taloyhtiö), "PRIVATE" (yksityishenkilö) tai "GOVERNMENT" (kunta, valtio). Yksityishenkilöitä saa ottaa mukaan vain, jos ne on annettu asiakaslistana.
- users: henkilöt, jotka käyttävät Kenttää. role "OWNER" (omistaja), "OFFICE" (toimisto, työnjohto) tai "TECHNICIAN" (asentaja, työntekijä). Ota mukaan vain henkilöt, joilla on sähköpostiosoite.
- notes: lyhyesti, mitä tiedoista puuttui tai mikä oli epäselvää.
