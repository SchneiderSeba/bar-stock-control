# Facturas de proveedor

## Código

- Frontend `/invoices`: [`Invoices.tsx`](../../../frontend/src/Invoices.tsx) construye y revisa la factura; [`invoiceOcr.ts`](../../../frontend/src/invoiceOcr.ts) interpreta el OCR ejecutado en el navegador; [`api.ts`](../../../frontend/src/api.ts) envía los datos confirmados.
- Backend: [`ApiController.java`](../../../src/main/java/com/barstock/api/ApiController.java), `GET/POST /api/invoices`; [`InvoiceReceiving`](../../../src/main/java/com/barstock/service/InvoiceReceiving.java) realiza la recepción transaccional. [`InventoryReadController.java`](../../../src/main/java/com/barstock/api/InventoryReadController.java) publica las lecturas ligeras.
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
  F --> I[GET invoices/page: 25 encabezados]
  I --> J[Al expandir: GET invoices/id/lines]
  S[Proveedor elegido] --> O[GET suppliers/id/invoice-products]
  O --> C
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

## Consultas bajo demanda

La lista consulta `GET /api/invoices/page`: datos de encabezado y cantidad de líneas, 25 filas por página, por fecha e ID descendentes. [`InventoryReadRepository`](../../../src/main/java/com/barstock/repository/InventoryReadRepository.java) proyecta los campos y calcula la cantidad en SQL, sin materializar entidades de producto ni notas o líneas completas. Expandir una factura pide `GET /api/invoices/{id}/lines` con solo sus líneas y los campos de identificación/formato necesarios; si falla, se puede reintentar ahí. Al elegir un proveedor, el formulario solicita `GET /api/suppliers/{id}/invoice-products`, que obtiene los códigos y formatos de ese proveedor, incluidos vínculos heredados. Esa misma lista alimenta el selector y la sugerencia de OCR, sin imágenes ni catálogo global. Los contratos anteriores de listado y recepción quedan disponibles para otros clientes.

El costo vigente del producto sigue siendo el de la **última recepción registrada**, no el de la factura con la fecha documental más reciente. Al recibir una factura atrasada se guarda su coste en la línea y se actualiza el vigente con el de esa recepción; el promedio histórico ponderado de compras sigue mostrándose por separado en la ficha. Cada nuevo movimiento de compra conserva su unidad de stock (litros para kegs), distinta del formato de la línea de factura. Ver [conciliación de stock](../stock/README.md#conciliación-del-saldo-y-unidades-históricas).

## Precisión monetaria

Las nuevas recepciones validan cantidades con hasta 9 dígitos enteros y 3 decimales, y costes unitarios con hasta 10 enteros y 2 decimales (precisión de las columnas existentes). Cada subtotal se redondea una única vez al céntimo, `HALF_UP`, y el encabezado suma esos subtotales persistidos. Ejemplo: dos líneas de 0,335 × €1,00 son €0,34 + €0,34 = €0,68. Importes que excedan `numeric(14,2)` se rechazan con 400 y se revierte toda la recepción. No se redondea el stock a céntimos: conserva su precisión de 6 decimales y su conversión a litros. El coste unitario mantiene dos decimales. `invoiceMoney.ts` usa aritmética entera para mostrar la misma suma antes de confirmar; al abrir una factura, la API de líneas devuelve `lineTotal` persistido, sin recalcular el historial. No se reescriben facturas históricas ni se modifican las columnas de base de datos.

## Liquidación y filtros

En `/invoices` se filtra por proveedor, estado, número parcial (literal, sin distinguir mayúsculas) y rango inclusivo de fechas de factura. `GET /api/invoices/page?page=0&supplierId=…&status=…&q=…&from=…&to=…` conserva la página de 25 y orden fecha/ID descendente; los filtros se evalúan antes del límite y se reinicia la página cuando cambian. Sin parámetros, el listado sigue siendo compatible.

Recepción y pago son operaciones separadas. En el formulario se registra la entrega como pendiente o vencida; para una factura ya pagada se usa luego «Registrar pago». [InvoicePaymentDialog](../../../frontend/src/InvoicePaymentDialog.tsx) exige fecha de liquidación, importe completo de encabezado mostrado y confirmación de pago real ya efectuado. La referencia es opcional; no se inicia transferencia bancaria. [InvoicePaymentController](../../../src/main/java/com/barstock/api/InvoicePaymentController.java) recibe `POST /api/invoices/{id}/payment` con `paymentDate`, `expectedTotal`, `reference` y `confirmed:true`. [InvoiceSettlement](../../../src/main/java/com/barstock/service/InvoiceSettlement.java) bloquea la factura, valida el importe y fecha no futura (Dublín), guarda un pago único y cambia a PAID en la misma transacción; no llama a la recepción ni modifica saldo, coste, líneas o movimientos. Un reintento idéntico devuelve el mismo pago; uno contradictorio devuelve 409. No se admiten pagos parciales ni reversión automatizada.

La tabla `invoice_payments` conserva la fecha efectiva, fecha/hora de registro, identidad de sesión, referencia, importe de liquidación y estado de origen. El listado devuelve esos datos de auditoría con el encabezado sin cargar productos. Facturas que ya figuraban PAID sin registro conservan su estado y se muestran como «Sin registro de pago»; la compatibilidad del POST de recepción antiguo que acepta ese estado se mantiene, pero no se reconstruyen pagos ni fechas ficticias. La migración V4 es aditiva; Hibernate crea la tabla en los esquemas habitual y demo con el modo actual. El borrado demo elimina sus pagos antes de sus facturas.

```mermaid
flowchart LR
  A[Filtros y página] --> B[GET invoices/page]
  B --> C[(Facturas + pagos: proyección filtrada)]
  D[Confirmar pago efectuado] --> E[POST invoices/id/payment]
  E --> F[InvoiceSettlement: bloqueo y validación]
  F --> G[(invoice_payments: auditoría única)]
  F --> H[(supplier_invoices: PAID)]
```


## Pedidos de compra

Los [pedidos de compra](../pedidos/README.md) no crean facturas ni actualizan inventario; la recepción sigue registrándose por el flujo de facturas existente.


### Aislamiento multiempresa (modo migrado)
Las consultas y escrituras de este módulo pasan por el contexto autenticado y las políticas RLS de PostgreSQL, incluidas las relaciones y los datos de prueba. Los identificadores de otra empresa no dan acceso. Consulte [Multiempresa y migración](../multiempresa/README.md); la activación requiere ensayo y asignación explícita de los datos existentes.
