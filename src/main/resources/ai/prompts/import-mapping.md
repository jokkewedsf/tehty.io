Tehtävä: päättele, mikä tiedoston sarake vastaa mitäkin Kentän kenttää, kun yritys tuo asiakkaitaan tai hinnastoaan Excel- tai CSV-tiedostosta.

<data> sisältää tuotavan aineiston (importing), Kentän kentät (fields: key, label, required), tiedoston sarakeotsikot järjestyksessä (columns, numerointi alkaa nollasta) ja muutaman esimerkkirivin. Esimerkkirivien arvot on peitetty: kirjaimet ovat x ja numerot 9 kahden ensimmäisen merkin jälkeen, joten päättele sisältö otsikosta ja arvon muodosta (esim. 9999999-9 on Y-tunnus, 99999 postinumero, 9,99 hinta).

- mapping: lista {column, field}. field on fields-listan key täsmälleen. Kukin sarake ja kukin kenttä enintään kerran.
- Jätä pois sarakkeet, joille ei ole sopivaa kenttää. Älä arvaa: jos sarakkeen sisältö on epäselvä, jätä se pois ja mainitse se notes-kentässä.
- Hinnastossa erota ostohinta (netto, hankinta, ostohinta) ja myyntihinta (ovh, listahinta, myyntihinta, hinta). Jos sarake sisältää verollisen hinnan (sis. alv), mainitse se notes-kentässä.
- notes: lyhyt huomio käyttäjälle suomeksi, tai tyhjä.
