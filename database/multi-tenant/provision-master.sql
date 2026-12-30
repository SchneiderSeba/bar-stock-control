\set ON_ERROR_STOP on
-- Run with migration owner, not application runtime. Supply offline-generated BCrypt hash,
-- never a plaintext password. Do not reuse the existing company admin account.
BEGIN;
INSERT INTO public.app_users (email,name,password_hash,role,company_id,must_change_password)
VALUES (lower(trim(:'master_email')),'Master',:'master_bcrypt','MASTER',NULL,true);
COMMIT;
