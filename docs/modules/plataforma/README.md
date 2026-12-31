# Plataforma: sesión, navegación y API

## Código y responsabilidades

- Frontend: [`App.tsx`](../../../frontend/src/App.tsx) define las rutas Bar/General; [`Auth.tsx`](../../../frontend/src/Auth.tsx) protege la aplicación, muestra login/registro/cuenta y lista usuarios administradores; [`api.ts`](../../../frontend/src/api.ts) centraliza `fetch`, cookies y CSRF; [`types.ts`](../../../frontend/src/types.ts) contiene los contratos TypeScript.
- Backend: [`AuthController.java`](../../../src/main/java/com/barstock/api/AuthController.java) atiende `/api/auth/*` y `/api/admin/users`; [`SecurityConfig.java`](../../../src/main/java/com/barstock/config/SecurityConfig.java) configura acceso y sesión; [`SpaController.java`](../../../src/main/java/com/barstock/config/SpaController.java) reenvía rutas de React; [`AdminDataConfig.java`](../../../src/main/java/com/barstock/config/AdminDataConfig.java) crea el administrador inicial si está configurado.
- Datos: [`AppUser.java`](../../../src/main/java/com/barstock/model/AppUser.java) y [`UserRepository.java`](../../../src/main/java/com/barstock/repository/UserRepository.java). Configuración de H2/PostgreSQL en [`application.yml`](../../../src/main/resources/application.yml).

## Flujo

```mermaid
flowchart LR
  A[AuthGate en React] --> B[api.ts: cookie y CSRF]
  B --> C[AuthController]
  C --> D[SecurityConfig: sesión]
  C --> E[(app_users)]
  D --> F[App: rutas Bar o General]
  F --> G[Componentes de módulo]
  G --> B
```

Al abrir la aplicación, `AuthGate` consulta `GET /api/auth/me`. Login y registro usan `POST /api/auth/login` y `/register`; el backend lee o escribe `app_users` y establece la sesión. Los cambios de contraseña usan `/api/auth/password`; logout invalida la sesión con `/api/auth/logout`. `/api/admin/users` devuelve cuentas solo para el rol administrador. Las cuentas (modo legado) comparten los datos de negocio: no hay aislamiento por usuario o bar.

`App.tsx` separa las rutas Bar de las de General. Tras comprobar la sesión, cada pantalla solicita solo lo que usa: Turnos no solicita productos, proveedores, facturas ni el dashboard de Bar. Al entrar en Bar se consultan los recursos de la pantalla elegida; por ejemplo, el dashboard solicita sus métricas y el catálogo, mientras Proveedores solo solicita su lista. El contenedor conserva datos visibles durante una recarga, ignora las respuestas que quedaron obsoletas al cambiar de ruta y solo reintenta la lectura que falló. Los datos se vuelven a consultar al volver a otra pantalla, sin caché global. General Management incluye rutas de lista, alta y ficha de empleados. `SpaController` reenvía esas rutas al frontend para admitir navegación directa y recarga. Las llamadas API son relativas a `/api`, así que Vite puede usar su proxy local y el JAR puede servir ambos lados bajo el mismo origen.

## Diseño compartido

La interfaz adapta [la guía de FleetTrack](../../../GUIA_DISENO_FLEETTRACK.md) a la marca y la navegación de BarStock. [`theme.css`](../../../frontend/src/theme.css) concentra las dos paletas; [`styles.css`](../../../frontend/src/styles.css) define los controles y paneles comunes y [`design-system.css`](../../../frontend/src/design-system.css) define la estructura y el acceso.

El tema oscuro es el predeterminado. El selector funciona en el acceso y dentro de la app; la elección se guarda como `barstock-theme` en el navegador, se aplica antes del primer render y se sincroniza entre pestañas. Si el almacenamiento no está disponible, el selector sigue funcionando en la pestaña actual.

En escritorio los enlaces aparecen en la barra lateral, separados por Bar y General Management. Hasta 768 px se abren desde el menú superior: Escape o seleccionar una sección cierra el cajón y devuelve el foco al botón. Las tablas anchas se desplazan dentro de su panel. Las rutas, los permisos, la API y la base de datos no cambian.

## Área de prueba

El acento de BarStock vuelve a lima en oscuro y a verde bosque en claro. La sección de prueba es exclusiva de administradores. Usa las mismas rutas de negocio con un esquema separado; la sesión y la gestión de la cuenta siguen en el esquema habitual. Ver [Datos de prueba](../datos-prueba/README.md) para el flujo y la separación de datos.

## Migraciones PostgreSQL

El modo optativo `BARSTOCK_VERSIONED_SCHEMA=true` usa Flyway y validación de Hibernate para el esquema habitual y para la demo. Antes de activarlo en Railway se debe ensayar una copia restaurada y anonimizada. Ver el [procedimiento PostgreSQL](../../../database/postgresql/README.md). En el piloto la aplicación queda con una réplica; las sesiones siguen siendo locales al proceso.

## Integración continua

El [workflow BarStock CI](../../../.github/workflows/ci.yml) ejecuta las pruebas y compilación del frontend, Maven con H2 y Maven contra PostgreSQL 17 desechable, sin conectarse a Railway. En PostgreSQL se exige además que las suites de referencia de migraciones y bloqueos se ejecuten sin omisiones. Los checks se administran desde GitHub, no desde la API ni las rutas de la aplicación. Ver [compilación y pruebas](../../../README.md#compilación-y-pruebas) para configurar posteriormente las comprobaciones requeridas antes de fusionar a `main`.


## Pedidos de compra

La sección administrativa [Pedidos a proveedores](../pedidos/README.md) es exclusiva para ADMIN, por tratarse de una acción de compra y contacto externo. El área de prueba permite la vista previa y las descargas, pero bloquea el envío real.

La navegación ADMIN incluye Localización (`/locations`); su API `/api/locations` y Pedidos comparten el aislamiento real/demo. El registro de locales no implica segregación multi-empresa.


### Aislamiento multiempresa (modo migrado)
Las consultas y escrituras de este módulo pasan por el contexto autenticado y las políticas RLS de PostgreSQL, incluidas las relaciones y los datos de prueba. Los identificadores de otra empresa no dan acceso. Consulte [Multiempresa y migración](../multiempresa/README.md); la activación requiere ensayo y asignación explícita de los datos existentes.

El modo BARSTOCK_MAINTENANCE=true devuelve 503 sin tocar registros y mantiene GET /api/health para el corte controlado (ver guía multiempresa).

### Ciclo de vida de cuentas (multiempresa)

`Auth.tsx` muestra el estado de cada cuenta y un diálogo de baja/reactivación o recuperación con motivo; las acciones sólo se presentan en datos reales para los administradores y en soporte master. `CompanyController` y `CompanyAccounts` autorizan cada mutación por empresa, bloquean la propia cuenta y la baja del último administrador activo, y auditan el cambio sin incluir contraseñas. `AuthController` establece una generación de sesión al iniciar; `TenantFilter` compara dicha generación y el estado en la base antes de cada API autenticada. El cambio de contraseña propia conserva únicamente la sesión actual renovada; las demás deben iniciar sesión de nuevo. Recuperación usa contraseña temporal distinta con cambio obligatorio, no modifica el estado activo/inactivo. El detalle de endpoints, ensayo y migración V11 está en [Multiempresa](../multiempresa/README.md).

```mermaid
flowchart LR
  A[Usuarios / Mi cuenta] --> B[API autenticada + CSRF]
  B --> C[Revisión de actor y compañía]
  C --> D[(app_users + generación de sesión)]
  C --> E[(company_audit: sólo motivo y cuenta)]
  D --> F[TenantFilter: próxima API]
  F -->|Generación anterior o baja| G[401: iniciar sesión nuevamente]
```

## MyAdmin Cloud — telemetría operativa opt-in

Backend Java y email-service Node exponen `GET /internal/telemetry` únicamente
para el colector. No hay agente push, temporizador, consulta remota ni coste de
egreso periódico impuesto por BarStock. MyAdmin Cloud decide cuándo consultar.
Configurar cada servicio por separado (secrets Railway, nunca en el repositorio):

| Variable | Descripción |
|---|---|
| `MYADMIN_TELEMETRY_ENABLED` | `true` para activar; desactivada por defecto |
| `MYADMIN_TELEMETRY_READ_TOKEN` | Secreto ASCII aleatorio de al menos 32 caracteres y máximo 256, distinto por servicio; alfanumérico, _ y - |
| `MYADMIN_TELEMETRY_ENVIRONMENT` | production (por defecto), test, development |
| `MYADMIN_TELEMETRY_VERSION` | Versión publicada explícitamente, opcional (unknown) |
| `RAILWAY_GIT_COMMIT_SHA` | SHA de despliegue (si lo provee Railway; unknown si no) |
| `MYADMIN_TELEMETRY_LATENCY_WINDOW_SECONDS` | Ventana local de latencia, 60s por defecto, 30–3600 |

El colector realiza HTTPS GET con `Authorization: Bearer <secreto>`. El
servicio responde 404 si está deshabilitado o la solicitud no es un GET exacto,
401 sin el token independiente válido, y 200 JSON con no-store si está autorizado.
Usar TLS en el ingreso Railway o proxy autorizado; no exponer email-service
públicamente solo para monitoreo si el colector dispone de red privada.
No reutilizar el token de correo ni los de MyAdmin. No poner tokens en URLs,
logs, frontend o parámetros. Ejemplo de comprobación local con token sintético:
`curl -H "Authorization: Bearer $MYADMIN_TELEMETRY_READ_TOKEN" https://<host>/internal/telemetry`.
No existe UI nueva en BarStock: la lectura la realiza MyAdmin Cloud.

Contrato `schema_version:1`: `application:"barstock"`,
`service:"backend"|"email-service"`, `batch_id` UUID por lectura,
`instance_id` UUID estable por proceso, `counter_mode:"cumulative"`,
`captured_at` UTC, versión/commit, `interval_seconds` ventana de latencia.
`requests_total`, `errors_total`, `requests_4xx`, `requests_5xx` son
contadores acumulados desde inicio (errores HTTP 4xx/5xx); calcular diferencias
solo entre lecturas de la misma instancia; no restar después de un reinicio.
Se cuentan respuestas API en backend y respuestas del servicio de correo,
sin incluir la lectura de telemetría. `uptime_seconds`, `memory_bytes`
(heap utilizado) y `threads` (solo JVM) son gauges, no contadores.
`latency_p50_ms/p95_ms/p99_ms` usan histograma acotado: límite superior
aproximado de buckets de 10s; ventana puede incluir hasta 9s extra y al inicio
solo las muestras existentes. Se omiten si no hay muestras recientes o el p99 supera 600.000 ms (rango del colector); los contadores permanecen veraces.
Las rutas tienen contadores acumulados, percentiles recientes y una lista fija;
solo se incluyen rutas con latencia observada dentro de la ventana.
Los gauges `db_connections_active` y `db_connections_max` del pool Hikari vivo se leen del MXBean existente; no solicitan ni abren conexiones. `db` permanece unknown: el estado del pool no prueba disponibilidad de la base de datos.
Dependencias `email_service` y `resend` se basan en comprobaciones operativas
existentes, pasan a unknown al caducar la ventana; no hay sondeos DB añadidos.
La ausencia de un dato no equivale a cero ni a estado saludable.
Si el colector falla, BarStock sigue funcionando; si reinicia el proceso,
los agregados en memoria vuelven a cero y cambia instance_id.
No hay información por empresa, usuario, cliente, proveedor, URL real,
cabeceras, cuerpos, correos, secretos, registros o datos personales.
Archivos: `src/main/java/com/barstock/telemetry/`, `email-service/telemetry.mjs`,
`email-service/server.mjs`; no migraciones, tablas ni cambios RLS.

### Relay privado opcional de email-service
El servicio de correo permanece sin dominio público. El colector puede consultar
`GET /internal/telemetry/email-service` en el backend público por HTTPS.
Para activarlo: definir `MYADMIN_TELEMETRY_EMAIL_RELAY_TOKEN` en backend igual
al `MYADMIN_TELEMETRY_READ_TOKEN` de email-service, **distinto** del token backend;
habilitar telemetría y conservar `BARSTOCK_PO_MAIL_URL` con el origen privado
`http://<servicio>.railway.internal:<puerto>` ya configurado. No se crea dominio nuevo.
El backend reenvía exclusivamente al endpoint fijo, no acepta host, parámetros,
método distinto de GET ni cabeceras arbitrarias. Valida token, límite de 2 lecturas
en paralelo, 3s máximo, cuerpo ≤16KiB y esquema de agregados exacto; sin redirecciones,
sin transmitir headers ni datos arbitrarios del upstream. Si no responde o es
inválido, 503 en esta ruta únicamente. No se realizan consultas al servicio de
correo durante peticiones de negocio ni cambios a los envíos.

Managers Notes se abre en `/general/managers-notes` y utiliza el mismo cliente autenticado, cabeceras de empresa/actor, navegación compartida y aislamiento de área de prueba. Véase [Managers Notes](../managers-notes/README.md).

### Área personal de empleados

`EMPLOYEE` usa una rama de navegación independiente (`EmployeeHome.tsx`) que redirige rutas de gestión a `/employee` y consume únicamente `/api/employee/me`. La autorización API no depende del navegador: `SecurityConfig` deniega toda ruta que no esté autorizada expresamente para el rol y `TenantFilter` revalida cuenta, versión de sesión, empresa y cambio de contraseña. El formulario de login admite correo existente o nombre de usuario; la cuenta permite cambiar su contraseña y cerrar sesión. Formas de configuración/recuperación no devuelven contraseñas ni registran sus valores.
