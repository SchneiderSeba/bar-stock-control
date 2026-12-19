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
