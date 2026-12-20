-- Structural inventory only. Run on a read-only connection or a restored copy.
BEGIN TRANSACTION READ ONLY;
SELECT current_database() AS database_name, current_schema() AS current_schema, current_setting('server_version') AS server_version;

SELECT table_schema, table_name, ordinal_position, column_name, data_type, is_nullable,
       character_maximum_length, numeric_precision, numeric_scale, is_identity
FROM information_schema.columns
WHERE table_schema IN ('public', 'barstock_demo')
ORDER BY table_schema, table_name, ordinal_position;

SELECT namespace.nspname AS table_schema, subject.relname AS table_name,
       invariant.conname AS constraint_name, invariant.contype AS constraint_type,
       invariant.convalidated AS validated, pg_get_constraintdef(invariant.oid) AS definition
FROM pg_constraint invariant
JOIN pg_class subject ON subject.oid = invariant.conrelid
JOIN pg_namespace namespace ON namespace.oid = subject.relnamespace
WHERE namespace.nspname IN ('public', 'barstock_demo')
ORDER BY table_schema, table_name, constraint_name;

SELECT schemaname, tablename, indexname, indexdef FROM pg_indexes
WHERE schemaname IN ('public', 'barstock_demo') ORDER BY schemaname, tablename, indexname;
COMMIT;
