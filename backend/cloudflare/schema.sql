PRAGMA foreign_keys = ON;

CREATE TABLE IF NOT EXISTS installations (
    installation_id TEXT PRIMARY KEY,
    device_key TEXT NOT NULL UNIQUE,
    referral_code TEXT NOT NULL UNIQUE,
    created_at INTEGER NOT NULL,
    last_seen_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS wallets (
    installation_id TEXT PRIMARY KEY REFERENCES installations(installation_id) ON DELETE CASCADE,
    balance INTEGER NOT NULL DEFAULT 0 CHECK (balance >= 0),
    updated_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS referral_events (
    id TEXT PRIMARY KEY,
    referrer_installation_id TEXT NOT NULL REFERENCES installations(installation_id),
    referred_installation_id TEXT NOT NULL UNIQUE REFERENCES installations(installation_id),
    referrer_code TEXT NOT NULL,
    coins INTEGER NOT NULL CHECK (coins > 0),
    status TEXT NOT NULL CHECK (status IN ('pending', 'credited', 'rejected')),
    created_at INTEGER NOT NULL,
    credited_at INTEGER
);

CREATE TABLE IF NOT EXISTS coin_transactions (
    id TEXT PRIMARY KEY,
    installation_id TEXT NOT NULL REFERENCES installations(installation_id),
    delta INTEGER NOT NULL,
    reason TEXT NOT NULL,
    referral_event_id TEXT UNIQUE REFERENCES referral_events(id),
    created_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS ip_rate_limits (
    ip_hash TEXT NOT NULL,
    utc_day TEXT NOT NULL,
    hits INTEGER NOT NULL DEFAULT 0,
    PRIMARY KEY (ip_hash, utc_day)
);

CREATE INDEX IF NOT EXISTS idx_referral_events_referrer
    ON referral_events(referrer_installation_id, created_at);
CREATE INDEX IF NOT EXISTS idx_coin_transactions_wallet
    ON coin_transactions(installation_id, created_at);
