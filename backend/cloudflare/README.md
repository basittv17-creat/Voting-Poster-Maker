# Voting Poster Maker — Referral API (Cloudflare)

This is the small server-side part of the Samsung referral edition. The Android
client has no email/password login and does not include Firebase or an analytics
SDK. It uses a random app installation ID plus a SHA-256 pseudonymous device key.
The Worker is the only authority that writes wallet balances.

## Why Cloudflare here

The API is deliberately isolated behind HTTPS. Cloudflare Workers + D1 is the
selected low-cost starter backend; no Cloudflare credentials, database ID or
Samsung app listing ID are committed to Git. Firebase is not required by this
implementation. Adding Firebase later would be a separate backend migration,
not just an account sign-in.

## Create the free development backend

1. Create a Cloudflare account at https://dash.cloudflare.com/.
2. Install Wrangler locally: `npm install --save-dev wrangler`.
3. From this folder, create the D1 database: `npx wrangler d1 create voting-poster-referrals`.
4. Copy the returned database ID into `wrangler.toml` (replace the placeholder).
5. Apply the schema: `npx wrangler d1 execute voting-poster-referrals --file=./schema.sql`.
6. After the app is registered in Seller Portal, replace `GALAXY_STORE_URL` with
   the exact Galaxy Store app-detail URL.
7. Deploy: `npx wrangler deploy`. Record the Worker HTTPS URL.
8. Configure Gradle property `referralApiBaseUrl` to that URL when building the
   Samsung flavor. Keep the value empty in builds before the service is ready.

## Android build properties

The Samsung variant reads two Gradle properties:

- `referralApiBaseUrl`: HTTPS Worker base URL, for example
  `https://voting-poster-referrals.<your-subdomain>.workers.dev`.
- `galaxyStoreAppUrl`: optional public Galaxy Store detail URL used in poster
  attribution text. The actual referral share URL is produced by the Worker.

Set these in a local, untracked `native-android/gradle.properties` or as
repository Actions variables. Do not store API secrets in the Android app. The
Worker currently has no private API key.

## API

- `GET /health` — health check.
- `POST /v1/register` — create or retrieve an anonymous installation wallet;
  a valid Samsung referrer can create one referral event.
- `GET /v1/wallet?installationId=...` — read the balance; requires matching
  `X-Device-Key` request header.

The D1 schema uses unique constraints for device keys, referred installations,
and referral transactions. The batch used to create a referral event, record
its transaction, credit the referrer's wallet and mark the event credited runs
atomically. Repeated API calls therefore do not add the same reward twice.

## Important verification limitations

Samsung's Install Referrer Library is an attribution signal, not proof of a
unique human. The SDK reports the referrer and install timing to the app; this
Worker receives those values from the app and cannot cryptographically verify
that a modified client told the truth. Android ID is pseudonymous and may
change after a factory reset or signing-key/user changes. A determined attacker
can modify a client or use multiple devices. This is a useful first release
foundation, not a 100% fraud-proof cash-payment system.

Before cash conversion or automated payouts, add stronger app/device integrity
checks, server-side anomaly review, clear reward terms and a manual dispute
process. Do not promise users a reward until the real Galaxy Store path has been
tested with the official Samsung library.

## Samsung SDK note

Samsung requires a Samsung account to view the Install Referrer Library's full
integration instructions. The Android code currently has an optional reflective
bridge to the Samsung client API and deliberately does not add an unverified
third-party AAR/Maven dependency. After Seller Portal access, obtain the official
library from Samsung, add its signed-off SDK artifact to the Samsung flavor,
and run an install test on Galaxy Store 4.5.20.1 or newer.

## Privacy

The service stores an installation UUID, a hashed Android ID, referral code,
wallet balance, referral transaction records and timestamps. The Worker hashes
the connecting IP for short-lived registration rate limiting and deletes older
daily counters. Update the published privacy policy before releasing this flavor.
