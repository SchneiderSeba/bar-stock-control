-- Additive, compatible with the legacy/versioned schema and the restricted multiempresa runtime.
-- For an existing tenant database apply both schemas with database/multi-tenant/account-lifecycle.sql first.
ALTER TABLE app_users ADD COLUMN IF NOT EXISTS active boolean NOT NULL DEFAULT true;
ALTER TABLE app_users ADD COLUMN IF NOT EXISTS session_version bigint NOT NULL DEFAULT 0;
