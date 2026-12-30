# Reportes de ventas

## Código

[`SalesReports.tsx`](../../../frontend/src/SalesReports.tsx) y [`ProductMixForm.tsx`](../../../frontend/src/ProductMixForm.tsx) implementan `/sales-reports`; [`api.ts`](../../../frontend/src/api.ts) expone vista previa, carga, historial y aplicación. [`SalesReportController.java`](../../../src/main/java/com/barstock/api/SalesReportController.java) procesa CSV y ProductMix. Persisten [`SalesReport.java`](../../../src/main/java/com/barstock/model/SalesReport.java), [`SalesRecipeLink.java`](../../../src/main/java/com/barstock/model/SalesRecipeLink.java), [`SalesItemRecipe.java`](../../../src/main/java/com/barstock/model/SalesItemRecipe.java), productos y movimientos.

## Flujo de datos

```mermaid
flowchart LR
  A[CSV o ProductMix] --> B[Preview API: parseo y propuesta]
  B --> C[React: previsualizar y confirmar mapeo sin escribir]
  C --> D[POST /api/sales-reports o /product-mix]
  D --> E[(sales_reports: archivo, líneas y READY/REJECTED)]
  E --> F[POST /api/sales-reports/id/apply]
  F --> G[Servicio transaccional: validar saldo, capacidad y solapamiento]
  G --> H[(products.stock disminuye)]
  G --> I[(stock_movements: SALE)]
  G --> J[(sales_reports: APPLIED)]
  H --> K[Dashboard y Stock recargados]
```

El CSV directo requiere SKU, cantidad vendida y mililitros vendidos. La importación puede asociar un SKU de venta con un producto o con una receta confirmada; el backend normaliza el consumo a unidades de stock (incluidos litros de keg). CSV directo y Product Mix tienen lectores separados. Las dos rutas de vista previa solo leen y sugieren coincidencias; no guardan reportes, vínculos ni movimientos. Al cargar, [SalesReportImport](../../../src/main/java/com/barstock/service/sales/SalesReportImport.java) transforma ventas directas y recetas en un mismo modelo de consumo. [StockConsumption](../../../src/main/java/com/barstock/service/sales/StockConsumption.java) agrupa por producto y redondea una vez a seis decimales; si un producto se vende directamente y también es ingrediente de una receta, genera una sola línea. La carga guarda el archivo, período, líneas normalizadas, errores y estado. Un reporte `REJECTED` no se aplica; uno `READY` aún no descuenta stock. `POST /{id}/apply` delega el descuento y los movimientos a [SalesReportApplication](../../../src/main/java/com/barstock/service/sales/SalesReportApplication.java) en una transacción, con comprobación de stock, unidades, capacidad de ingredientes y solapamientos. No vuelve a interpretar el archivo ni recalcula el precio si cambió el catálogo. La clave de importación impide duplicar un archivo para el mismo período. Las líneas guardan el precio utilizado para las comparaciones posteriores del dashboard; un reporte legado todavía pendiente captura el precio al aplicarse si no tenía uno. Los reportes ya aplicados sin precio histórico no se modifican y no se valorizan con el precio actual.

## Área de prueba

El área de prueba incluye CSV ficticios listos y aplicados; el enlace de descarga conserva el espacio de prueba. Las unidades descontadas no afectan el inventario real. Ver [Datos de prueba](../datos-prueba/README.md) para el flujo y la separación de datos.

Al previsualizar Product Mix, el selector de productos directos usa `GET /api/products/summary`: los campos escalares bastan para mostrar nombre, SKU interno y unidad, sin cargar imágenes ni asociaciones de proveedor.

## Aplicación y concurrencia

Al aplicar, el backend interpreta una sola vez el JSON guardado, indexa las deducciones por ID de producto, comprueba los saldos antes de escribir y devuelve las líneas confirmadas sin volver a leer el JSON. Bloquea los IDs del catálogo en orden con una consulta, antes de leer las versiones actuales de los productos afectados. Así no carga imágenes ni datos de los productos ajenos al reporte y una aplicación que estuvo esperando no falla por una versión anterior. Se mantiene el alcance del bloqueo: dos períodos solapados no pueden aplicarse a la vez aunque usen productos distintos. Dos períodos no solapados que descuenten el mismo producto vuelven a verificar el saldo bajo bloqueo. No se reducen los bloqueos sin medir primero las esperas con un volumen representativo.

Los nuevos movimientos de descuento de ventas guardan también la unidad de stock usada al aplicar el reporte. Las unidades históricas ya registradas no se reconstruyen ni cambian al editar el producto.

La migración V3 de PostgreSQL añade una clave foránea a las asignaciones CSV de recetas. Protege nuevas asignaciones sin alterar el CSV ni el detalle guardado de reportes anteriores; si existían referencias antiguas huérfanas, quedan a la espera de una revisión explícita. Ver [Recetas](../recetas/README.md).


### Aislamiento multiempresa (modo migrado)
Las consultas y escrituras de este módulo pasan por el contexto autenticado y las políticas RLS de PostgreSQL, incluidas las relaciones y los datos de prueba. Los identificadores de otra empresa no dan acceso. Consulte [Multiempresa y migración](../multiempresa/README.md); la activación requiere ensayo y asignación explícita de los datos existentes.
