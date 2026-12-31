# Guía técnica por módulo

Este índice describe la implementación actual. Cada README incluye rutas de interfaz, archivos, API, persistencia y un diagrama del recorrido de datos. [Arquitectura compartida](./plataforma/README.md) explica sesión, navegación y base de datos.

| Área | Módulo |
| --- | --- |
| Plataforma | [Sesión, navegación y API](./plataforma/README.md) · [Datos de prueba](./datos-prueba/README.md) |
| Bar Management | [Dashboard](./dashboard-bar/README.md) · [Productos](./productos/README.md) · [Stock](./stock/README.md) · [Proveedores](./proveedores/README.md) · [Pedidos](./pedidos/README.md) · [Localización](./localizaciones/README.md) · [Facturas](./facturas/README.md) · [Recetas](./recetas/README.md) · [Reportes de ventas](./reportes-ventas/README.md) |
| General Management | [Dashboard general](./dashboard-general/README.md) · [Turnos y horas](./turnos/README.md) · [Empleados](./empleados/README.md) · [Cash Tip Payout](./cash-tip-payout/README.md) · [Managers Notes](./managers-notes/README.md) |

Los enlaces a archivos de código son relativos a estos documentos. PostgreSQL se usa con el perfil `postgres`; el perfil por defecto usa H2 en memoria. Hibernate tiene `ddl-auto: update` en ambos perfiles. Los scripts de `database/migrations` son históricos y no sustituyen una migración nueva de los cambios actuales.

- [Multiempresa y control de acceso](multiempresa/README.md)

- [Cuenta individual y acceso de empleados](empleados/README.md#cuenta-individual-y-acceso-personal-v16)
