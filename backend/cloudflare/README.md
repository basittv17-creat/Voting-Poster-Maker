# Voting Poster Maker — Cloudflare APK Distribution and Referral Backend

The existing Cloudflare Worker + D1 referral backend now also serves a small APK download page and a release APK stored in a **private R2 bucket**. The Worker streams the APK; the R2 bucket itself does not need public access.

## How website referrals work

1. Each installation receives its own referral code.
2. Its share link is `https://YOUR-WORKER/download?ref=CODE`.
3. The landing page shows the inviter's referral code and a Download APK link.
4. The new user copies that code, installs the APK, opens **Menu → Referral Wallet**, and enters the code.
5. The Worker validates both installation identities, prevents self-referrals and repeat rewards, then credits the inviter's wallet in D1.

**Important limitation:** Android does not automatically pass arbitrary Chrome website query parameters into an APK installed later. This first-party website flow therefore asks the new user to enter the displayed referral code manually. A download or click alone never earns coins. The app's anonymous device key is pseudonymous, not an unforgeable hardware identity; this is not perfect fraud prevention.

## Cloudflare setup

1. Open https://dash.cloudflare.com/ and select the account that owns this Worker.
2. From `backend/cloudflare`, create the D1 database if it does not already exist:
   `npx wrangler d1 create voting-poster-referrals`.
3. Put the returned database ID in `wrangler.toml` (replace `REPLACE_WITH_CLOUDFLARE_D1_DATABASE_ID`). Do not commit credentials or API tokens.
4. Apply the existing schema:
   `npx wrangler d1 execute voting-poster-referrals --file=./schema.sql --remote`.
5. Create the R2 bucket:
   `npx wrangler r2 bucket create voting-poster-apks`.
6. Build a **signed** web APK with the configured release signing key. Do not distribute the unsigned CI artifact. The web edition uses package ID `com.awisogera.votingpostermaker.web`, separate from the Play Store package.
7. Upload the signed APK:
   `npx wrangler r2 object put voting-poster-apks/voting-poster-maker-latest.apk --file=PATH_TO_SIGNED_APK --content-type=application/vnd.android.package-archive --remote`.
8. Deploy the Worker:
   `npx wrangler deploy`.
9. Set the Gradle property `referralApiBaseUrl` to the deployed Worker HTTPS URL when building the web flavor. The app must be built against the same production API URL that serves the download page.

The R2 binding in `wrangler.toml` is `APK_BUCKET`; the object key defaults to `voting-poster-maker-latest.apk`. Keep the bucket private. The Worker is the only public download path.

## Worker routes

- `GET /health` — service health.
- `GET /download?ref=CODE` — referral landing page with manual code instructions.
- `GET /apk/latest` — stream the APK stored in R2.
- `POST /v1/register` — create or retrieve an anonymous wallet.
- `POST /v1/attribute` — apply a manually entered website referral code once per referred installation.
- `GET /v1/wallet?installationId=...` — read a wallet with matching `X-Device-Key` and `X-App-Store: web` headers.

The API writes wallet balances only on the server. D1 uniqueness constraints protect against repeated attribution to the same installation. Rate limits apply to registration and attribution endpoints.

## Android build

The new `web` product flavor is separate from the Play and Samsung flavors and requests INTERNET permission only in the web APK manifest. Its package ID is `com.awisogera.votingpostermaker.web`, allowing it to coexist with the Play Store edition on one phone.

Build/test tasks used by CI include `lintWebRelease`, `testWebReleaseUnitTest`, `assembleWebRelease`, and `bundleWebRelease`. A production APK must be signed with a release key before upload to R2. Never put the keystore or passwords in source code, chat messages, or a committed Gradle properties file; use protected GitHub Actions secrets or a secure local signing environment.

## Updating the APK

Build and verify the next signed web APK, then upload it to the same R2 object key. Keep the Android package ID and signing certificate unchanged for in-place updates. Increment the web flavor's version code for each published update. Test download, signature, installation, first launch, referral code entry, wallet refresh, and duplicate-code rejection before announcing a release.

## Privacy and security notes

The service stores a random installation UUID, a SHA-256 pseudonymous Android ID-derived device key, referral code, wallet balance, referral transactions and timestamps. It hashes the connecting IP for short-lived rate limiting and deletes older daily counters. It does not receive poster images, selected photos or poster contents. Users do not need an email address, phone number or password.

A device key is not a unique-human guarantee and may change after a factory reset or signing-key/user changes. A modified client or multiple devices can still attempt abuse. Before cash conversion or automated payouts, add stronger integrity checks, anomaly review, clear reward terms and a dispute process. Do not describe this MVP as fraud-proof.
