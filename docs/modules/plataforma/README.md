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

Al abrir la aplicación, `AuthGate` consulta `GET /api/auth/me`. Login y registro usan `POST /api/auth/login` y `/register`; el backend lee o escribe `app_users` y establece la sesión. Los cambios de contraseña usan `/api/auth/password`; logout invalida la sesión con `/api/auth/logout`. `/api/admin/users` devuelve cuentas solo para el rol administrador. Las cuentas comparten los datos de negocio: no hay aislamiento por usuario o bar.

`App.tsx` carga catálogo, proveedores, facturas y dashboard para Bar Management mediante `reload`; las pantallas generales consultan sus propios endpoints. General Management incluye rutas de lista, alta y ficha de empleados. `SpaController` reenvía esas rutas al frontend para admitir navegación directa y recarga. Una mutación de Bar Management llama a `reload` para actualizar las propiedades de React. Las llamadas API son relativas a `/api`, así que Vite puede usar su proxy local y el JAR puede servir ambos lados bajo el mismo origen.

La apariencia común se define en `frontend/src/styles.css`, `theme.css` y `design-system.css`, importados desde `main.tsx`. `theme.ts` usa el tema oscuro como valor inicial si no hay una preferencia guardada en `localStorage`; el usuario puede alternar entre oscuro y claro desde la cabecera. La paleta oscura, navegación, tarjetas, tablas, formularios, botones y estados se aplican a todas las rutas de Bar y General sin modificar sus datos ni endpoints.

`design-system.css` también separa explícitamente los colores de ambos temas para las tarjetas de objetivos, el calendario y las series de gráficos. Los modales comparten proporciones, bordes y controles legibles en los dos temas.
