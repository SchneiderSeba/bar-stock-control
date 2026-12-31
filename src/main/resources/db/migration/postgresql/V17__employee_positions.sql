-- Keep historical labels without making them available in the active position catalog.
ALTER TABLE tip_employee ADD COLUMN IF NOT EXISTS legacy_position varchar(120);
-- Standardize known labels and explicitly equivalent synonyms only; do not infer other titles.
UPDATE tip_employee SET position=CASE lower(btrim(position))
 WHEN 'bartender' THEN 'Bartender'
 WHEN 'waiter' THEN 'Waiter'
 WHEN 'server' THEN 'Waiter'
 WHEN 'cleaner' THEN 'Cleaner'
 WHEN 'commi chef' THEN 'Commi Chef'
 WHEN 'sub chef' THEN 'Sub Chef'
 WHEN 'sous chef' THEN 'Sub Chef'
 WHEN 'head chef' THEN 'Sub Chef'
 WHEN 'kitchen porter' THEN 'Kitchen Porter'
 WHEN 'bar manager' THEN 'Bar Manager'
 WHEN 'foh supervisor' THEN 'FOH Supervisor'
 WHEN 'bar supervisor' THEN 'Bar Supervisor'
 WHEN 'general manager' THEN 'General Manager'
 WHEN 'pub manager' THEN 'Pub Manager'
 ELSE position END
WHERE position IS NOT NULL AND legacy_position IS NULL;
UPDATE tip_employee SET legacy_position=position,position=NULL
 WHERE position IS NOT NULL AND legacy_position IS NULL AND position NOT IN ('Bartender','Waiter','Cleaner','Commi Chef','Sub Chef','Kitchen Porter','Bar Manager','FOH Supervisor','Bar Supervisor','General Manager','Pub Manager');
DO $$ BEGIN
 IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid='tip_employee'::regclass AND conname='tip_employee_position_catalog_ck') THEN
  ALTER TABLE tip_employee ADD CONSTRAINT tip_employee_position_catalog_ck CHECK (position IS NULL OR position IN ('Bartender','Waiter','Cleaner','Commi Chef','Sub Chef','Kitchen Porter','Bar Manager','FOH Supervisor','Bar Supervisor','General Manager','Pub Manager'));
 END IF;
 IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid='tip_employee'::regclass AND conname='tip_employee_position_legacy_ck') THEN
  ALTER TABLE tip_employee ADD CONSTRAINT tip_employee_position_legacy_ck CHECK (position IS NULL OR legacy_position IS NULL);
 END IF;
END $$;
