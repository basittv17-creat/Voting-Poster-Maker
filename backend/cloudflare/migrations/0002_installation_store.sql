-- Store the app distribution for each anonymous installation.
-- Existing tables are currently empty, so pre-existing rows use "unknown".
ALTER TABLE installations
ADD COLUMN store TEXT NOT NULL DEFAULT 'unknown';
