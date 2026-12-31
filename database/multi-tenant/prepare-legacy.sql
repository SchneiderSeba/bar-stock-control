\set ON_ERROR_STOP on
-- Run on the restored copy first; existing data is not reimported or deleted.
BEGIN;
SET LOCAL search_path=public;
\ir ../../src/main/resources/db/migration/postgresql/V2__ledger_workspace_and_query_indexes.sql
\ir ../../src/main/resources/db/migration/postgresql/V4__invoice_payment_audit.sql
\ir ../../src/main/resources/db/migration/postgresql/V5__stock_adjustment_idempotency.sql
\ir ../../src/main/resources/db/migration/postgresql/V6__planned_shifts.sql
\ir ../../src/main/resources/db/migration/postgresql/V7__supplier_purchase_orders.sql
\ir ../../src/main/resources/db/migration/postgresql/V8__purchase_order_mail_status.sql
\ir ../../src/main/resources/db/migration/postgresql/V9__bar_locations.sql
\ir ../../src/main/resources/db/migration/postgresql/V10__company_identity_preparation.sql
\ir ../../src/main/resources/db/migration/postgresql/V13__managers_notes.sql
\ir ../../src/main/resources/db/migration/postgresql/V14__managers_notes_toast.sql
\ir ../../src/main/resources/db/migration/postgresql/V15__managers_notes_mail.sql
\ir ../../src/main/resources/db/migration/postgresql/V16__employee_accounts.sql
\ir ../../src/main/resources/db/migration/postgresql/V17__employee_positions.sql
SET LOCAL search_path=barstock_demo;
\ir ../../src/main/resources/db/migration/postgresql/V2__ledger_workspace_and_query_indexes.sql
\ir ../../src/main/resources/db/migration/postgresql/V4__invoice_payment_audit.sql
\ir ../../src/main/resources/db/migration/postgresql/V5__stock_adjustment_idempotency.sql
\ir ../../src/main/resources/db/migration/postgresql/V6__planned_shifts.sql
\ir ../../src/main/resources/db/migration/postgresql/V7__supplier_purchase_orders.sql
\ir ../../src/main/resources/db/migration/postgresql/V8__purchase_order_mail_status.sql
\ir ../../src/main/resources/db/migration/postgresql/V9__bar_locations.sql
\ir ../../src/main/resources/db/migration/postgresql/V10__company_identity_preparation.sql
\ir ../../src/main/resources/db/migration/postgresql/V13__managers_notes.sql
\ir ../../src/main/resources/db/migration/postgresql/V14__managers_notes_toast.sql
\ir ../../src/main/resources/db/migration/postgresql/V15__managers_notes_mail.sql
\ir ../../src/main/resources/db/migration/postgresql/V16__employee_accounts.sql
\ir ../../src/main/resources/db/migration/postgresql/V17__employee_positions.sql
-- The ORM stores recipe_id as a scalar; older Hibernate-built schemas may lack this FK.
DO $$
DECLARE ns text;
BEGIN
 FOREACH ns IN ARRAY ARRAY['public','barstock_demo'] LOOP
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid=format('%I.sales_recipe_links',ns)::regclass AND confrelid=format('%I.menu_recipes',ns)::regclass AND contype='f') THEN
   EXECUTE format('ALTER TABLE %I.sales_recipe_links ADD CONSTRAINT fk_sales_recipe_links_recipe FOREIGN KEY(recipe_id) REFERENCES %I.menu_recipes(id)',ns,ns);
  END IF;
 END LOOP;
END $$;
COMMIT;
