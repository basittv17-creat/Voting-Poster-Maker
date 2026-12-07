export interface Env {
  DB: D1Database;
  APK_DOWNLOAD_URL?: string;
  GALAXY_STORE_URL?: string;
  COINS_PER_REFERRAL?: string;
  ALLOWED_ORIGIN?: string;
}

type RegisterBody = {
  installationId?: unknown;
  deviceKey?: unknown;
  store?: unknown;
  referrerStatus?: unknown;
  rawReferrer?: unknown;
  clickTimestampSeconds?: unknown;
  installBeginTimestampSeconds?: unknown;
  referralCode?: unknown;
};

type WalletRow = {
  installation_id: string;
  referral_code: string;
  balance: number;
  store: "samsung" | "web";
};

const CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
const MAX_BODY_BYTES = 8_192;
const MAX_REFERRER_AGE_SECONDS = 7 * 24 * 60 * 60;
const MAX_CLOCK_SKEW_SECONDS = 5 * 60;

function json(data: unknown, status = 200, origin = "*"): Response {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      "content-type": "application/json; charset=utf-8",
      "cache-control": "no-store",
      "access-control-allow-origin": origin,
      "access-control-allow-methods": "GET, POST, OPTIONS",
      "access-control-allow-headers": "Content-Type, X-Device-Key, X-App-Store",
      "vary": "Origin",
    },
  });
}

function isUuid(value: unknown): value is string {
  return typeof value === "string" &&
    /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(value);
}

function isDeviceKey(value: unknown): value is string {
  return typeof value === "string" && /^[0-9a-f]{64}$/i.test(value);
}

function parseReferralCode(raw: unknown): string | null {
  if (typeof raw !== "string" || raw.length > 2_048) return null;
  const candidates = [raw, decodeURIComponentSafe(raw)];
  for (const candidate of candidates) {
    const params = new URLSearchParams(candidate.replace(/^\?/, ""));
    const nested = params.get("referrer");
    if (nested) {
      const code = new URLSearchParams(nested).get("ref");
      if (code && /^[A-Z2-9]{6,12}$/i.test(code)) return code.toUpperCase();
    }
    const direct = params.get("ref");
    if (direct && /^[A-Z2-9]{6,12}$/i.test(direct)) return direct.toUpperCase();
  }
  return null;
}

function decodeURIComponentSafe(value: string): string {
  try { return decodeURIComponent(value); } catch { return value; }
}

function attributionIsPlausible(body: RegisterBody, nowSeconds: number): boolean {
  if (body.referrerStatus !== "available") return false;
  const click = Number(body.clickTimestampSeconds);
  const install = Number(body.installBeginTimestampSeconds);
  if (!Number.isSafeInteger(click) || !Number.isSafeInteger(install)) return false;
  if (click <= 0 || install <= 0) return false;
  if (click > nowSeconds + MAX_CLOCK_SKEW_SECONDS ||
      install > nowSeconds + MAX_CLOCK_SKEW_SECONDS) return false;
  if (install < click || install - click > MAX_REFERRER_AGE_SECONDS) return false;
  return parseReferralCode(body.rawReferrer) !== null;
}

function referralUrl(env: Env, code: string, requestUrl: string, store: string): string | null {
  if (store === "web") {
    const url = new URL("/download", requestUrl);
    url.searchParams.set("ref", code);
    return url.toString();
  }
  if (!env.GALAXY_STORE_URL || env.GALAXY_STORE_URL.includes("REPLACE_WITH")) return null;
  try {
    const url = new URL(env.GALAXY_STORE_URL);
    if (url.protocol !== "https:") return null;
    // The referrer payload is parsed by Samsung's Install Referrer service
    // after the Galaxy Store install. The real app detail URL is set in the
    // Worker environment after Seller Portal creates the app listing.
    url.searchParams.set("referrer", `ref=${code}`);
    return url.toString();
  } catch {
    return null;
  }
}

function randomCode(): string {
  const random = new Uint8Array(8);
  crypto.getRandomValues(random);
  return Array.from(random, value => CODE_ALPHABET[value % CODE_ALPHABET.length]).join("");
}

async function getWallet(env: Env, installationId: string): Promise<WalletRow | null> {
  return env.DB.prepare(
    `SELECT i.installation_id, i.referral_code, w.balance, i.store
       FROM installations i
       JOIN wallets w ON w.installation_id = i.installation_id
      WHERE i.installation_id = ?`,
  ).bind(installationId).first<WalletRow>();
}

async function rateLimitRegister(request: Request, env: Env, now: Date): Promise<boolean> {
  const ip = request.headers.get("CF-Connecting-IP") || "unknown";
  const day = now.toISOString().slice(0, 10);
  // Store only a short-lived SHA-256 digest, not the raw IP address.
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(ip));
  const ipHash = Array.from(new Uint8Array(digest), b => b.toString(16).padStart(2, "0")).join("");
  const row = await env.DB.prepare(
    `INSERT INTO ip_rate_limits(ip_hash, utc_day, hits)
     VALUES(?, ?, 1)
     ON CONFLICT(ip_hash, utc_day) DO UPDATE SET hits = hits + 1
     RETURNING hits`,
  ).bind(ipHash, day).first<{ hits: number }>();
  await env.DB.prepare("DELETE FROM ip_rate_limits WHERE utc_day < ?")
    .bind(new Date(now.getTime() - 3 * 86_400_000).toISOString().slice(0, 10)).run();
  return (row?.hits ?? 0) <= 100;
}

async function register(request: Request, env: Env, origin: string): Promise<Response> {
  const length = Number(request.headers.get("Content-Length") || "0");
  if (length > MAX_BODY_BYTES) return json({ ok: false, error: "request_too_large" }, 413, origin);

  let body: RegisterBody;
  try {
    const rawBody = await request.text();
    if (new TextEncoder().encode(rawBody).byteLength > MAX_BODY_BYTES) {
      return json({ ok: false, error: "request_too_large" }, 413, origin);
    }
    body = JSON.parse(rawBody) as RegisterBody;
  } catch {
    return json({ ok: false, error: "invalid_json" }, 400, origin);
  }

  if (!isUuid(body.installationId) || !isDeviceKey(body.deviceKey) || !(body.store === "samsung" || body.store === "web")) {
    return json({ ok: false, error: "invalid_installation" }, 400, origin);
  }

  const now = new Date();
  if (!await rateLimitRegister(request, env, now)) {
    return json({ ok: false, error: "rate_limit_exceeded" }, 429, origin);
  }
  const nowSeconds = Math.floor(now.getTime() / 1000);

  // A repeat request or app-data reset on the same Android ID returns the
  // existing canonical wallet and never creates another referral reward.
  const existing = await env.DB.prepare(
    `SELECT i.installation_id, i.referral_code, w.balance, i.store
       FROM installations i
       JOIN wallets w ON w.installation_id = i.installation_id
      WHERE i.device_key = ?
      LIMIT 1`,
  ).bind(body.deviceKey).first<WalletRow>();

  let wallet = existing;
  let referralStatus = "none";
  if (existing) {
    if (existing.store !== body.store) {
      return json({ ok: false, error: "installation_store_mismatch" }, 409, origin);
    }
    await env.DB.prepare("UPDATE installations SET last_seen_at = ? WHERE installation_id = ?")
      .bind(nowSeconds, existing.installation_id).run();
    const previousEvent = await env.DB.prepare(
      "SELECT status FROM referral_events WHERE referred_installation_id = ?",
    ).bind(existing.installation_id).first<{ status: string }>();
    referralStatus = previousEvent?.status ?? "existing";
  } else {
    let code = "";
    for (let attempt = 0; attempt < 8; attempt++) {
      const candidate = randomCode();
      const used = await env.DB.prepare(
        "SELECT 1 AS found FROM installations WHERE referral_code = ?",
      ).bind(candidate).first<{ found: number }>();
      if (!used) { code = candidate; break; }
    }
    if (!code) return json({ ok: false, error: "code_generation_failed" }, 503, origin);

    // Installation and zero-balance wallet are created atomically.
    await env.DB.batch([
      env.DB.prepare(
        "INSERT OR IGNORE INTO installations(installation_id, device_key, referral_code, store, created_at, last_seen_at) VALUES(?, ?, ?, ?, ?, ?)",
      ).bind(body.installationId, body.deviceKey, code, String(body.store), nowSeconds, nowSeconds),
      env.DB.prepare(
        "INSERT OR IGNORE INTO wallets(installation_id, balance, updated_at) SELECT installation_id, 0, ? FROM installations WHERE installation_id = ?",
      ).bind(nowSeconds, body.installationId),
    ]);

    wallet = await env.DB.prepare(
      `SELECT i.installation_id, i.referral_code, w.balance, i.store
         FROM installations i JOIN wallets w ON w.installation_id = i.installation_id
        WHERE i.device_key = ? LIMIT 1`,
    ).bind(body.deviceKey).first<WalletRow>();

    const codeFromStore = body.store === "samsung" && attributionIsPlausible(body, nowSeconds)
      ? parseReferralCode(body.rawReferrer)
      : null;

    if (wallet && codeFromStore) {
      const coins = Math.max(1, Math.min(10_000, Number(env.COINS_PER_REFERRAL) || 100));
      const eventId = crypto.randomUUID();
      const transactionId = crypto.randomUUID();
      await env.DB.batch([
        // UNIQUE(referred_installation_id) plus INSERT SELECT prevents repeat credit.
        env.DB.prepare(
          `INSERT OR IGNORE INTO referral_events(
             id, referrer_installation_id, referred_installation_id, referrer_code,
             coins, status, created_at
           )
           SELECT ?, owner.installation_id, ?, owner.referral_code, ?, 'pending', ?
             FROM installations owner
            WHERE owner.referral_code = ?
              AND owner.store = 'samsung'
              AND owner.installation_id <> ?
              AND EXISTS(SELECT 1 FROM installations referred WHERE referred.installation_id = ?)
              AND NOT EXISTS(
                SELECT 1 FROM referral_events prior
                 WHERE prior.referred_installation_id = ?
              )`,
        ).bind(
          eventId, wallet.installation_id, coins, nowSeconds, codeFromStore,
          wallet.installation_id, wallet.installation_id, wallet.installation_id,
        ),
        env.DB.prepare(
          `INSERT OR IGNORE INTO coin_transactions(
             id, installation_id, delta, reason, referral_event_id, created_at
           )
           SELECT ?, referrer_installation_id, coins, 'samsung_referral_attributed', id, ?
             FROM referral_events
            WHERE id = ? AND status = 'pending'`,
        ).bind(transactionId, nowSeconds, eventId),
        env.DB.prepare(
          `UPDATE wallets
              SET balance = balance + (
                SELECT coins FROM referral_events WHERE id = ? AND status = 'pending'
              ), updated_at = ?
            WHERE installation_id = (
              SELECT referrer_installation_id FROM referral_events WHERE id = ? AND status = 'pending'
            )
              AND EXISTS(SELECT 1 FROM coin_transactions WHERE referral_event_id = ?)`,
        ).bind(eventId, nowSeconds, eventId, eventId),
        env.DB.prepare(
          `UPDATE referral_events SET status = 'credited', credited_at = ?
            WHERE id = ? AND status = 'pending'
              AND EXISTS(SELECT 1 FROM coin_transactions WHERE referral_event_id = ?)`,
        ).bind(nowSeconds, eventId, eventId),
      ]);

      const event = await env.DB.prepare(
        "SELECT status FROM referral_events WHERE referred_installation_id = ?",
      ).bind(wallet.installation_id).first<{ status: string }>();
      referralStatus = event?.status ?? "rejected";
    } else if (body.referrerStatus === "available") {
      referralStatus = "invalid_or_unmatched";
    } else {
      referralStatus = "unattributed";
    }
  }

  if (!wallet) return json({ ok: false, error: "wallet_unavailable" }, 503, origin);
  const latest = await getWallet(env, wallet.installation_id);
  if (!latest) return json({ ok: false, error: "wallet_unavailable" }, 503, origin);

  return json({
    ok: true,
    installationId: latest.installation_id,
    referralCode: latest.referral_code,
    balance: latest.balance,
    referralUrl: referralUrl(env, latest.referral_code, request.url, String(body.store)),
    referralStatus,
  }, 200, origin);
}


async function attributeWebReferral(request: Request, env: Env, origin: string): Promise<Response> {
  let body: RegisterBody;
  try {
    const rawBody = await request.text();
    if (new TextEncoder().encode(rawBody).byteLength > MAX_BODY_BYTES) {
      return json({ ok: false, error: "request_too_large" }, 413, origin);
    }
    body = JSON.parse(rawBody) as RegisterBody;
  } catch { return json({ ok: false, error: "invalid_json" }, 400, origin); }

  const code = typeof body.referralCode === "string" ? body.referralCode.trim().toUpperCase() : "";
  if (body.store !== "web" || !isUuid(body.installationId) ||
      !isDeviceKey(body.deviceKey) || !/^[A-Z2-9]{6,12}$/.test(code)) {
    return json({ ok: false, error: "invalid_referral_code" }, 400, origin);
  }

  const now = new Date();
  if (!await rateLimitRegister(request, env, now)) {
    return json({ ok: false, error: "rate_limit_exceeded" }, 429, origin);
  }
  const referred = await env.DB.prepare(
    `SELECT i.installation_id, i.referral_code, w.balance, i.created_at
       FROM installations i JOIN wallets w ON w.installation_id = i.installation_id
      WHERE i.installation_id = ? AND i.device_key = ? AND i.store = 'web'`,
  ).bind(body.installationId, body.deviceKey).first<WalletRow & { created_at: number }>();
  if (!referred) return json({ ok: false, error: "wallet_not_found" }, 404, origin);
  const registrationAge = Math.floor(now.getTime() / 1000) - referred.created_at;
  if (registrationAge < 0 || registrationAge > 7 * 24 * 60 * 60) {
    return json({ ok: false, error: "referral_window_expired" }, 410, origin);
  }

  const owner = await env.DB.prepare(
    "SELECT installation_id FROM installations WHERE referral_code = ?",
  ).bind(code).first<{ installation_id: string }>();
  if (!owner || owner.installation_id === referred.installation_id) {
    return json({ ok: false, error: "referral_code_not_found_or_self" }, 404, origin);
  }

  const previous = await env.DB.prepare(
    "SELECT status FROM referral_events WHERE referred_installation_id = ?",
  ).bind(referred.installation_id).first<{ status: string }>();
  let status = previous?.status ?? "rejected";
  if (!previous) {
    const coins = Math.max(1, Math.min(10_000, Number(env.COINS_PER_REFERRAL) || 100));
    const eventId = crypto.randomUUID();
    const transactionId = crypto.randomUUID();
    const nowSeconds = Math.floor(now.getTime() / 1000);
    await env.DB.batch([
      env.DB.prepare(
        `INSERT OR IGNORE INTO referral_events(
           id, referrer_installation_id, referred_installation_id, referrer_code,
           coins, status, created_at
         )
         SELECT ?, owner.installation_id, ?, owner.referral_code, ?, 'pending', ?
           FROM installations owner
          WHERE owner.referral_code = ? AND owner.store = 'web' AND owner.installation_id <> ?
            AND EXISTS(SELECT 1 FROM installations referred WHERE referred.installation_id = ?)
            AND NOT EXISTS(SELECT 1 FROM referral_events prior WHERE prior.referred_installation_id = ?)`,
      ).bind(eventId, referred.installation_id, coins, nowSeconds, code,
        referred.installation_id, referred.installation_id, referred.installation_id),
      env.DB.prepare(
        `INSERT OR IGNORE INTO coin_transactions(
           id, installation_id, delta, reason, referral_event_id, created_at
         )
         SELECT ?, referrer_installation_id, coins, 'web_referral_attributed', id, ?
           FROM referral_events WHERE id = ? AND status = 'pending'`,
      ).bind(transactionId, nowSeconds, eventId),
      env.DB.prepare(
        `UPDATE wallets SET balance = balance + (
           SELECT coins FROM referral_events WHERE id = ? AND status = 'pending'
         ), updated_at = ?
         WHERE installation_id = (
           SELECT referrer_installation_id FROM referral_events WHERE id = ? AND status = 'pending'
         ) AND EXISTS(SELECT 1 FROM coin_transactions WHERE referral_event_id = ?)`,
      ).bind(eventId, nowSeconds, eventId, eventId),
      env.DB.prepare(
        `UPDATE referral_events SET status = 'credited', credited_at = ?
         WHERE id = ? AND status = 'pending'
           AND EXISTS(SELECT 1 FROM coin_transactions WHERE referral_event_id = ?)`,
      ).bind(nowSeconds, eventId, eventId),
    ]);
    const event = await env.DB.prepare(
      "SELECT status FROM referral_events WHERE referred_installation_id = ?",
    ).bind(referred.installation_id).first<{ status: string }>();
    status = event?.status ?? "rejected";
  }

  const latest = await getWallet(env, referred.installation_id);
  if (!latest) return json({ ok: false, error: "wallet_unavailable" }, 503, origin);
  return json({
    ok: true,
    installationId: latest.installation_id,
    referralCode: latest.referral_code,
    balance: latest.balance,
    referralUrl: referralUrl(env, latest.referral_code, request.url, "web"),
    referralStatus: status,
  }, 200, origin);
}

function downloadPage(request: Request, env: Env): Response {
  const url = new URL(request.url);
  const rawCode = url.searchParams.get("ref") || "";
  const code = /^[A-Z2-9]{6,12}$/i.test(rawCode) ? rawCode.toUpperCase() : "";
  const referralLine = code
    ? `<section class="code"><p>Your referral code</p><strong>${code}</strong><p>Copy this code. After installing the app, open Referral Wallet and enter this code to credit the inviter.</p></section>`
    : "<p>The app download will be available here after its signed release is published.</p>";
  const apkLine = env.APK_DOWNLOAD_URL && env.APK_DOWNLOAD_URL.startsWith("https://github.com/")
    ? '<a class="btn" href="/apk/latest">Download Android APK</a>'
    : '<p class="muted">The signed Android APK has not been published yet. Please check again later.</p>';
  const html = `<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><meta name="theme-color" content="#5b21b6"><title>Voting Poster Maker</title><style>body{font:16px system-ui,sans-serif;margin:0;background:#f7f3ff;color:#24163a}.wrap{max-width:520px;margin:8vh auto;padding:24px}.card{background:white;border-radius:22px;padding:28px;box-shadow:0 8px 30px #24163a12}h1{margin-top:0;color:#5420a8}.btn{display:block;text-align:center;background:#6424c6;color:white;text-decoration:none;padding:16px;border-radius:14px;font-weight:700;margin:24px 0}.code{background:#f0e8ff;border-radius:14px;padding:16px;text-align:center}.code strong{font-size:30px;letter-spacing:4px}.muted{color:#655b70;font-size:14px;line-height:1.5}</style><main class="wrap"><div class="card"><h1>Voting Poster Maker</h1><p>Create and edit voting posters on your Android phone.</p>${referralLine}${apkLine}<p class="muted">Android may ask you to allow installation from Chrome. Only continue if you trust this app. You can review the app's privacy policy before installing.</p><p class="muted">After installation, open the app and visit Menu → Referral Wallet. If you came through a referral link, enter the code shown above.</p><p class="muted"><a href="https://basittv17-creat.github.io/Voting-Poster-Maker/privacy-policy.html">Privacy Policy</a></p></div></main></html>`;
  return new Response(html, { headers: { "content-type": "text/html; charset=utf-8", "cache-control": "no-store", "x-content-type-options": "nosniff" } });
}

async function downloadApk(_request: Request, env: Env): Promise<Response> {
  const target = env.APK_DOWNLOAD_URL;
  if (!target || !target.startsWith("https://github.com/")) {
    return new Response("APK download is not configured yet.", { status: 503 });
  }
  return Response.redirect(target, 302);
}

async function posterShareReward(request: Request, env: Env, origin: string): Promise<Response> {
  let body: { installationId?: unknown; deviceKey?: unknown; store?: unknown; eventId?: unknown };
  try {
    const raw = await request.text();
    if (new TextEncoder().encode(raw).byteLength > MAX_BODY_BYTES) {
      return json({ ok: false, error: "request_too_large" }, 413, origin);
    }
    body = JSON.parse(raw);
  } catch { return json({ ok: false, error: "invalid_json" }, 400, origin); }

  if (!isUuid(body.installationId) || !isDeviceKey(body.deviceKey) ||
      !isUuid(body.eventId) || (body.store !== "web" && body.store !== "samsung")) {
    return json({ ok: false, error: "invalid_share_reward" }, 400, origin);
  }

  const installation = await env.DB.prepare(
    `SELECT installation_id FROM installations
      WHERE installation_id = ? AND device_key = ? AND store = ?`,
  ).bind(body.installationId, body.deviceKey, body.store).first<{ installation_id: string }>();
  if (!installation) return json({ ok: false, error: "wallet_not_found" }, 404, origin);

  const existing = await env.DB.prepare(
    "SELECT id FROM coin_transactions WHERE id = ? AND installation_id = ? AND reason = 'poster_share_action'",
  ).bind(body.eventId, body.installationId).first<{ id: string }>();
  if (!existing) {
    const now = new Date();
    const nowSeconds = Math.floor(now.getTime() / 1000);
    const dayStart = Math.floor(Date.UTC(now.getUTCFullYear(), now.getUTCMonth(), now.getUTCDate()) / 1000);
    await env.DB.batch([
      env.DB.prepare(
        `INSERT OR IGNORE INTO coin_transactions(id, installation_id, delta, reason, created_at)
         SELECT ?, installation_id, 10, 'poster_share_action', ?
           FROM installations
          WHERE installation_id = ? AND device_key = ? AND store = ?
            AND (SELECT COUNT(*) FROM coin_transactions
                  WHERE installation_id = ? AND reason = 'poster_share_action' AND created_at >= ?) < 20`,
      ).bind(body.eventId, nowSeconds, body.installationId, body.deviceKey, body.store, body.installationId, dayStart),
      env.DB.prepare(
        `UPDATE wallets SET balance = balance + 10, updated_at = ?
          WHERE installation_id = ? AND changes() > 0`,
      ).bind(nowSeconds, body.installationId),
    ]);
  }

  const credited = await env.DB.prepare(
    "SELECT id FROM coin_transactions WHERE id = ? AND installation_id = ? AND reason = 'poster_share_action'",
  ).bind(body.eventId, body.installationId).first<{ id: string }>();
  if (!credited) {
    return json({ ok: false, error: "daily_share_reward_limit" }, 429, origin);
  }

  const latest = await getWallet(env, body.installationId);
  if (!latest) return json({ ok: false, error: "wallet_unavailable" }, 503, origin);
  return json({
    ok: true,
    installationId: latest.installation_id,
    referralCode: latest.referral_code,
    balance: latest.balance,
    referralUrl: referralUrl(env, latest.referral_code, request.url, String(body.store)),
    referralStatus: "poster_share_credited",
    rewardedCoins: 10,
  }, 200, origin);
}

async function getWalletRoute(request: Request, env: Env, url: URL, origin: string): Promise<Response> {
  const installationId = url.searchParams.get("installationId") || "";
  const deviceKey = request.headers.get("X-Device-Key") || "";
  if (!isUuid(installationId) || !isDeviceKey(deviceKey)) {
    return json({ ok: false, error: "invalid_installation" }, 400, origin);
  }

  const wallet = await env.DB.prepare(
    `SELECT i.installation_id, i.device_key, i.referral_code, w.balance, i.store
       FROM installations i JOIN wallets w ON w.installation_id = i.installation_id
      WHERE i.installation_id = ? AND i.device_key = ?`,
  ).bind(installationId, deviceKey).first<WalletRow & { device_key: string }>();

  if (!wallet) return json({ ok: false, error: "wallet_not_found" }, 404, origin);
  const requestedStore = request.headers.get("X-App-Store") || "samsung";
  if (requestedStore !== wallet.store) {
    return json({ ok: false, error: "installation_store_mismatch" }, 403, origin);
  }
  return json({
    ok: true,
    installationId: wallet.installation_id,
    referralCode: wallet.referral_code,
    balance: wallet.balance,
    referralUrl: referralUrl(env, wallet.referral_code, request.url, request.headers.get("X-App-Store") || "samsung"),
    referralStatus: "refreshed",
  }, 200, origin);
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const configuredOrigin = env.ALLOWED_ORIGIN || "*";
    if (request.method === "OPTIONS") return json({ ok: true }, 200, configuredOrigin);

    const url = new URL(request.url);
    try {
      if (url.pathname === "/download" && request.method === "GET") return downloadPage(request, env);
      if (url.pathname === "/apk/latest" && (request.method === "GET" || request.method === "HEAD")) return downloadApk(request, env);
      if (url.pathname === "/v1/attribute" && request.method === "POST") return attributeWebReferral(request, env, configuredOrigin);
      if (url.pathname === "/health" && request.method === "GET") {
        const database = await env.DB.prepare("SELECT 1 AS ok").first<{ ok: number }>();
        if (database?.ok !== 1) {
          return json({ ok: false, service: "voting-poster-referrals", database: "unavailable" }, 503, configuredOrigin);
        }
        return json({
          ok: true,
          service: "voting-poster-referrals",
          version: 1,
          database: "connected",
        }, 200, configuredOrigin);
      }
      if (url.pathname === "/v1/register" && request.method === "POST") {
        return register(request, env, configuredOrigin);
      }
      if (url.pathname === "/v1/poster-share" && request.method === "POST") {\n        return posterShareReward(request, env, configuredOrigin);\n      }\n      if (url.pathname === "/v1/wallet" && request.method === "GET") {
        return getWalletRoute(request, env, url, configuredOrigin);
      }
      return json({ ok: false, error: "not_found" }, 404, configuredOrigin);
    } catch (error) {
      // Do not leak D1 internals, SQL or request data to clients.
      console.error("Referral API request failed", error);
      return json({ ok: false, error: "internal_error" }, 500, configuredOrigin);
    }
  },
};
