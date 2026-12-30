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
  A --> BULK[POST /api/products/bulk]
  BULK --> SKU[ProductRepository: coincidencias de SKU del lote]
  SKU --> D[(products)]
  BULK --> C
  C --> D
  C --> E[(product_supplier_skus)]
  D --> F[GET products/page: campos escalares]
  E --> F
  F --> G[Productos: página de 25 y búsqueda]
  G --> I[Al abrir/editar: GET products/id]
  I --> J[Detalle: compras y movimientos del ID]
```

El SKU interno identifica un producto del catálogo. Cada asignación proveedor + SKU del proveedor se guarda en `ProductSupplierSku`; distintos SKU de proveedores pueden apuntar al mismo producto. Crear un producto deja stock y costo de compra en cero: las entradas se contabilizan al registrar facturas. Productos y Stock piden páginas de 25 filas a [`InventoryReadRepository`](../../../src/main/java/com/barstock/repository/InventoryReadRepository.java), ordenadas por nombre e ID y con navegación anterior/siguiente. La búsqueda se aplica en el servidor a todo el catálogo, incluidos los códigos y proveedores, sin traer sus colecciones; las columnas de texto, cantidades y precios se seleccionan de `products` sin leer bytes de foto. Los códigos se muestran en el detalle o el editor. Solo al abrir el detalle se consultan ese producto, sus movimientos y las líneas de compra filtradas por producto (no todas las facturas). La edición recarga la lista y el detalle sin modificar sus contratos de guardado. `GET /api/products/summary` sirve el catálogo escalar completo a pantallas que requieren todas las opciones.

La carga masiva de hasta 100 productos en `POST /api/products/bulk` verifica los SKU internos mediante una sola consulta de los identificadores coincidentes del lote (proyección escalar `ProductRepository.findExistingSkus`), sin cargar el catálogo completo, fotos ni entidades de proveedores. Los códigos conservan sus mayúsculas y ceros iniciales; se mantienen el recorte de espacios de la carga, los errores por duplicados internos y del proveedor, las restricciones únicas de base de datos y la transacción completa. No cambia el formulario ni los contratos de la API. La validación no modifica las unidades ni los saldos de productos existentes.

El formulario carga PNG/JPEG/WebP con `POST /api/products/{id}/image`, o borra la imagen con `DELETE` en esa ruta. `ApiController` guarda bytes, tipo MIME y versión de imagen en `Product`; `GET` sirve los bytes con sesión. La URL de [`productImage`](../../../frontend/src/api.ts) incorpora `imageVersion` para invalidar caché. Los kegs conservan tamaño de 20, 30 o 50 L; su stock y mínimo se expresan en litros, mientras costo y precio se expresan por keg. Editar el catálogo no crea un movimiento ni ajusta el stock.

## Área de prueba

El área de prueba incluye un catálogo ficticio con unidades y capacidades distintas. Las imágenes agregadas allí se guardan y sirven desde el esquema de prueba. Ver [Datos de prueba](../datos-prueba/README.md) para el flujo y la separación de datos.

## Productos nuevos al recibir facturas

[`ProductCatalog`](../../../src/main/java/com/barstock/service/ProductCatalog.java) comparte el armado de productos y códigos de proveedor entre la API de catálogo y la recepción. Cuando se carga un producto nuevo desde Facturas, sus datos se guardan en la misma transacción que la factura y la entrada de stock; un error posterior no deja el alta parcial. No cambia el formulario ni el contrato de la API.

En las nuevas altas, el backend registra el saldo inicial conocido y su unidad. La ficha consulta `GET /api/products/{id}/reconciliation` y distingue balances conciliados, diferencias y falta de datos históricos; los productos anteriores no reciben un saldo inicial reconstruido. El coste vigente de la última recepción y el promedio ponderado de las compras son cifras separadas. Ver [Stock](../stock/README.md#conciliación-del-saldo-y-unidades-históricas).

## Proveedor directo anterior a los códigos por proveedor

En PostgreSQL, la [migración V3](../../../src/main/resources/db/migration/postgresql/V3__supplier_codes_and_recipe_references.sql) copia la asociación anterior `products.supplier_id + products.sku` a `product_supplier_skus` solo si el producto no tiene códigos explícitos, existe el proveedor, el código cabe sin recortes y el par proveedor + SKU no está ocupado ni duplicado en registros antiguos. Los códigos de otros artículos, las asignaciones explícitas y las facturas históricas no se modifican. Cambiar mayúsculas, recortar o elegir otro proveedor cambiaría un identificador: los casos dudosos conservan su valor tal como estaba.

`products.supplier_id` y la lectura de respaldo se mantienen para datos conflictivos y clientes anteriores. No se convierte en «proveedor preferido». Usá la [auditoría de referencias](../../../database/postgresql/audit_supplier_recipe_references.sql) por esquema para identificar categorías pendientes antes de considerar retirar la columna.

En la ficha, el historial de stock muestra 25 movimientos por vez. **Cargar más movimientos** agrega la página siguiente; los indicadores de conciliación siguen consultando el saldo completo. Véase [Stock](../stock/README.md#historial-de-movimientos-paginado).

## Unidad de medida fija después del alta

La unidad se asigna al dar de alta el producto (formulario individual, carga múltiple o producto nuevo de una factura). Una vez guardado, el formato se muestra sin posibilidad de cambiarlo en el editor de `Products.tsx`, tanto desde la lista como desde el detalle de producto. También permanece fijo si el alta ya se guardó pero falló la carga de la imagen. Los demás campos siguen siendo editables.

`PUT /api/products/{id}` conserva su contrato de entrada, incluida la unidad original. `ProductCatalog.configure` verifica la unidad persistida antes de modificar el producto y devuelve HTTP 400 si la petición contiene una unidad diferente, incluso si no hay existencias ni movimientos. No reescribe saldos, unidades históricas ni unidades de productos anteriores. Para vender el mismo artículo con otra unidad de medida, crea otro producto. Esta regla no restringe por sí sola el tamaño de keg ni la capacidad de envases: esas propiedades siguen siendo editables, por lo que cambiar su equivalencia puede afectar valoraciones y consumos futuros.


## Pedidos de compra

Los [pedidos de compra](../pedidos/README.md) consultan productos activos y SKU por proveedor, respetan la unidad de compra existente, y solicitan precio unitario confirmado por oferta. Crear o enviar un pedido no afecta stock.


### Aislamiento multiempresa (modo migrado)
Las consultas y escrituras de este módulo pasan por el contexto autenticado y las políticas RLS de PostgreSQL, incluidas las relaciones y los datos de prueba. Los identificadores de otra empresa no dan acceso. Consulte [Multiempresa y migración](../multiempresa/README.md); la activación requiere ensayo y asignación explícita de los datos existentes.
