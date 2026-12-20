# Facturas de proveedor

## Código

- Frontend `/invoices`: [`Invoices.tsx`](../../../frontend/src/Invoices.tsx) construye y revisa la factura; [`invoiceOcr.ts`](../../../frontend/src/invoiceOcr.ts) interpreta el OCR ejecutado en el navegador; [`api.ts`](../../../frontend/src/api.ts) envía los datos confirmados.
- Backend: [`ApiController.java`](../../../src/main/java/com/barstock/api/ApiController.java), `GET/POST /api/invoices`; [`InvoiceReceiving`](../../../src/main/java/com/barstock/service/InvoiceReceiving.java) realiza la recepción transaccional.
- Datos: [`SupplierInvoice.java`](../../../src/main/java/com/barstock/model/SupplierInvoice.java), [`SupplierInvoiceItem.java`](../../../src/main/java/com/barstock/model/SupplierInvoiceItem.java), [`Product.java`](../../../src/main/java/com/barstock/model/Product.java) y [`StockMovement.java`](../../../src/main/java/com/barstock/model/StockMovement.java).

## Flujo

```mermaid
flowchart LR
  A[Foto opcional] --> B[OCR local y parser]
  B --> C[Formulario: revisar o completar líneas]
  X[Entrada manual] --> C
  C --> D[POST /api/invoices]
  D --> E[InvoiceReceiving: valida proveedor, número y SKU; normaliza cantidades]
  E --> F[(supplier_invoices + items)]
  E --> G[(products: nuevo item si corresponde; stock y costo)]
  E --> H[(stock_movements: PURCHASE)]
  F --> I[App.reload: facturas, stock y dashboard]
  G --> I
  H --> I
```

La foto y las sugerencias OCR permanecen en el navegador. Nada cambia en la base hasta confirmar el formulario. La API rechaza números repetidos para un proveedor; cada línea elige un producto existente o aporta `newProduct` con los datos requeridos. En el mismo `POST`, el backend crea productos nuevos, guarda encabezado y líneas, suma el stock y fija el costo del producto al último costo unitario recibido. Para kegs convierte cantidad de kegs × tamaño en litros antes de sumar stock y crear el movimiento. La transacción evita una factura parcialmente recibida. Se persisten los **datos** de la factura, no su imagen. El estado de pago `PENDING`, `PAID` u `OVERDUE` no cambia el momento de recepción del stock.

## Área de prueba

El área de prueba incluye facturas ficticias pagadas y pendientes que ingresan stock en el mismo esquema de prueba. Ver [Datos de prueba](../datos-prueba/README.md) para el flujo y la separación de datos.

## Recepción atómica

`POST /api/invoices` delega en [`InvoiceReceiving`](../../../src/main/java/com/barstock/service/InvoiceReceiving.java). Una sola transacción resuelve proveedor, productos y códigos, registra factura y movimientos y actualiza stock y coste. Cada línea convierte una única cantidad a stock (litros para barriles) y reutiliza ese mismo valor para saldo y movimiento. Si falla una línea, el servidor revierte también los productos y las actualizaciones de las líneas anteriores. Si no se indica fecha, el servidor usa el calendario comercial de Dublín. El formulario y la respuesta mantienen su contrato.

[`InvoiceLineEditor.tsx`](../../../frontend/src/InvoiceLineEditor.tsx) muestra
las líneas manuales o propuestas por OCR, incluyendo cantidades, unidades y
subtotales. `Invoices.tsx` conserva la revisión y el envío de la factura.
Si se deja la fecha vacía, la recepción usa el día comercial de Dublín.
