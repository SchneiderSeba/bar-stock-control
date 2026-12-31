# Managers Notes

General Management → Managers Notes (`/general/managers-notes`) replaces the daily notes structure of a fortnightly workbook, but does not yet read or write any external spreadsheet. The module is available to authenticated accounts in their company; an ordinary account may read the local names without having the permissions to configure locations.

## Daily workflow

1. Select the location and a date. The fortnight starts on Monday; navigation moves in 14-day periods. This uses the reference period beginning 07/12/2026, without importing any workbook data. Selecting an earlier/later date automatically navigates to its period. Dates use the Dublin business calendar.
2. Opening and Closing have a manager on duty; Kitchen has a chef on duty. Use a company employee name suggested by the existing employee list, or enter a bounded plain-text responsible name. Each section supports up to 20 notes of 1,000 characters, with author/initials and last-edit timestamp from the authenticated account (demo attribution is fictional).
3. Complete the daily manager and closing checklists. Task labels are fixed by the backend, and completion stores the completing actor and time. Unchecking clears that completion; unchanged notes and tasks retain their previous attribution.
4. Save the draft (revision starts at 1). Confirm finalization only after reviewing the saved draft; incomplete checklists are allowed but flagged in the confirmation. The finalized record is read-only. Location/date changes with unsaved edits warn before discarding; reloading or closing the browser tab also warns on unsaved edits. Failed loads and conflicting changes disable writes until refreshed.
5. The period view shows the days that are actually saved/finalized and completion counts. Future dates have no editing. Pending and missing reports are not zero-valued reports. Sales and PDF/email cards are placeholders until their independent integrations; no fabricated sales, email sends, or external credentials are involved in this PR.

## API and storage

- `GET /api/general/managers-notes/locations`: visible location IDs and names (tenant-scoped, no address or credentials).
- `GET /api/general/managers-notes?locationId=<id>&startDate=YYYY-MM-DD`: exactly 14 days from a Monday; returns `today` plus summaries of existing reports only.
- `GET /api/general/managers-notes/{locationId}/{date}`: report DTO; a missing report is an unsaved draft with `id:null, revision:0`, empty notes and an unchecked checklist. GET does not create data.
- `PUT /api/general/managers-notes/{locationId}/{date}`: draft body `{revision,sections:[{key,responsible,notes:[{id,text}]}],completedTasks:[key]}`. The server validates keys, bounds, UUIDs and the current revision; attributes data from the authenticated identity. Exact retries of the previous revision return the previous result without reallocating identifiers or timestamps. Other stale revisions return 409.
- `POST /api/general/managers-notes/{locationId}/{date}/finalize`: body `{revision}`. Commits once; exact retries return the finalized report, and subsequent edits fail. No sales or external sends are triggered by finalization.

All responses are `Cache-Control: no-store`; authenticated requests use the established actor, CSRF, workspace and support headers. `ManagersNoteService` checks the location under the authenticated scope and serializes writes using its pessimistic row lock. `ManagersNoteView` is the public read model for subsequent PDF integrations. The JPA entity `ManagersNote` persists the canonical note/checklist JSON and an immutable location-name snapshot, revision/finalization state and times in `managers_notes`. The unique location/date key prevents duplicate rows. In multi-tenant production this unique key and location FK include `company_id`, both schemas have forced RLS and a support audit trigger, and the restricted runtime cannot modify the schema. Demo creation and clearing operate solely in the demo tenant schema, including synthetic notes.

```mermaid
flowchart LR
  A[ManagersNotes React] --> B[ManagersNoteController]
  B --> C[ManagersNoteService]
  C --> D[Scoped location lock + ManagersNoteRepository]
  D --> E[(managers_notes + RLS)]
  C --> F[ManagersNoteView]
  F --> A
```

## Files and verification

- UI: `frontend/src/ManagersNotes.tsx`, `managersNotesApi.ts`, `managersNotesCalendar.ts`, `managers-notes.css`; separate `ManagersNotesSales.tsx` and `ManagersNotesEmail.tsx` integration seams.
- Backend: `src/main/java/com/barstock/managersnotes/`, `model/ManagersNote.java`, `repository/ManagersNoteRepository.java`.
- PostgreSQL legacy/versioned: additive `V13__managers_notes.sql`. Existing multi-tenant deployment: **operator only**, first rehearse the backup and restore, then `psql -v runtime_role=<restricted-runtime-role> -f database/multi-tenant/managers-notes.sql` on the intended database with owner credentials before the new backend. Never give the application owner/DDL rights. Fresh multi-tenant setup uses the existing `prepare-legacy.sql` then `migrate.sql`. No existing business records are converted/imported.
- Tests: `ManagersNotesIntegrationTests`, `frontend/tests/managersNotesCalendar.test.mjs`, and tenant HTTP isolation in `tests/multi-tenant/http.py`.

The isolated PostgreSQL rehearsal verified both the fresh tenancy preparation and the existing-tenant owner upgrade: no-scope reads, cross-tenant read/write, cross-company location FK and same-date uniqueness were checked using the restricted runtime in public and demo.
