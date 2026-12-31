\set ON_ERROR_STOP on
-- Owner only, after restored rehearsal; apply before the new backend. No identity or payroll changes.
BEGIN;
SET LOCAL search_path=public;
\ir ../../src/main/resources/db/migration/postgresql/V17__employee_positions.sql
SET LOCAL search_path=barstock_demo;
\ir ../../src/main/resources/db/migration/postgresql/V17__employee_positions.sql
COMMIT;
