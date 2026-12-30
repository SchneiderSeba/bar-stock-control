# Proveedores

## Código y datos

[`Suppliers.tsx`](../../../frontend/src/Suppliers.tsx) implementa `/suppliers`; [`api.ts`](../../../frontend/src/api.ts) envía las peticiones. [`ApiController.java`](../../../src/main/java/com/barstock/api/ApiController.java) implementa `GET/POST /api/suppliers` y `PUT /api/suppliers/{id}`. [`Supplier.java`](../../../src/main/java/com/barstock/model/Supplier.java) se guarda mediante [`SupplierRepository.java`](../../../src/main/java/com/barstock/repository/SupplierRepository.java).

```mermaid
flowchart LR
  A[Suppliers: alta o edición] --> B[api.createSupplier / updateSupplier]
  B --> C[ApiController]
  C --> D[(suppliers)]
  D --> E[App.reload]
  E --> A
  D --> F[Facturas y ProductSupplierSku]
```

El formulario modifica nombre, contacto, email, teléfono y Tax ID. La edición conserva el ID del proveedor, por lo que facturas y SKU vinculados continúan apuntando al mismo registro. Las asignaciones de SKU se gestionan desde Productos; la factura utiliza el proveedor seleccionado para validar esos códigos. No se registra stock ni movimientos al editar un proveedor.

## Área de prueba

El área de prueba incluye dos proveedores ficticios vinculados al catálogo por SKU. Ver [Datos de prueba](../datos-prueba/README.md) para el flujo y la separación de datos.

## Códigos antiguos

La migración de PostgreSQL V3 copia a `product_supplier_skus` las asignaciones antiguas inequívocas, una sola vez por esquema, sin cambiar el proveedor registrado en las facturas. Un SKU libre en otro proveedor no se considera un conflicto para este proveedor. Si el mismo proveedor ya usa ese SKU en otro producto, no se reasigna: el vínculo nuevo queda pendiente de revisión y se conserva la referencia anterior. Ver el [módulo Productos](../productos/README.md) para criterios y auditoría.


## Pedidos de compra

Los [pedidos](../pedidos/README.md) usan el email configurado del proveedor y su catálogo de SKU activos; no modifican las referencias ni el contacto. La orden conserva un snapshot histórico aunque luego se edite el proveedor.


### Aislamiento multiempresa (modo migrado)
Las consultas y escrituras de este módulo pasan por el contexto autenticado y las políticas RLS de PostgreSQL, incluidas las relaciones y los datos de prueba. Los identificadores de otra empresa no dan acceso. Consulte [Multiempresa y migración](../multiempresa/README.md); la activación requiere ensayo y asignación explícita de los datos existentes.
