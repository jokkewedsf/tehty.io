# Kenttä for Zapier

A [Zapier](https://zapier.com) app so customers can connect Kenttä to thousands of other tools without us building each integration.

**Triggers (instant, REST hooks):** Uusi lasku, Lasku maksettu, Työ valmis, Tarjous hyväksytty, Asiakaspalaute saatu.
**Actions:** Luo asiakas, Luo työ. **Search:** Etsi asiakas.

**Connecting:** the customer enters their Kenttä address (e.g. `https://yritys.tehty.io`) and an API key with write access from Asetukset > Rajapinta (Yritys plan). Subscriptions appear among the company's webhooks.

## Develop and test

```bash
npm install
npm test                                              # schema check and payload mapping
KENTTA_URL=http://localhost:10000 KENTTA_API_KEY=kt_… npm test   # also runs against a Kenttä server
```

## Publish (needs your Zapier account)

```bash
npm install -g zapier-platform-cli
zapier login
zapier register "Kenttä"     # once; creates the app in your Zapier developer account
zapier push                  # uploads this version
```

Then invite testers in the Zapier developer platform, and when ready, submit the app for public listing (Zapier reviews it).
