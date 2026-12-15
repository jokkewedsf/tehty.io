# Kenttä for iPhone and Android

The native apps are the same web app (`../frontend`) in a [Capacitor](https://capacitorjs.com) shell. One code base: every feature of the web app is in the apps.

## What the app adds

- **Connecting to the company:** the user logs in with email and password; the app finds their company and continues at its own address (`yritys.tehty.io`). Or they type the address ("Anna yrityksen osoite"), or scan the company's QR code (web app: user menu > Yhdistä puhelin), which opens the app straight into their company.
- **Push notifications:** a technician gets "Uusi käynti" / "Käynti muuttui" when a visit is scheduled; the office gets new customer complaints and customers' answers to extra work. Tapping one opens the job.
- Offline hours, photos and everything else work as in the web app.

## Build

```bash
npm install
npm run android        # builds the web app, syncs, opens Android Studio
npm run ios            # on a Mac with Xcode: npx cap add ios first, then this
```

The Android project (`android/`) is in the repository. The iOS project must be created on a Mac: `npx cap add ios`, then in Xcode add the Push Notifications capability and Associated Domains `applinks:*.tehty.io` and `applinks:tehty.io`.

## Before publishing (needs your accounts)

1. **Apple Developer Program** (99 $/year) and **Google Play Console** (25 $ once).
2. **Push:**
   - Android: create a Firebase project, add the Android app (`io.tehty.kentta`), put `google-services.json` in `android/app/`, and give the server `FCM_PROJECT_ID` and `FCM_SERVICE_ACCOUNT_JSON` (a service account key with the Firebase Messaging role).
   - iPhone: create an APNs key (.p8) in the Apple Developer account and give the server `APNS_KEY_ID`, `APNS_TEAM_ID`, `APNS_PRIVATE_KEY` (the .p8 contents), `APNS_TOPIC=io.tehty.kentta` (and `APNS_SANDBOX=true` for development builds).
3. **App links** (the QR opens the app): set on the server `APP_IOS_APP_ID=TEAMID.io.tehty.kentta`, `APP_ANDROID_PACKAGE=io.tehty.kentta` and `APP_ANDROID_SHA256` (the signing certificate's SHA-256 from Play Console > App integrity).
4. Icons, splash screen, store texts and screenshots (the promo screenshots can be reused), privacy policy URL.
5. When the apps are live, turn off the "Mobiilisovellukset tulossa" switch in Ylläpito > Ominaisuudet.

Without push settings the server only logs notifications, so everything else can be tested before the accounts exist.
