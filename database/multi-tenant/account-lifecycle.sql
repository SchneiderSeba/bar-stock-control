\set ON_ERROR_STOP on
-- As schema owner on a verified restored copy first; then only during an authorized maintenance window.
-- No data is deleted; never run DDL with the restricted runtime role.
BEGIN;
DO $$
BEGIN
 IF to_regclass('public.companies') IS NULL OR to_regclass('barstock_demo.app_users') IS NULL THEN
  RAISE EXCEPTION 'A migrated multiempresa database with both schemas is required';
 END IF;
END $$;
SET LOCAL search_path=public;
\ir ../../src/main/resources/db/migration/postgresql/V11__account_lifecycle.sql
SET LOCAL search_path=barstock_demo;
\ir ../../src/main/resources/db/migration/postgresql/V11__account_lifecycle.sql
COMMIT;
