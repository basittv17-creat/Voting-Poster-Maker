# Voting Poster Maker — GitHub APK Distribution and Referral Backend

This project uses Cloudflare Workers + D1 for referral wallets and GitHub Releases for APK hosting. It does **not** use Cloudflare R2 or require R2 billing activation.

## Website referral flow

1. Each app installation receives an anonymous wallet and referral code.
2. Sharing creates a Worker URL: `/download?ref=CODE`.
3. The landing page displays the code and sends the visitor to the APK hosted in GitHub Releases.
4. After installing and opening the app, the new user opens Menu → Referral Wallet and enters the inviter's code.
5. The Worker checks the new installation and credits the inviter once in D1.

A click or APK download never earns coins. Android does not automatically pass arbitrary Chrome URL parameters into a separately installed APK, so the code is entered manually. The anonymous Android ID-derived key is pseudonymous and not a proof of a unique human; this MVP is not fraud-proof.

## Cloudflare resources

- Worker: `voting-poster-referrals`
- D1 database: `voting-poster-referrals`
- D1 binding: `DB`
- No R2 bucket or paid storage product is used.

The database has been created in the connected Cloudflare account and its schema applied. Its ID is stored in `wrangler.toml`.

## Deploy

From this directory, with Wrangler authenticated to the intended Cloudflare account:

```sh
npx wrangler deploy
```

The APK URL is configured through `APK_DOWNLOAD_URL` in `wrangler.toml` and points to the signed GitHub Release asset `web-v1.0.3/Voting-Poster-Maker-web.apk`. The Play, Samsung and Web flavors use the same Android package ID (`com.awisogera.votingpostermaker`) and must keep the same release signing certificate. The current Web APK is version 10.5, versionCode 15, published as `web-v1.0.3`. Do not distribute unsigned CI artifacts. The public landing page is `https://voting-poster-referrals.votingpostermaker.workers.dev/download`.

## Routes

- `GET /health` — service health.
- `GET /download?ref=CODE` — referral landing page.
- `GET /apk/latest` — redirects to the latest GitHub Release APK asset.
- `POST /v1/register` — create or retrieve an anonymous wallet.
- `POST /v1/attribute` — apply a manually entered website referral code once per referred installation.
- `GET /v1/wallet?installationId=...` — read wallet using matching device-key headers.

## Android

The `play`, `samsung` and `web` product flavors share package ID `com.awisogera.votingpostermaker`; there is no `.web` application ID suffix. This preserves a single app identity, so every store release must use the same signing key and a monotonically increasing shared versionCode. The release APK must be signed with the same release key for future in-place updates. Keep the package ID and signing certificate stable and increment the version code for every release.

## Privacy and security

The backend stores an installation UUID, pseudonymous device key, referral code, wallet balance, transactions and timestamps. It stores a short-lived SHA-256 digest of the connecting IP for rate limiting. Users do not need email, phone number or a password. Before cash conversion or payouts, add stronger integrity checks, anomaly review, clear reward terms and a dispute process.
