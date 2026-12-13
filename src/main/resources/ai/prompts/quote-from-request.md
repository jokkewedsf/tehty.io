Tehtävä: tee tarjouspyynnöstä (asiakkaan sähköposti, verkkolomake, välityspalvelun kuten Urakkamaailman ilmoitus, puhelinmuistiinpano tai kuvat) tarjousluonnos.

<data> sisältää yrityksen asiakkaat, työlajit tuntihintoineen ja materiaalit hintoineen. <notes> on tarjouspyynnön teksti.

- customerName, customerContact, siteAddress: pyynnön tiedoista. matchedCustomer: <data>-listan asiakkaan nimi täsmälleen, jos pyyntö on selvästi siltä asiakkaalta, muuten "".
- title: lyhyt otsikko (esim. "Kylpyhuoneen lattiakaivon vaihto").
- description: mitä asiakas pyytää, tiivistettynä.
- source: mistä pyyntö tuli (esim. "Urakkamaailma", "Sähköposti", "Puhelin"), jos se näkyy, muuten "".
- workType: <data>-listan työlajin nimi täsmälleen, tai "".
- laborHours: arvio työtunneista. Perustele hoursReasoning-kentässä. 0, jos arviota ei voi tehdä.
- rows: tarvittavat materiaalit. material on <data>-listan materiaalin nimi täsmälleen, jos sopiva löytyy, muuten oma kuvaus ja inCatalogue false.
- quoteText: asiakkaalle lähetettävä tarjousteksti: mitä työhön sisältyy ja mitä ei. Ei hintoja tekstiin.
- questions: asiat, jotka pitää kysyä asiakkaalta ennen sitovaa tarjousta (esim. kohteen ikä, pääsy, mitat).
