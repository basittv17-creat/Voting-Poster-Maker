# Voting Poster Maker — Web APK Distribution and Referral Backend

This is the **website-download edition only**. It uses Cloudflare Workers + D1 for anonymous referral wallets and GitHub Releases to host the signed Android APK. It does not use Firebase, R2, Galaxy Store, or Samsung install-referrer services.

## How the web referral flow works

1. On first app launch, the Web APK registers an anonymous wallet and receives a referral code.
2. Sharing the referral link creates a Worker URL: `/download?ref=CODE`.
3. The landing page shows the inviter's code and links to the signed APK.
4. After installing and opening the app, the new user opens Menu → Referral Wallet and manually enters the inviter's code.
5. The Worker accepts one referral for a new installation during its first 7 days and credits the inviter once with 100 coins.

The app's poster-share reward endpoint records a unique share-action event and awards 10 coins, with a maximum of 20 recorded events per wallet per UTC day. This is an app-reported action, not independent proof that a poster was delivered to WhatsApp or another service. Repeated event IDs are idempotent.

A click or APK download does not earn coins. Android does not automatically pass arbitrary browser URL parameters into a separately installed APK, so the referral code is entered manually.

## Cloudflare resources

- Worker: `voting-poster-referrals`
- D1 database: `voting-poster-referrals`
- D1 binding: `DB`
- No R2 bucket or paid storage product is required.

The database schema and store column are already applied. Existing historical rows remain in D1, but the active Worker accepts **Web installations only**.

## Deploy and APK publishing

From this directory, with Wrangler authenticated to the intended Cloudflare account:

```sh
npx wrangler deploy
```

The production Worker currently redirects to the published signed GitHub Release asset `web-v1.0.3/Voting-Poster-Maker-web.apk`. The repository's next candidate is Web APK 10.6 / versionCode 16, tag `web-v1.0.4`; do not change the production redirect until that release and its APK checksum asset have actually been published and verified.

The app package ID remains `com.awisogera.votingpostermaker`. Keep the release signing certificate stable for in-place APK updates and increment versionCode for each public release. Do not distribute unsigned CI artifacts.

## Routes

- `GET /health` — service health and D1 connectivity.
- `GET /download?ref=CODE` — referral landing page.
- `GET /apk/latest` — redirects to the configured signed GitHub Release APK.
- `POST /v1/register` — create or retrieve a Web-only anonymous wallet.
- `POST /v1/attribute` — apply a manually entered Web referral code once per referred installation.
- `POST /v1/poster-share` — record a unique poster-share action, subject to the daily limit.
- `GET /v1/wallet?installationId=...` — read a wallet using its matching device-key header.

## Privacy, rewards and limitations

- No email, phone number, password or user login is required.
- The backend stores an installation UUID, a pseudonymous Android-ID-derived device key, referral code, wallet balance, transactions and timestamps.
- It stores a short-lived SHA-256 digest of the connecting IP for registration/referral rate limiting; it does not store the raw IP address.
- The device key is pseudonymous, not hardware attestation. Reinstall/reset behavior and determined abuse can bypass the one-device assumption; this MVP is not fraud-proof.
- Referral attribution is limited to one event per referred installation and a 7-day window.
- The poster-share reward is based on an app-reported share action and cannot prove that the user actually delivered the poster.
- Download-click analytics, a public admin dashboard, cash-out processing and payout verification are not implemented.
- The wallet's withdrawal screen is informational only; coin balances are not redeemable for cash at this stage.
