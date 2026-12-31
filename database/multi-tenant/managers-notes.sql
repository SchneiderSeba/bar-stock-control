\set ON_ERROR_STOP on
-- Owner only, after backup/rehearsal and BEFORE deploying the backend. No runtime DDL privileges.
-- psql -v runtime_role=barstock_runtime -f database/multi-tenant/managers-notes.sql
BEGIN;
SET LOCAL search_path=public;
\ir ../../src/main/resources/db/migration/postgresql/V13__managers_notes.sql
SET LOCAL search_path=barstock_demo;
\ir ../../src/main/resources/db/migration/postgresql/V13__managers_notes.sql
SELECT set_config('barstock.migration_runtime_role', :'runtime_role', true);
DO $$
DECLARE ns text; tbl text:='managers_notes'; role_name text:=current_setting('barstock.migration_runtime_role');
BEGIN
 IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname=role_name AND NOT (rolsuper OR rolbypassrls OR rolcreaterole OR rolcreatedb)) THEN
  RAISE EXCEPTION 'Create restricted runtime role first';
 END IF;
 FOREACH ns IN ARRAY ARRAY['public','barstock_demo'] LOOP
  IF NOT EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=ns AND table_name=tbl AND column_name='company_id') THEN
   -- This is a new feature on an existing multi-tenant database. Never infer ownership of rows.
   EXECUTE format('ALTER TABLE %I.%I ADD COLUMN company_id bigint NOT NULL DEFAULT nullif(current_setting(''barstock.company_id'',true),'''')::bigint REFERENCES public.companies(id)',ns,tbl);
   EXECUTE format('ALTER TABLE %I.%I DROP CONSTRAINT managers_notes_location_date_uk, ADD CONSTRAINT managers_notes_location_date_uk UNIQUE(company_id,location_id,report_date)',ns,tbl);
   EXECUTE format('ALTER TABLE %I.%I ADD CONSTRAINT tenant_id_managers_notes UNIQUE(company_id,id)',ns,tbl);
   EXECUTE format('ALTER TABLE %I.%I ADD CONSTRAINT tenant_managers_notes_location FOREIGN KEY(company_id,location_id) REFERENCES %I.bar_locations(company_id,id)',ns,tbl,ns);
   EXECUTE format('CREATE INDEX tenant_company_idx_managers_notes ON %I.%I(company_id)',ns,tbl);
   EXECUTE format('ALTER TABLE %I.%I ENABLE ROW LEVEL SECURITY, FORCE ROW LEVEL SECURITY',ns,tbl);
   EXECUTE format('CREATE POLICY company_isolation ON %I.%I USING (company_id=nullif(current_setting(''barstock.company_id'',true),'''')::bigint) WITH CHECK(company_id=nullif(current_setting(''barstock.company_id'',true),'''')::bigint)',ns,tbl);
   EXECUTE format('CREATE TRIGGER support_audit AFTER INSERT OR UPDATE OR DELETE ON %I.%I FOR EACH ROW EXECUTE FUNCTION public.barstock_support_audit()',ns,tbl);
  END IF;
  -- Fresh tenant migrations already include the table. Validate the existing policy; fail closed if partial.
  IF NOT EXISTS (SELECT 1 FROM pg_class t JOIN pg_namespace n ON n.oid=t.relnamespace
     WHERE n.nspname=ns AND t.relname=tbl AND t.relrowsecurity AND t.relforcerowsecurity
       AND NOT pg_has_role(role_name,t.relowner,'MEMBER')
       AND (SELECT count(*) FROM pg_policy p WHERE p.polrelid=t.oid AND p.polname='company_isolation')=1
       AND (SELECT count(*) FROM pg_policy p WHERE p.polrelid=t.oid)=1) THEN
    RAISE EXCEPTION 'Invalid Managers Notes RLS in schema %',ns;
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint c WHERE c.conrelid=format('%I.%I',ns,tbl)::regclass
      AND c.contype='f' AND c.confrelid=format('%I.bar_locations',ns)::regclass AND cardinality(c.conkey)=2) THEN
    RAISE EXCEPTION 'Missing Managers Notes tenant location FK in schema %',ns;
  END IF;
  EXECUTE format('GRANT SELECT,INSERT,UPDATE,DELETE ON %I.%I TO %I',ns,tbl,role_name);
  EXECUTE format('GRANT USAGE,SELECT ON SEQUENCE %I.managers_notes_id_seq TO %I',ns,role_name);
 END LOOP;
END $$;
COMMIT;
