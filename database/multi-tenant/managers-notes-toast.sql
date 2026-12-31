\set ON_ERROR_STOP on
-- Owner only, after backup and restored rehearsal; run before deploying the new backend.
BEGIN;
SELECT set_config('barstock.migration_runtime_role', :'runtime_role', true);
SET LOCAL search_path=public;
\ir ../../src/main/resources/db/migration/postgresql/V14__managers_notes_toast.sql
SET LOCAL search_path=barstock_demo;
\ir ../../src/main/resources/db/migration/postgresql/V14__managers_notes_toast.sql

-- Keep encrypted credential payloads out of every support audit, even when future code changes.
CREATE OR REPLACE FUNCTION public.barstock_support_audit() RETURNS trigger LANGUAGE plpgsql SECURITY DEFINER SET search_path=pg_catalog,public AS $$
DECLARE old_record jsonb; new_record jsonb; why text;
BEGIN
 why:=current_setting('barstock.support_reason',true);
 IF coalesce(why,'')<>'' THEN
  IF TG_OP<>'INSERT' THEN old_record:=to_jsonb(OLD)-ARRAY['image_data','csv_data','pdf','csv','html','password_hash','credential_cipher']; END IF;
  IF TG_OP<>'DELETE' THEN new_record:=to_jsonb(NEW)-ARRAY['image_data','csv_data','pdf','csv','html','password_hash','credential_cipher']; END IF;
  INSERT INTO public.company_audit(company_id,actor,action,reason,table_name,old_data,new_data)
    VALUES (nullif(current_setting('barstock.company_id',true),'')::bigint,current_setting('barstock.actor',true),TG_OP,why,TG_TABLE_SCHEMA||'.'||TG_TABLE_NAME,old_record,new_record);
 END IF;
 RETURN NULL;
END $$;
REVOKE ALL ON FUNCTION public.barstock_support_audit() FROM PUBLIC;

DO $$
DECLARE ns text; tbl text; c record; role_name text:=current_setting('barstock.migration_runtime_role');
BEGIN
 IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname=role_name AND NOT (rolsuper OR rolbypassrls OR rolcreaterole OR rolcreatedb)) THEN
     RAISE EXCEPTION 'Restricted runtime role required';
 END IF;
 FOREACH ns IN ARRAY ARRAY['public','barstock_demo'] LOOP
  FOREACH tbl IN ARRAY ARRAY['manager_toast_configs','manager_toast_sales','manager_toast_receipts','manager_toast_empty_days'] LOOP
   -- Upgrade new empty tables without inferring any existing ownership.
   IF NOT EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=ns AND table_name=tbl AND column_name='company_id') THEN
   EXECUTE format('ALTER TABLE %I.%I ADD COLUMN company_id bigint NOT NULL DEFAULT nullif(current_setting(''barstock.company_id'',true),'''')::bigint',ns,tbl);
   EXECUTE format('ALTER TABLE %I.%I ADD CONSTRAINT company_fk FOREIGN KEY(company_id) REFERENCES public.companies(id)',ns,tbl);
   EXECUTE format('ALTER TABLE %I.%I ADD CONSTRAINT %I UNIQUE(company_id,id)',ns,tbl,'tenant_id_'||tbl);
   EXECUTE format('ALTER TABLE %I.%I ADD CONSTRAINT %I FOREIGN KEY(company_id,location_id) REFERENCES %I.bar_locations(company_id,id)',ns,tbl,'tenant_location_'||tbl,ns);
   FOR c IN SELECT conname,replace(pg_get_constraintdef(oid),'UNIQUE (','') AS cols
     FROM pg_constraint WHERE conrelid=format('%I.%I',ns,tbl)::regclass AND contype='u' AND conname<>('tenant_id_'||tbl)
   LOOP
    EXECUTE format('ALTER TABLE %I.%I DROP CONSTRAINT %I',ns,tbl,c.conname);
    EXECUTE format('ALTER TABLE %I.%I ADD CONSTRAINT %I UNIQUE(company_id,%s',ns,tbl,c.conname,c.cols);
   END LOOP;
   EXECUTE format('CREATE INDEX tenant_company_idx_%s ON %I.%I(company_id)',tbl,ns,tbl);
   EXECUTE format('ALTER TABLE %I.%I ENABLE ROW LEVEL SECURITY, FORCE ROW LEVEL SECURITY',ns,tbl);
   EXECUTE format('CREATE POLICY company_isolation ON %I.%I USING (company_id=nullif(current_setting(''barstock.company_id'',true),'''')::bigint) WITH CHECK(company_id=nullif(current_setting(''barstock.company_id'',true),'''')::bigint)',ns,tbl);
   EXECUTE format('CREATE TRIGGER support_audit AFTER INSERT OR UPDATE OR DELETE ON %I.%I FOR EACH ROW EXECUTE FUNCTION public.barstock_support_audit()',ns,tbl);
   END IF;
   -- Fresh conversions already have the tables scoped. Refuse any partial or permissive migration.
   IF NOT EXISTS (SELECT 1 FROM pg_class t JOIN pg_namespace n ON n.oid=t.relnamespace
       WHERE n.nspname=ns AND t.relname=tbl AND t.relrowsecurity AND t.relforcerowsecurity
         AND NOT pg_has_role(role_name,t.relowner,'MEMBER')
         AND (SELECT count(*) FROM pg_policy p WHERE p.polrelid=t.oid AND p.polname='company_isolation')=1
         AND (SELECT count(*) FROM pg_policy p WHERE p.polrelid=t.oid)=1) THEN
       RAISE EXCEPTION 'Invalid Toast tenant policy: %.%',ns,tbl;
   END IF;
   IF NOT EXISTS (SELECT 1 FROM pg_constraint k WHERE k.conrelid=format('%I.%I',ns,tbl)::regclass
       AND k.contype='f' AND k.confrelid=format('%I.bar_locations',ns)::regclass AND cardinality(k.conkey)=2) THEN
       RAISE EXCEPTION 'Missing Toast tenant location FK: %.%',ns,tbl;
   END IF;
   EXECUTE format('GRANT SELECT,INSERT,UPDATE,DELETE ON %I.%I TO %I',ns,tbl,role_name);
  END LOOP;
  EXECUTE format('GRANT USAGE,SELECT ON ALL SEQUENCES IN SCHEMA %I TO %I',ns,role_name);
 END LOOP;
END $$;
COMMIT;
