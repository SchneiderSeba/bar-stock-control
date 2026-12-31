\set ON_ERROR_STOP on
-- Owner only. Run after a restored backup rehearsal and before bringing the runtime back online.
BEGIN;
SET LOCAL search_path=public;
\ir ../../src/main/resources/db/migration/postgresql/V16__employee_accounts.sql
SET LOCAL search_path=barstock_demo;
\ir ../../src/main/resources/db/migration/postgresql/V16__employee_accounts.sql
SET LOCAL search_path=public;
ALTER TABLE public.app_users DROP CONSTRAINT IF EXISTS app_users_company_role;
ALTER TABLE public.app_users ADD CONSTRAINT app_users_company_role CHECK ((role='MASTER' AND company_id IS NULL) OR (role IN ('COMPANY_ADMIN','USER','EMPLOYEE') AND company_id IS NOT NULL));
DO $$
DECLARE ns text; rec record; uid bigint; login_name text;
BEGIN
 FOREACH ns IN ARRAY ARRAY['public','barstock_demo'] LOOP
  -- Public accounts exist outside tenant RLS for authentication; composite key prevents cross-company links.
  IF NOT EXISTS(SELECT 1 FROM pg_constraint WHERE conrelid=format('%I.app_users',ns)::regclass AND conname='tenant_id_app_users') THEN
   EXECUTE format('ALTER TABLE %I.app_users ADD CONSTRAINT tenant_id_app_users UNIQUE(company_id,id)',ns);
  END IF;
  IF NOT EXISTS(SELECT 1 FROM pg_constraint WHERE conrelid=format('%I.tip_employee',ns)::regclass AND conname='tenant_tip_employee_user_fk') THEN
   EXECUTE format('ALTER TABLE %I.tip_employee ADD CONSTRAINT tenant_tip_employee_user_fk FOREIGN KEY(company_id,user_id) REFERENCES %I.app_users(company_id,id)',ns,ns);
  END IF;
  IF NOT EXISTS(SELECT 1 FROM pg_constraint WHERE conrelid=format('%I.tip_employee',ns)::regclass AND conname='tenant_tip_employee_home_fk') THEN
   EXECUTE format('ALTER TABLE %I.tip_employee ADD CONSTRAINT tenant_tip_employee_home_fk FOREIGN KEY(company_id,home_location_id) REFERENCES %I.bar_locations(company_id,id)',ns,ns);
  END IF;
  -- Replace the unscoped natural constraint, avoiding cross-tenant conflict oracles.
  EXECUTE format('ALTER TABLE %I.tip_employee DROP CONSTRAINT IF EXISTS tip_employee_user_uq',ns);
  EXECUTE format('ALTER TABLE %I.tip_employee ADD CONSTRAINT tip_employee_user_uq UNIQUE(company_id,user_id)',ns);
  -- No guessing from employee names or emails. Every existing employee gets a distinct disabled
  -- placeholder in the same schema; existing sign-in identities are never modified.
  FOR rec IN EXECUTE format('SELECT id,name,company_id FROM %I.tip_employee WHERE user_id IS NULL ORDER BY id',ns) LOOP
   login_name := 'employee-'||replace(gen_random_uuid()::text,'-','');
   EXECUTE format('INSERT INTO %I.app_users(email,name,role,password_hash,company_id,must_change_password,active,session_version) VALUES($1,$2,''EMPLOYEE'',$3,$4,true,false,0) RETURNING id',ns)
     INTO uid USING login_name,left(rec.name,120),'{unusable}'||gen_random_uuid()::text,rec.company_id;
   EXECUTE format('UPDATE %I.tip_employee SET user_id=$1 WHERE id=$2',ns) USING uid,rec.id;
  END LOOP;
  EXECUTE format('ALTER TABLE %I.tip_employee ALTER COLUMN user_id SET NOT NULL',ns);
 END LOOP;
END $$;
COMMIT;
