# Stock

## Código

La vista `/stock` está en [`Stock.tsx`](../../../frontend/src/Stock.tsx); las conversiones de presentación están en [`inventory.ts`](../../../frontend/src/inventory.ts). [`ApiController.java`](../../../src/main/java/com/barstock/api/ApiController.java) ofrece `POST /api/products/{id}/adjust/idempotent` y `GET /api/products/{id}/movements`. [`InventoryReadController.java`](../../../src/main/java/com/barstock/api/InventoryReadController.java) expone `GET /api/products/page`. Persisten [`Product.java`](../../../src/main/java/com/barstock/model/Product.java) y [`StockMovement.java`](../../../src/main/java/com/barstock/model/StockMovement.java).

## Flujo de un ajuste

```mermaid
flowchart LR
  A[Stock: cantidad y motivo] --> B[Guardar UUID de intención y enviar]
  B --> C[ApiController: transacción y bloqueo]
  C --> I{UUID ya registrado}
  I -- sí y coincide --> R[Confirmación original]
  I -- no --> D{Salida válida y saldo >= 0}
  I -- sí y distinto --> H[Error; sin cambios]
  D -- sí --> E[(products.stock)]
  D -- sí --> F[(stock_movements: ADJUSTMENT)]
  E --> G[Stock vuelve a leer products/page]
  F --> G
  D -- no --> H[Error; sin cambios]
```

El ajuste manual acepta solo cantidades negativas. El backend calcula `stock + quantity`, rechaza saldos negativos y guarda producto y movimiento en una transacción. Las entradas `PURCHASE` llegan desde facturas; las salidas `SALE` desde reportes aplicados. En los kegs el saldo y los movimientos se guardan en **litros**. La vista pide 25 productos por página y consulta en servidor por nombre, categoría, SKU interno, proveedor o código de proveedor. Lee campos escalares y versión de foto; los bytes se solicitan por separado para miniaturas visibles. Los SKU de proveedor están en el detalle, que consulta los movimientos del producto seleccionado.

## Área de prueba

El área de prueba incluye entradas por factura, salidas por venta y un ajuste. Los cambios de stock en ese modo solo modifican el inventario ficticio. Ver [Datos de prueba](../datos-prueba/README.md) para el flujo y la separación de datos.

## Entradas por factura

[`InvoiceReceiving`](../../../src/main/java/com/barstock/service/InvoiceReceiving.java) normaliza una sola cantidad por línea, en litros para barriles, y la aplica como entrada idéntica en `products.stock` y `stock_movements.quantity_change`. El guardado de facturas es atómico. La vista consulta el mismo endpoint de movimientos y no suma una conversión por separado.

## Historial de movimientos paginado

La ficha ([`ProductDetails.tsx`](../../../frontend/src/ProductDetails.tsx)) muestra los 25 movimientos más recientes con [`ProductMovementHistory.tsx`](../../../frontend/src/ProductMovementHistory.tsx). **Cargar más movimientos** agrega la página siguiente sin recargar la ficha ni la conciliación. Si una página falla, se conservan las filas ya cargadas y se puede reintentar esa página.

`GET /api/products/{id}/movements/page` devuelve `{ items, nextCursor }`; se continúa con `?after=<nextCursor>` hasta que el cursor sea nulo. [`StockMovementRepository.java`](../../../src/main/java/com/barstock/repository/StockMovementRepository.java) lee de `stock_movements` por producto en orden descendente de fecha e ID, usando una fila adicional para detectar si hay otra página. No cuenta filas ni usa el historial mostrado para conciliar el saldo. La ruta original `/movements` conserva el array para clientes anteriores; la ficha ya no la usa.

```mermaid
flowchart LR
  A[Ficha / Cargar más] --> B[GET movimientos con cursor]
  B --> C[(stock_movements del producto)]
  C --> D[Hasta 25 filas y cursor siguiente]
  D --> A
```

## Conciliación del saldo y unidades históricas

La ficha de producto consulta `GET /api/products/{id}/reconciliation`. En el backend, `StockReconciliation` lee el saldo y suma el libro de movimientos en la misma vista de la base de datos. Para nuevas altas se guarda el saldo inicial conocido (cero en altas normales y en altas desde una factura). La ficha muestra **Stock conciliado** si saldo inicial + movimientos coincide con el saldo vigente, **Diferencia de stock** si no coincide, o **Conciliación no verificable** si falta el saldo inicial o hay unidades desconocidas o incompatibles. Es una comprobación contable, no un recuento físico; nunca corrige ni inventa cantidades.

Cada nueva compra, venta o ajuste persiste `stock_movements.quantity_unit` con la unidad de stock al registrar el movimiento (por ejemplo, litros para barriles). Ambas rutas de movimientos exponen este campo como `quantityUnit`. Los movimientos anteriores conservan el valor nulo y muestran «unidad no registrada». Las salidas manuales usan el mismo valor redondeado a seis decimales para actualizar el saldo y el libro; se rechazan cambios que redondeen a cero.

```mermaid
flowchart LR
  A[Alta controlada] --> B[(products: saldo inicial, unidad inicial)]
  C[Compra, venta o ajuste] --> D[(stock_movements: delta, unidad histórica)]
  C --> E[(products: saldo actual)]
  B --> F[GET conciliación por producto]
  D --> F
  E --> F
  F --> G[Ficha: conciliado, diferencia o no verificable]
```

## Confirmación de salidas manuales

La vista usa exclusivamente `POST /api/products/{id}/adjust/idempotent` con
UUID de intención, cantidad negativa, motivo y cuenta esperada. Antes del envío
guarda la intención exacta en `sessionStorage`, separada por cuenta y área
(real o de prueba). Si se pierde la respuesta, se cierra el formulario o se
recarga la misma pestaña, se muestra el ajuste pendiente y solo se puede
reenviar esa intención. Un HTTP 422 del endpoint identifica un rechazo sin
movimiento; los errores no confirmados conservan la referencia. No se usa
la ruta anterior como alternativa si el servidor aún no soporta la nueva.
El navegador no conserva estos borradores si se elimina su almacenamiento.

El backend comprueba la cuenta autenticada, bloquea la fila de producto y
consulta el UUID en `stock_movements` del área seleccionada. Cantidad
(redondeada a seis decimales) y motivo normalizado deben coincidir con
producto y actor. Una repetición devuelve el ID original del movimiento
aunque haya cambiado el saldo; no vuelve a descontar. Una nueva intención
recibe otro UUID. Se exige motivo no vacío, hasta 255 caracteres, también
en la ruta anterior (que conserva el contrato de respuesta pero no ofrece
idempotencia). La migración opcional V5 agrega identidad de operación, actor
e índice único sin modificar movimientos históricos. Hibernate actualiza la
estructura cuando Flyway está deshabilitado. En el área de prueba estos
datos viven en su propio esquema, junto al libro de movimientos.


### Aislamiento multiempresa (modo migrado)
Las consultas y escrituras de este módulo pasan por el contexto autenticado y las políticas RLS de PostgreSQL, incluidas las relaciones y los datos de prueba. Los identificadores de otra empresa no dan acceso. Consulte [Multiempresa y migración](../multiempresa/README.md); la activación requiere ensayo y asignación explícita de los datos existentes.
