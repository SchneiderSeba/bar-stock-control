#!/usr/bin/env bash
set -euo pipefail
export PGPASSWORD=barstock_ci
psql=(psql -h 127.0.0.1 -U postgres -d barstock_ci -v ON_ERROR_STOP=1)
"${psql[@]}" -c "CREATE SCHEMA barstock_demo; CREATE ROLE barstock_runtime LOGIN PASSWORD 'runtime_ci_fixture' NOSUPERUSER NOBYPASSRLS NOCREATEROLE NOCREATEDB"
for schema in public barstock_demo; do
 for file in $(find src/main/resources/db/migration/postgresql -name 'V*.sql' | sort -V); do
  if [[ $(basename "$file") =~ ^V(11|12|13|14|15|16|17)__ ]]; then continue; fi # Exercise owner-managed upgrades; V13/V14/V15/V16/V17 are also created by prepare-legacy.
  if [[ $schema == barstock_demo && $(basename "$file") =~ ^V(6|7|8|9|10)__ ]]; then continue; fi
  # Each migration is transactional; V3 uses LOCK TABLE.
  PGOPTIONS="-c search_path=$schema" "${psql[@]}" -1 -f "$file"
 done
done
"${psql[@]}" -c "INSERT INTO public.suppliers(name) VALUES ('Legacy supplier');"
# Restore a synthetic backup into a separate database BEFORE migrating, leaving original intact.
"${psql[@]}" -c "CREATE DATABASE barstock_rehearsal;"
docker exec "$BARSTOCK_CI_PG_CONTAINER" pg_dump -U postgres -Fc barstock_ci > /tmp/barstock-pretenant.dump
docker exec -i "$BARSTOCK_CI_PG_CONTAINER" pg_restore -U postgres -d barstock_rehearsal < /tmp/barstock-pretenant.dump
psql=(psql -h 127.0.0.1 -U postgres -d barstock_rehearsal -v ON_ERROR_STOP=1)
"${psql[@]}" -c "SELECT 1/(CASE WHEN count(*)=1 THEN 1 ELSE 0 END) FROM public.suppliers WHERE name='Legacy supplier';"

"${psql[@]}" -f database/multi-tenant/prepare-legacy.sql
"${psql[@]}" -v ownership_confirmed=YES_ALL_ROWS_ONE_COMPANY -v legacy_company_name='Legacy fixture' -v legacy_reply_to='legacy@example.invalid' -v runtime_role=barstock_runtime -f database/multi-tenant/migrate.sql
"${psql[@]}" -f database/multi-tenant/account-lifecycle.sql
"${psql[@]}" -f database/multi-tenant/purchase-order-delivery.sql
"${psql[@]}" -v runtime_role=barstock_runtime -f database/multi-tenant/managers-notes.sql
"${psql[@]}" -v runtime_role=barstock_runtime -f database/multi-tenant/managers-notes-toast.sql
"${psql[@]}" -v runtime_role=barstock_runtime -f database/multi-tenant/managers-notes-mail.sql
"${psql[@]}" -f database/multi-tenant/employee-accounts.sql
"${psql[@]}" -f database/multi-tenant/employee-positions.sql
MASTER_HASH=$(python3 -c 'import bcrypt; print(bcrypt.hashpw(b"MasterTest12345", bcrypt.gensalt()).decode())')
"${psql[@]}" -v master_email='master@example.invalid' -v master_bcrypt="$MASTER_HASH" -f database/multi-tenant/provision-master.sql
