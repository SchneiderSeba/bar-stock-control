# Managers Notes

General Management → Managers Notes (`/general/managers-notes`) replaces the daily notes structure of a fortnightly workbook, but does not yet read or write any external spreadsheet. The module is available to authenticated accounts in their company; an ordinary account may read the local names without having the permissions to configure locations.

## Daily workflow

1. Select the location and a date. The fortnight starts on Monday; navigation moves in 14-day periods. This uses the reference period beginning 07/12/2026, without importing any workbook data. Selecting an earlier/later date automatically navigates to its period. Dates use the Dublin business calendar.
2. Opening and Closing have a manager on duty; Kitchen has a chef on duty. Use a company employee name suggested by the existing employee list, or enter a bounded plain-text responsible name. Each section supports up to 20 notes of 1,000 characters, with author/initials and last-edit timestamp from the authenticated account (demo attribution is fictional).
3. Complete the daily manager and closing checklists. Task labels are fixed by the backend, and completion stores the completing actor and time. Unchecking clears that completion; unchanged notes and tasks retain their previous attribution.
4. Save the draft (revision starts at 1). Confirm finalization only after reviewing the saved draft; incomplete checklists are allowed but flagged in the confirmation. The finalized record is read-only. Location/date changes with unsaved edits warn before discarding; reloading or closing the browser tab also warns on unsaved edits. Failed loads and conflicting changes disable writes until refreshed.
5. The period view shows the days that are actually saved/finalized and completion counts. Future dates have no editing. Pending and missing reports are not zero-valued reports. Toast sales now expose real stored aggregates when configured; PDF/email remains a placeholder until the independent integration. Missing sales are never presented as zero.

## API and storage

- `GET /api/general/managers-notes/locations`: visible location IDs and names (tenant-scoped, no address or credentials).
- `GET /api/general/managers-notes?locationId=<id>&startDate=YYYY-MM-DD`: exactly 14 days from a Monday; returns `today` plus summaries of existing reports only.
- `GET /api/general/managers-notes/{locationId}/{date}`: report DTO; a missing report is an unsaved draft with `id:null, revision:0`, empty notes and an unchecked checklist. GET does not create data.
- `PUT /api/general/managers-notes/{locationId}/{date}`: draft body `{revision,sections:[{key,responsible,notes:[{id,text}]}],completedTasks:[key]}`. The server validates keys, bounds, UUIDs and the current revision; attributes data from the authenticated identity. Exact retries of the previous revision return the previous result without reallocating identifiers or timestamps. Other stale revisions return 409.
- `POST /api/general/managers-notes/{locationId}/{date}/finalize`: body `{revision}`. Commits once; exact retries return the finalized report, and subsequent edits fail. Finalizing notes does not trigger a new Toast read or external email send. The sales snapshot has its own confirmation lifecycle.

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

## Toast sales (optional, independent of notes)

For each local and business date, the sales card shows net Food, total net sales, the same weekday 52 weeks (364 days) earlier, and the total variation. It displays the last successful observation, pending/carry counts, omitted duplicates, unknown categories and whether the comparison excluded open checks. Week totals sum **FINAL** days only; a 3/7-week subtotal is labeled partial and no-data totals are a dash. The Beverage column is not fabricated from net total minus Food: that subtraction also includes non-drink categories.

- **Actualizar ventas desde Toast** works during the business day. Before the cutoff it stores a **PROVISIONAL** snapshot without changing the persistent check ledger. A date outside the next sequential close is also provisional and excludes unknown historical carry. The next eligible date can be finalized on demand; an existing **FINAL** report is immutable and the button updates only the stored view. An unsuccessful refresh preserves the previous amounts and exposes a retryable error.
- The optional scheduler checks each active company's configured locals once per minute (fixed delay), publishing the next eligible business day in order. Cuts in Europe/Dublin: Sunday–Thursday at the following 00:00; Friday/Saturday at 00:30. This is eligibility, not a guaranteed exact start time. A 150-second durable per-location lease prevents concurrent claims across instances; external HTTP runs outside the database transaction with 105-second overall and 15-second per-request deadlines. On failure it retries no sooner than five minutes for that day's attempt. Missing or ambiguous evidence blocks that date and later automatic finalizations until reconciled; nothing force-writes zero. An administrator may explicitly corroborate a genuinely closed/no-orders day in Toast Web, entering a reason and accepting the checkbox. The separate `manager_toast_empty_days` record contains business date, local, provider identity, actor, time and reason; it never replaces the actual successful empty orders response and never suppresses provider errors, malformed nonempty responses, unresolved carry or ambiguous refunds. The current and comparison dates require separate confirmations. A verified empty date with no carried/refunded activity publishes zero and allows the sequential cursor to progress.
- Closed checks use Toast net amount in integer cents, subtract deferred/house balances and fundraising, and assign Food by the unique Food sales-category GUID. Pending checks are observed first in the current day or their original day, carried only upon confirmed closure, and voids never count. Hash identities remain persistent and unique, including ordinary receipts. Historical comparisons use closed checks on the historical date with no current-year carry. Daily refund IDs are fetched by refund business date and independently re-read; the payment transaction must exactly match original item/service net and tax components without double-counting modifiers. Unsupported, missing or ambiguous allocations block the report.
- Raw orders, customer details, payment data and credentials are not stored in sales/receipts or emitted in logs. The existing Google Drive automation is not contacted or modified; dual writes are not enabled.

### Configure and activate safely

1. Deploy the migrations through the normal owner-controlled process only after rehearsal. No live credentials are imported. Keep the existing Apps Script active until BarStock matches independently reconciled sample dates.
2. An operator supplies a dedicated, randomly generated 32-byte base64 key in the **backend-only** secret variable `BARSTOCK_TOAST_SECRET_KEY`; do not commit it, share it through a client or include it in logs. The existing encrypted connections require the same key across restarts. A missing/invalid key disables Toast. Key migration/rotation needs a supervised re-encryption procedure; changing it alone invalidates stored connections.
3. In the Managers Notes sales card, a company administrator can open **Configurar Toast** for the selected local. Enter its authorized Toast restaurant GUID, read-only client ID and client secret (orders/config permissions), and the explicitly selected first business day. Saving performs no remote request. Credentials are encrypted in PostgreSQL with AES-256-GCM and authenticated associated data bound to company, local and restaurant. Both credentials are required together to change them; responses never include the values or ciphertext. Each company can link a restaurant only once. The restaurant cannot be changed after stored sales, nor the start after the first final; operators should not attempt to reconstruct a previous ledger from totals.
4. Test **Actualizar ventas desde Toast** with a controlled date and reconcile all four amounts against Toast Sales Summary and the existing spreadsheet. A successful current-day read before cutoff remains provisional. Respect provider rate limits; automatic retries are bounded, manual retries have a short cooldown. Demo and MASTER support cannot read Toast or edit credentials.
5. Keep automatic jobs disabled until reconciled. To activate, set `BARSTOCK_TOAST_JOBS_ENABLED=true` in the backend and explicitly opt in the selected local. Either switch off prevents scheduled calls; manual reads remain available with a valid local configuration. The first date must be current or within the previous 14 days; no earlier dates are automatically backfilled. Disable the global switch during maintenance. This integration does not trigger emails or update stock.

### API and data flow

- `GET /api/general/managers-notes/toast/{locationId}/sales?date=YYYY-MM-DD` returns the public read model `SalesView` with state `UNAVAILABLE`/`PROVISIONAL`/`FINAL`. Null amounts represent no evidence. It never calls Toast.
- `GET /api/general/managers-notes/toast/{locationId}/period?start=YYYY-MM-DD` returns 14 day views from a Monday using a single date-range query.
- `POST /api/general/managers-notes/toast/{locationId}/refresh?date=YYYY-MM-DD` performs a manual bounded read, authorized with the existing company/workspace actor scope and CSRF.
- `POST /api/admin/managers-notes/toast/{locationId}/confirm-empty` with `{date,reason,confirmed:true}` records an immutable operator corroboration after that date’s cutoff; it makes no provider request or sales write.
- `GET|PUT /api/admin/managers-notes/toast/{locationId}` reads/upserts admin-only settings with explicit optimistic revision, first date, opt-in and restaurant ID. PUT accepts write-only clientId/clientSecret. Returns no material credentials. All endpoints are no-store.
- `ManagersToastService.get(locationId,date)` supplies immutable confirmed state to the separate report export integration; reading never invokes external systems. The scoped scheduler invokes `runDueForTenant` only for active companies using the existing restricted runtime connection. The database lease is committed before the HTTP phase; snapshot, check transitions and final cursor are committed atomically. Lease-token mismatch/caducity prevents late workers from publishing stale data.

```mermaid
flowchart LR
 A[Sales card / Confirmed report export] --> B[ManagersToastController / Read service]
 B --> C[(manager_toast_sales · RLS)]
 D[Manual refresh / active scoped scheduler] --> E[Durable configuration lease]
 E --> F[Toast HTTP read-only]
 F --> G[Closed checks + refund reconciliation]
 G --> H[Atomic write: report + receipt hashes + final cursor]
 H --> C
 H --> I[(manager_toast_receipts · RLS)]
 E --> J[(manager_toast_configs · encrypted · RLS)]
```

Files: `frontend/src/ManagersNotesSales.tsx`, `managersNotesSalesPresentation.ts`, `managers-notes-sales.css`; `src/main/java/com/barstock/managersnotes/toast/`; `model/ManagersToast*.java`, `tenant/ToastManagersJobs.java`. Additive Flyway V14 is included in legacy/versioned schema preparation. Existing multi-tenant database: owner only, after backup/rehearsal, apply V13 owner migration then `psql -v runtime_role=<restricted-runtime-role> -f database/multi-tenant/managers-notes-toast.sql`. All four tables are company-scoped with forced RLS, composite location FKs and tenant-local uniqueness in both schemas. No secret ciphertext is copied to support audit. Never grant the backend DDL or owner privileges.

Tests: `ToastSalesCalculatorTests` and `ManagersToastIntegrationTests` use simulated provider responses; `ToastHttpClientTests` uses only a local HTTP fixture; `frontend/tests/managersNotesSalesPresentation.test.mjs` verifies no false zero or provisional weekly sum. No production API calls are part of these tests.
## PDF diario y envío manual mediante correo privado

- `GET /api/general/managers-notes/{locationId}/{date}/mail`: versión guardada del informe, estado de ventas, SHA-256 de los datos del PDF, disponibilidad y, solo para administradores en el espacio real, destinatarios locales e historial de envíos. No hace solicitudes al proveedor.
- `GET .../mail/pdf?fingerprint=…`: PDF A4 con identidad del local y fecha, estado DRAFT/FINALIZED, Food net y total net de hoy y 52 semanas atrás, diferencia, estado Toast, responsables/notas de Opening, Closing y Kitchen, iniciales/autores y Closing Check List. Daily Manager Tasks sigue disponible en la aplicación, pero no se incluye en el PDF nuevo. Solo la versión persistida; las ventas provisionales o faltantes se distinguen y se indican los días sin pedidos confirmados por administración; nunca se inventa cero. No hay HTML externo, consultas adicionales ni archivos de entrada. El PDF se pagina, conserva texto latino y representa glifos incompatibles como `[U+codepoint]`. Tras reclamar el primer envío, se guardan los bytes exactos y se reutilizan para el mismo fingerprint; máximo 1,5 MB. No se permite descargar un informe no guardado.
- `PUT .../mail/recipients`: lista de hasta diez emails distintos por local, con revisión optimista. Solo administradores reales de esa empresa, lista vacía deshabilita envío. Normaliza y valida emails; no escribe secretos, no envía nada.
- `POST .../mail/send`: envío **manual**, requiere informe FINALIZED, cuatro importes Toast FINAL (no provisionales), PDF revisado, confirmación explícita, id y revisión del informe, fingerprint actual, revisión de destinatarios y destinatario esperado. La UI presenta un botón para los pendientes confirmados, ejecutando una solicitud por destinatario y deteniéndose si el resultado es incierto. Cambiar datos/recipientes invalida la confirmación; tras actualizar ventas también se refresca el panel.
- `POST .../mail/deliveries/{uuid}/status`: consulta manual del estado de Resend por referencia verificada y destinatario/asunto exactos; límite por entrega de una consulta por minuto y los límites globales del servicio. No reenvía correo, ni siquiera si rebotó.

Cada entrega tiene UUID propio único (aparece en el asunto y en la clave de idempotencia). Se reclama `SENDING` dentro de una transacción con bloqueo del local y única por informe/destinatario; recién después del commit se llama al servicio de correo. `SENT` significa aceptación por Resend, no entrega. `UNCERTAIN`/SENDING interrumpidos no se vuelven a enviar automáticamente. Solo un rechazo explícito antes de contactar al proveedor vuelve a READY para confirmar un intento nuevo con idéntico UUID/PDF. Consultar el estado o un UUID manual verifica el mensaje existente, sin crear nuevos. Historial registra destinatario, asunto, actor, intento, referencia y estado de entrega. Una configuración nueva no altera documentos ni destinatarios históricos; máximo veinte destinos distintos históricos por informe.

`ManagerNoteMailConfig`, `ManagerNoteMailDocument` y `ManagerNoteMailDelivery` persisten en `manager_note_mail_config`, `manager_note_mail_documents` y `manager_note_mail_deliveries`. Cada documento existe una sola vez por informe y puede tener varios destinatarios independientes. Las tres tablas participan del aislamiento multiempresa y workspace demo en las mismas conexiones ya existentes; la demo y Master soporte no configuran destinatarios, no consultan Resend ni envían correo. Los usuarios autenticados pueden descargar PDF de los informes permitidos por RLS; los emails/historial se muestran únicamente a administradores reales.

**Instalación:** Flyway V15 aditiva en legado/versionado; para un despliegue multiempresa ya migrado, operador propietario aplica V13, luego V14, luego `psql -v runtime_role=<restricted-runtime-role> -f database/multi-tenant/managers-notes-mail.sql` tras backup/restore de ensayo. V15 instala o valida RLS forzada, FK compuestas de local/informe/documento, unicidad y permisos limitados del runtime en `public` y `barstock_demo`. Sin acceso DDL para la aplicación. No importa ni envía informes históricos.

El backend reutiliza `BARSTOCK_PO_MAIL_URL` y `BARSTOCK_PO_MAIL_TOKEN` del canal privado, a través de `OrderMail`; el informe tiene el interruptor separado `BARSTOCK_MANAGERS_MAIL_ENABLED=false`. El microservicio tiene `MAIL_MANAGERS_REPORT_ENABLED=false` por defecto; activarlo exige ese flag en true, el interruptor global `MAIL_SEND_ENABLED=true` y el remitente Resend verificado. Activar ambos flags de reportes únicamente después de revisar datos y destinatarios; no almacenar credenciales en frontend/código. `RESEND_STATUS_API_KEY` sigue opcional y exclusivamente en el servicio de correo. La aplicación y la descarga de PDF siguen funcionando con el correo desactivado o caído. **No se programa ningún correo automático ni se cambia la automatización de Google Drive existente**.

```mermaid
flowchart LR
  UI[Vista previa PDF y confirmación de administrador] --> API[Backend Java]
  API -->|Informe y ventas persistidos| DB[(PostgreSQL con RLS)]
  API -->|Reserva durable por destinatario| DB
  API -->|POST send-managers-report después de commit| Email[Servicio Node privado]
  Email -->|HTTPS e idempotencia propia| Resend
  Email -->|Resultado normalizado| API
  API -->|Referencias y estado| DB
  API --> UI
```

Código: `frontend/src/ManagersNotesEmail.tsx`, `managersMailIntent.ts`, `managers-mail.css`; `src/main/java/com/barstock/managersnotes/mail/`; `model/ManagerNoteMail*.java`, repositorios y `orders/OrderMail.java`; `email-service/server.mjs`. Pruebas Java/PDF y frontend sintéticas, con transporte ficticio, sin datos ni envíos reales.

## Iniciales por tarea (Management)

Cada una de las ocho **Daily Manager Tasks** y seis **Closing Check List** tiene un selector independiente: `Sin completar` (vacío) o las iniciales y nombre completo de un empleado de Management. El identificador de empleado distingue personas con las mismas iniciales; el nombre completo permite elegir sin ambigüedad, y si también coincide el nombre se muestra el ID. Solo se ofrecen fichas activas del sector `MANAGERS` en la empresa y área (real o demo) actuales, independientemente de su equipo de propinas o permisos de acceso. El directorio `GET /api/general/managers-notes/managers` devuelve únicamente ID, nombre e iniciales, bajo la autorización y RLS ya existentes. Si no puede cargarse, se bloquea el selector, se muestra el error y es posible reintentar sin perder el borrador.

La UI envía `completedTasks` y `taskAssignments: [{key, managerId}]` en el PUT del informe. El backend valida que cada nueva selección refiera a una tarea conocida, sin duplicados, y a un empleado activo de Management de la empresa actual. No acepta iniciales/nombres suministrados por el navegador. El nombre, iniciales e ID del gerente (`managerName`, `managerInitials`, `managerId`) quedan como snapshot en el JSON del reporte. La cuenta que registró la acción se conserva por separado (`author`, `initials`, `recordedById` cuando hay cuenta real y `completedAt`). Seleccionar a otra persona no simula que esa persona autenticó o realizó el registro. Las revisiones y reintentos idénticos siguen siendo idempotentes, y una cuenta desactivada, un nombre cambiado o un cambio de sector no altera automáticamente un snapshot ya guardado. Se puede reemplazar o dejar sin completar de forma explícita mientras el informe sea borrador; los informes finalizados permanecen inmutables.

Compatibilidad: los registros históricos con un check completado sin ID se conservan con sus antiguas iniciales/autores, identificados como históricos en el selector. No se asigna un gerente ficticio. Un cliente anterior, que omite `taskAssignments`, puede conservar el estado guardado y editar las notas o reintentar el mismo envío; para completar o retirar una tarea debe actualizar la interfaz y seleccionar explícitamente. Los campos nuevos solo se serializan cuando existen, de modo que no alteran el fingerprint de PDFs históricos ni las claves de deduplicación del correo. Los PDFs nuevos muestran las iniciales y nombre de Management y, por separado, quién registró la tarea y cuándo; los anteriores mantienen su formato/archivo original. No se necesita una migración SQL.

Archivos: `frontend/src/ManagersNotes.tsx`, `managersChecklist.ts`, `managersNotesApi.ts`, `managers-notes.css` → `ManagersNoteController`, `ManagersNoteService`, `ManagersNoteView` → `TipEmployeeRepository`, JSON de `managers_notes` y `ManagersNoteDocuments`. Las pruebas ejercitan selección y sustitución, iniciales repetidas, IDs inactivos/ajenos, revisión, legacy, demo, exportación y comprobación exacta de bytes del fingerprint previo.


## Printable Managers Notes dashboard (renderer v3)

New exports use a cool-gray A4 dashboard with teal header stripe, white rounded cards, date/update/status badges, three KPI cards (total sales, Food sales, pending checks/diagnostics), and two-column operations/closing checklist cards. Signed **Total variance** and Food variance show both euros and percentage (relative to absolute prior net sales when nonzero) in green (positive), red (negative), or neutral (zero/unavailable; unavailable is a dash). Completed closing tasks appear first, retaining canonical relative order within completed/pending groups. All six tasks and their snapshots remain in the app regardless of the export sort. Each page repeats identity/date/status and actual page number. The numeric difference is calculated from the original net sales amounts and formatted to currency precision. Each note retains its recorded author/initials/timestamp; the closing rows retain both the manager selection and the recording account. Long notes paginate without silently discarding text. Daily Manager Tasks are still saved, editable in drafts and included in app progress; they are simply omitted from exports.

The closing task with stable key `CASH_BAGGED` is now labeled **Aprobation of Daily Hs**. Blank reports and editable drafts display the new label, without changing attribution or task completion; saves/finalization persist it. GET never mutates a stored draft. Already finalized reports preserve their original task label, author, timestamp and revision. No database migration or bulk rewrite is needed.

Unclaimed PDFs and their email body now use renderer v3 in their confirmation fingerprint to invalidate previews of older layouts. When an archived v1 unversioned or v2 versioned snapshot hash matches, the backend continues to return that original hash and exact PDF bytes, including the original minimal email body on a later recipient or safe retry. The private email-service builds equivalent HTML (tables and inline styles only, all untrusted fields escaped) and a readable plain-text alternative from a bounded data projection of the same snapshot. It attaches the original PDF; it accepts no client-defined sender, subject, HTML or external assets. Deploy the updated email-service before the backend; `GET /report-status` must advertise `reportTemplate:3` for newly claimed v3 sends. The new versioned private `POST /send-managers-report-v3` endpoint fails closed against older services; the legacy endpoint remains compatible. The immutable document, recipient UUID, delivery status and deduplication rules remain untouched. Existing archive mismatch behavior still prevents new sends until reviewed. No external messages are sent by this change.

### Vista previa compatible con móviles

El botón **Vista previa del informe** usa exactamente el PDF autorizado por el endpoint existente `GET .../mail/pdf?fingerprint=…`. En vez de insertar un visor PDF nativo en un iframe (que puede ofrecer solamente «Abrir» en Android), el frontend renderiza cada página a PNG en el propio navegador, con PDF.js cargado bajo demanda. La imagen se adapta al ancho de pantalla, y Anterior/Siguiente permiten recorrer documentos multipágina sin cargar todas las páginas en memoria. El PDF original sigue disponible con **Descargar PDF**; el email conserva el mismo adjunto y la misma revisión/fingerprint. Si la conversión falla, el usuario puede descargar el PDF, pero no confirmar el envío basándose en una vista previa inexistente.

El worker y las fuentes Standard14 se sirven localmente; no se transfieren notas ni ventas a CDN o servicios externos. La imagen y el PDF se mantienen solo en memoria; al cerrar el informe, cambiar de fecha/local o actualizar las ventas se cancelan las tareas y se revocan las URLs. El canvas es limitado y se libera tras convertir una página. No hay endpoints, migraciones, cambios en Resend ni solicitudes nuevas a Toast.

Archivos: `frontend/src/ManagersNotesEmail.tsx`, `managersPdfPreview.ts`, `managers-mail.css`, `frontend/scripts/copy-pdf-fonts.mjs`, `frontend/vite.config.ts`. Validación reproducible con `npm ci`, `npm test`, `npm run build` y `tests/managers-preview-browser.py` (Playwright/Chromium, servidor frontend local, documento e identidades sintéticos; comprobar imagen, navegación, PDF intacto, revocación y errores sin enviar emails).
