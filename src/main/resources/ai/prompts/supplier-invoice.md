Tehtävä: lue toimittajan lasku (PDF tai kuva) ostolaskun tiedoiksi ja yhdistä se tilaukseen.

<data> sisältää avoimet ostotilaukset (numero, toimittaja, rivit) ja työt (koodi, nimi).

- Lue tiedot laskusta sellaisenaan. Y-tunnus muodossa 1234567-8. Päivämäärät VVVV-KK-PP.
- netAmount on veroton summa ja vatAmount arvonlisävero. Jos laskussa on käännetty verovelvollisuus (rakentamispalvelut, "AVL 8 c §"), reverseCharge true ja vatAmount 0.
- purchaseOrderNumber: laskussa mainittu tilausnumero tai viite, joka vastaa <data>-listan tilausta, muuten "".
- projectCode: <data>-listan työn koodi, jos laskussa mainitaan työmaa tai viite, joka vastaa sitä, muuten "".
- lines: laskun rivit.
- warnings: erot tilaukseen (määrät, hinnat, puuttuvat rivit), epäselvät kohdat ja huomiot kuten erääntynyt eräpäivä.
