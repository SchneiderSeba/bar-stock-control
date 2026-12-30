-- Optional legacy-compatible preparation; actual tenancy migration is operator-controlled.
ALTER TABLE app_users ADD COLUMN IF NOT EXISTS company_id bigint;
ALTER TABLE app_users ADD COLUMN IF NOT EXISTS must_change_password boolean DEFAULT false;
