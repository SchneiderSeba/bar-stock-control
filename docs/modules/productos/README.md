# Productos

## Código

- Interfaz `/products` y `/products/:id`: [`Products.tsx`](../../../frontend/src/Products.tsx), [`ProductDetails.tsx`](../../../frontend/src/ProductDetails.tsx) y [`ProductLink.tsx`](../../../frontend/src/ProductLink.tsx). Las peticiones están en [`api.ts`](../../../frontend/src/api.ts).
- Backend: [`InventoryReadController.java`](../../../src/main/java/com/barstock/api/InventoryReadController.java) publica `GET /api/products/page`, `GET /api/products/{id}`, `GET /api/products/{id}/purchases` y `GET /api/products/summary`. [`ApiController.java`](../../../src/main/java/com/barstock/api/ApiController.java), endpoints `GET/POST /api/products`, `POST /api/products/bulk`, `PUT /api/products/{id}`, imagen y movimientos por producto.
- Persistencia: [`Product.java`](../../../src/main/java/com/barstock/model/Product.java), [`ProductSupplierSku.java`](../../../src/main/java/com/barstock/model/ProductSupplierSku.java), sus repositorios y [`StockMovement.java`](../../../src/main/java/com/barstock/model/StockMovement.java).

## Flujo de datos

```mermaid
flowchart LR
  A[Products: formulario] --> B[api.createProduct / updateProduct]
  B --> C[ApiController y ProductCatalog: validan formato y proveedores]
  C --> D[(products)]
  C --> E[(product_supplier_skus)]
  D --> F[GET products/page: campos escalares]
  E --> F
  F --> G[Productos: página de 25 y búsqueda]
  G --> I[Al abrir/editar: GET products/id]
  I --> J[Detalle: compras y movimientos del ID]
```

El SKU interno identifica un producto del catálogo. Cada asignación proveedor + SKU del proveedor se guarda en `ProductSupplierSku`; distintos SKU de proveedores pueden apuntar al mismo producto. Crear un producto deja stock y costo de compra en cero: las entradas se contabilizan al registrar facturas. Productos y Stock piden páginas de 25 filas a [`InventoryReadRepository`](../../../src/main/java/com/barstock/repository/InventoryReadRepository.java), ordenadas por nombre e ID y con navegación anterior/siguiente. La búsqueda se aplica en el servidor a todo el catálogo, incluidos los códigos y proveedores, sin traer sus colecciones; las columnas de texto, cantidades y precios se seleccionan de `products` sin leer bytes de foto. Los códigos se muestran en el detalle o el editor. Solo al abrir el detalle se consultan ese producto, sus movimientos y las líneas de compra filtradas por producto (no todas las facturas). La edición recarga la lista y el detalle sin modificar sus contratos de guardado. `GET /api/products/summary` sirve el catálogo escalar completo a pantallas que requieren todas las opciones.

El formulario carga PNG/JPEG/WebP con `POST /api/products/{id}/image`, o borra la imagen con `DELETE` en esa ruta. `ApiController` guarda bytes, tipo MIME y versión de imagen en `Product`; `GET` sirve los bytes con sesión. La URL de [`productImage`](../../../frontend/src/api.ts) incorpora `imageVersion` para invalidar caché. Los kegs conservan tamaño de 20, 30 o 50 L; su stock y mínimo se expresan en litros, mientras costo y precio se expresan por keg. Editar el catálogo no crea un movimiento ni ajusta el stock.

## Área de prueba

El área de prueba incluye un catálogo ficticio con unidades y capacidades distintas. Las imágenes agregadas allí se guardan y sirven desde el esquema de prueba. Ver [Datos de prueba](../datos-prueba/README.md) para el flujo y la separación de datos.

## Productos nuevos al recibir facturas

[`ProductCatalog`](../../../src/main/java/com/barstock/service/ProductCatalog.java) comparte el armado de productos y códigos de proveedor entre la API de catálogo y la recepción. Cuando se carga un producto nuevo desde Facturas, sus datos se guardan en la misma transacción que la factura y la entrada de stock; un error posterior no deja el alta parcial. No cambia el formulario ni el contrato de la API.
