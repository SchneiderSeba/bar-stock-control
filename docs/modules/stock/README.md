# Stock

## Código

La vista `/stock` está en [`Stock.tsx`](../../../frontend/src/Stock.tsx); las conversiones de presentación están en [`inventory.ts`](../../../frontend/src/inventory.ts). [`ApiController.java`](../../../src/main/java/com/barstock/api/ApiController.java) ofrece `GET /api/products`, `POST /api/products/{id}/adjust` y `GET /api/products/{id}/movements`. Persisten [`Product.java`](../../../src/main/java/com/barstock/model/Product.java) y [`StockMovement.java`](../../../src/main/java/com/barstock/model/StockMovement.java).

## Flujo de un ajuste

```mermaid
flowchart LR
  A[Stock: cantidad y motivo] --> B[api.adjustStock]
  B --> C[ApiController.adjustStock: transacción]
  C --> D{Salida válida y saldo >= 0}
  D -- sí --> E[(products.stock)]
  D -- sí --> F[(stock_movements: ADJUSTMENT)]
  E --> G[App.reload y pantalla]
  F --> G
  D -- no --> H[Error; sin cambios]
```

El ajuste manual acepta solo cantidades negativas. El backend calcula `stock + quantity`, rechaza saldos negativos y guarda producto y movimiento en una transacción. Las entradas `PURCHASE` llegan desde facturas; las salidas `SALE` desde reportes aplicados. En los kegs el saldo y los movimientos se guardan en **litros**. La vista usa el catálogo recargado para búsqueda, mínimos y saldos; el detalle de producto consulta los movimientos.

## Área de prueba

El área de prueba incluye entradas por factura, salidas por venta y un ajuste. Los cambios de stock en ese modo solo modifican el inventario ficticio. Ver [Datos de prueba](../datos-prueba/README.md) para el flujo y la separación de datos.

## Entradas por factura

[`InvoiceReceiving`](../../../src/main/java/com/barstock/service/InvoiceReceiving.java) normaliza una sola cantidad por línea, en litros para barriles, y la aplica como entrada idéntica en `products.stock` y `stock_movements.quantity_change`. El guardado de facturas es atómico. La vista consulta el mismo endpoint de movimientos y no suma una conversión por separado.
