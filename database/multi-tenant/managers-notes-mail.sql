\set ON_ERROR_STOP on
-- Owner only, after V13/V14 tenant migrations and backup/restore rehearsal.
-- psql -v runtime_role=barstock_runtime -f database/multi-tenant/managers-notes-mail.sql
-- Never grant schema DDL to the application or backfill rows from another company.
BEGIN;
SELECT set_config('barstock.migration_runtime_role', :'runtime_role', true);
SET LOCAL search_path=public;
\ir ../../src/main/resources/db/migration/postgresql/V15__managers_notes_mail.sql
SET LOCAL search_path=barstock_demo;
\ir ../../src/main/resources/db/migration/postgresql/V15__managers_notes_mail.sql
DO $$
DECLARE ns text; tbl text; rows_exist boolean; existing_scopes int; role_name text:=current_setting('barstock.migration_runtime_role');
BEGIN
 IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname=role_name AND NOT (rolsuper OR rolbypassrls OR rolcreaterole OR rolcreatedb)) THEN
    RAISE EXCEPTION 'Create restricted runtime role first';
 END IF;
 FOREACH ns IN ARRAY ARRAY['public','barstock_demo'] LOOP
  SELECT count(*) INTO existing_scopes FROM information_schema.columns WHERE table_schema=ns AND column_name='company_id'
    AND table_name IN ('manager_note_mail_config','manager_note_mail_documents','manager_note_mail_deliveries');
  IF existing_scopes NOT IN (0,3) THEN RAISE EXCEPTION 'Partial Managers Notes mail tenant migration in %',ns; END IF;
  IF existing_scopes=0 THEN
  FOREACH tbl IN ARRAY ARRAY['manager_note_mail_config','manager_note_mail_documents','manager_note_mail_deliveries'] LOOP
    EXECUTE format('SELECT EXISTS(SELECT 1 FROM %I.%I)',ns,tbl) INTO rows_exist;
    IF rows_exist THEN RAISE EXCEPTION 'Unexpected existing rows in %.%; stop',ns,tbl; END IF;
    EXECUTE format('ALTER TABLE %I.%I ADD COLUMN company_id bigint NOT NULL DEFAULT nullif(current_setting(''barstock.company_id'',true),'''')::bigint',ns,tbl);
    EXECUTE format('ALTER TABLE %I.%I ADD CONSTRAINT company_fk FOREIGN KEY(company_id) REFERENCES public.companies(id)',ns,tbl);
    EXECUTE format('ALTER TABLE %I.%I ADD CONSTRAINT %I UNIQUE(company_id,id)',ns,tbl,'tenant_id_'||tbl);
    EXECUTE format('CREATE INDEX tenant_company_idx_%s ON %I.%I(company_id)',tbl,ns,tbl);
    EXECUTE format('ALTER TABLE %I.%I ENABLE ROW LEVEL SECURITY, FORCE ROW LEVEL SECURITY',ns,tbl);
    EXECUTE format('CREATE POLICY company_isolation ON %I.%I USING (company_id=nullif(current_setting(''barstock.company_id'',true),'''')::bigint) WITH CHECK(company_id=nullif(current_setting(''barstock.company_id'',true),'''')::bigint)',ns,tbl);
    EXECUTE format('CREATE TRIGGER support_audit AFTER INSERT OR UPDATE OR DELETE ON %I.%I FOR EACH ROW EXECUTE FUNCTION public.barstock_support_audit()',ns,tbl);
    EXECUTE format('GRANT SELECT,INSERT,UPDATE,DELETE ON %I.%I TO %I',ns,tbl,role_name);
  END LOOP;
  EXECUTE format('ALTER TABLE %I.manager_note_mail_config ADD CONSTRAINT tenant_mn_mail_config_location_fk FOREIGN KEY(company_id,id) REFERENCES %I.bar_locations(company_id,id)',ns,ns);
  EXECUTE format('ALTER TABLE %I.manager_note_mail_documents ADD CONSTRAINT tenant_mn_mail_documents_report_fk FOREIGN KEY(company_id,id) REFERENCES %I.managers_notes(company_id,id), ADD CONSTRAINT tenant_mn_mail_documents_location_fk FOREIGN KEY(company_id,location_id) REFERENCES %I.bar_locations(company_id,id)',ns,ns,ns);
  EXECUTE format('ALTER TABLE %I.manager_note_mail_deliveries ADD CONSTRAINT tenant_mn_mail_deliveries_doc_fk FOREIGN KEY(company_id,document_id) REFERENCES %I.manager_note_mail_documents(company_id,id)',ns,ns);
  EXECUTE format('ALTER TABLE %I.manager_note_mail_deliveries DROP CONSTRAINT manager_note_mail_recipient_uq, ADD CONSTRAINT manager_note_mail_recipient_uq UNIQUE(company_id,document_id,recipient), DROP CONSTRAINT manager_note_mail_receipt_uq, ADD CONSTRAINT manager_note_mail_receipt_uq UNIQUE(company_id,provider_message_id)',ns);
  END IF;
  -- Fresh tenant migrations already include the tables; validate rather than rewriting records.
  FOREACH tbl IN ARRAY ARRAY['manager_note_mail_config','manager_note_mail_documents','manager_note_mail_deliveries'] LOOP
   IF NOT EXISTS(SELECT 1 FROM pg_class t JOIN pg_namespace n ON n.oid=t.relnamespace
       WHERE n.nspname=ns AND t.relname=tbl AND t.relrowsecurity AND t.relforcerowsecurity AND NOT pg_has_role(role_name,t.relowner,'MEMBER')
       AND (SELECT count(*) FROM pg_policy p WHERE p.polrelid=t.oid AND p.polname='company_isolation')=1
       AND (SELECT count(*) FROM pg_policy p WHERE p.polrelid=t.oid)=1
       AND (SELECT count(*) FROM pg_constraint k WHERE k.conrelid=t.oid AND k.contype='f' AND cardinality(k.conkey)=2)>=
           CASE WHEN tbl='manager_note_mail_documents' THEN 2 ELSE 1 END) THEN
     RAISE EXCEPTION 'Mail table lacks forced tenant RLS or composite foreign keys: %.%',ns,tbl;
   END IF;
   IF NOT EXISTS(SELECT 1 FROM pg_trigger tr WHERE tr.tgrelid=format('%I.%I',ns,tbl)::regclass AND tr.tgname='support_audit' AND NOT tr.tgisinternal) THEN
     RAISE EXCEPTION 'Mail table lacks support audit: %.%',ns,tbl;
   END IF;
   EXECUTE format('GRANT SELECT,INSERT,UPDATE,DELETE ON %I.%I TO %I',ns,tbl,role_name);
  END LOOP;
 END LOOP;
END $$;
COMMIT;
