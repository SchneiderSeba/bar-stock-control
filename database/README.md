
- V16 employee accounts: after V15, apply `multi-tenant/employee-accounts.sql` as owner on the restored rehearsal, then the live database with explicit approval. It adds scoped one-to-one links and disabled placeholders, a scoped home location and `EMPLOYEE` role. See [supervised import](EMPLOYEE-IMPORT.md). Never use a real roster or passwords in committed fixtures.
