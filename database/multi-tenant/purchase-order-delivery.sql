\set ON_ERROR_STOP on
-- Owner only, after backup rehearsal. Run before deploying the new backend; do not grant runtime DDL.
BEGIN;
SET LOCAL search_path=public;
\ir ../../src/main/resources/db/migration/postgresql/V12__purchase_order_delivery_tracking.sql
SET LOCAL search_path=barstock_demo;
\ir ../../src/main/resources/db/migration/postgresql/V12__purchase_order_delivery_tracking.sql
COMMIT;
