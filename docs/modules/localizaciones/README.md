# Localización
Ruta `/locations`, opción **Localización** en ambas áreas de gestión, solo ADMIN. Permite registrar y editar varios locales de la misma empresa con nombre y dirección. No hay un borrado de locales que pueda romper pedidos históricos. Esta mejora registra las sedes de expedición; no introduce multi-tenancy ni separa el inventario, las facturas o las nóminas por sede.

- `GET /api/locations`: lista de locales registrados.
- `POST /api/locations`: alta (nombre, dirección).
- `PUT /api/locations/{id}`: edición con bloqueo de fila; no modifica el contador de pedidos.
- La selección del local en Pedidos consulta esta lista y el servidor obtiene la dirección y el nombre de la fila bloqueada. Los pedidos guardan un snapshot inmutable, no recalculado al editar el local.
- `bar_locations` (V9) vive en el mismo esquema que ese workspace: producción o demo. El generador de prueba agrega dos locales ficticios y la limpieza solo elimina los del esquema demo.
- Cada local tiene un contador interno de pedidos, actualizado en la misma transacción de creación bajo bloqueo. La referencia usa `PO` + ID de local en base 36 (4 caracteres) + contador decimal de 6 dígitos + letra de control. El UUID de solicitud separado conserva la idempotencia. Si se agota el espacio, se rechaza la creación, no se reutilizan números.

```mermaid
flowchart LR
  UI[Localización] --> API[/api/locations]
  API --> DB[(bar_locations)]
  Order[Pedidos] --> DB
  DB --> Snapshot[Nombre y dirección históricos]
```

Código: [Locations.tsx](../../../frontend/src/Locations.tsx), [LocationController.java](../../../src/main/java/com/barstock/locations/LocationController.java), [BarLocation.java](../../../src/main/java/com/barstock/model/BarLocation.java), [BarLocationRepository.java](../../../src/main/java/com/barstock/repository/BarLocationRepository.java). Pruebas de permisos ADMIN, aislamiento demo, edición y numeración concurrente en el módulo Pedidos.


### Aislamiento multiempresa (modo migrado)
Las consultas y escrituras de este módulo pasan por el contexto autenticado y las políticas RLS de PostgreSQL, incluidas las relaciones y los datos de prueba. Los identificadores de otra empresa no dan acceso. Consulte [Multiempresa y migración](../multiempresa/README.md); la activación requiere ensayo y asignación explícita de los datos existentes.
