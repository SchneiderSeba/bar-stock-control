# Supervised employee account import (multi-tenant)

This describes a private, operator-supervised import, NOT a sample employee dataset. Never commit a roster, generated credentials, passwords, production identifiers, or a copied production dump. Perform a verified restored-backup rehearsal, then use a transaction with the intended company and exact existing location IDs verified against `public.companies` and `public.bar_locations`. Keep the old login account untouched unless the operator verified the identity match. Use the existing admin UI whenever practical.

1. Apply `database/multi-tenant/employee-accounts.sql` as database owner. It adds `tip_employee.user_id` and `home_location_id`, backfills disabled accounts, grants no elevated roles, and verifies valid relations via constraints. Fields `tip_employee.name` (140), `position` (120), `sector`, `team`, `active`, `home_location_id`, `company_id`, `user_id` describe the profile. Optional email/contact/cost may be NULL. New complete profiles must use the V17 catalog (Bartender, Waiter, Cleaner, Commi Chef, Sub Chef, Kitchen Porter, Bar Manager, FOH Supervisor, Bar Supervisor, General Manager, Pub Manager); do not introduce new historical labels. Map FOH to `FLOOR`/`FLOOR`, BOH to `KITCHEN`/`KITCHEN`, and management to `MANAGERS`/`MANAGER`.
2. Reconcile existing records by explicit verified ID, not fuzzy names or guessed email; never reset an existing configured account in a bulk import. An existing unconfigured placeholder can be updated only if `active=false`, `must_change_password=true`, role is `EMPLOYEE`, and hash starts `{unusable}`. If the person already has an account, use the authorized link workflow, preserving its password. Do not assign multiple users to an employee or reuse another employee's existing account.
3. For each strictly new roster entry, generate a unique login (lowercase username matching `[a-z][a-z0-9._-]{2,79}`); generate unique strong temporary passwords independently with an OS CSPRNG and bcrypt-encode locally (minimum 12 characters, maximum 72 UTF-8 bytes). Never put cleartext or bcrypt secrets in command-line arguments, logs, repo, or database audit reasons. Send bind parameters separately. Store login and credentials in a private one-time secure handoff; avoid shared documents. Only explicitly authorized Management employees may be given `COMPANY_ADMIN`; all others `EMPLOYEE`.

Parameterized statement shapes (illustrative, not a bulk import script):

```sql
-- Using a parameterized driver, in a transaction with explicit company/site checks:
INSERT INTO public.app_users(email,name,role,password_hash,company_id,must_change_password,active,session_version)
VALUES (:username,:display_name,:approved_role,:bcrypt_hash,:verified_company_id,true,true,0)
RETURNING id;
-- Use the returned user id; no lookup by ambiguous name.
INSERT INTO public.tip_employee(name,position,sector,team,active,company_id,user_id,home_location_id)
VALUES (:name,:position,:sector,:team,true,:verified_company_id,:returned_user_id,:verified_location_id);
```

For an approved existing placeholder, verify employee id and current user id with `SELECT ... FOR UPDATE`, verify matching tenant, and atomically set its normalized login, BCrypt hash, `active=true`, `must_change_password=true`, reviewed role, and `session_version=session_version+1`; guard the update with the exact placeholder conditions from step 2. Require exactly one row changed, otherwise rollback and resolve separately. Avoid duplicate imports: identify and verify existing rows before new inserts; if uncertain, stop rather than create duplicates. Verify counts, exact one-to-one linkage, same-company location and role map, active account and forced password rotation, and presence of the original active administrators. Compare record fingerprints excluding only explicitly approved additions/changes. A dry run should be rolled back, not create real accounts. Discard temporary plaintext after authorized delivery.
