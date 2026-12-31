-- Schema-only compatibility; the tenant-owner upgrade completes links and enforces NOT NULL.
ALTER TABLE tip_employee ADD COLUMN IF NOT EXISTS user_id bigint;
ALTER TABLE tip_employee ADD COLUMN IF NOT EXISTS home_location_id bigint;
ALTER TABLE tip_employee DROP CONSTRAINT IF EXISTS tip_employee_sector_check;
ALTER TABLE tip_employee ADD CONSTRAINT tip_employee_sector_check CHECK (sector IN ('MANAGERS','BAR','FLOOR','KITCHEN'));
DO $$ BEGIN
 IF NOT EXISTS(SELECT 1 FROM pg_constraint WHERE conrelid='tip_employee'::regclass AND conname='tip_employee_user_uq') THEN
  ALTER TABLE tip_employee ADD CONSTRAINT tip_employee_user_uq UNIQUE(user_id);
 END IF;
 IF NOT EXISTS(SELECT 1 FROM pg_constraint WHERE conrelid='tip_employee'::regclass AND conname='tip_employee_user_fk') THEN
  ALTER TABLE tip_employee ADD CONSTRAINT tip_employee_user_fk FOREIGN KEY(user_id) REFERENCES app_users(id);
 END IF;
 IF NOT EXISTS(SELECT 1 FROM pg_constraint WHERE conrelid='tip_employee'::regclass AND conname='tip_employee_home_fk') THEN
  ALTER TABLE tip_employee ADD CONSTRAINT tip_employee_home_fk FOREIGN KEY(home_location_id) REFERENCES bar_locations(id);
 END IF;
END $$;
