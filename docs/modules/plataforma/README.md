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
