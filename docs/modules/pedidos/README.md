# Pedidos a proveedores (Bar Management)

Ruta de administración `/purchase-orders`. Solo ADMIN puede listar, crear, descargar o enviar órdenes; el registro libre de cuentas no concede permiso de compra. En "Pedidos" se selecciona un proveedor, se buscan sus artículos por nombre/SKU y se indica cantidad y precio unitario acordado. Cada SKU del proveedor identifica una oferta, incluso si varias corresponden al mismo producto interno. El catálogo excluye artículos inactivos y conserva la compatibilidad con el proveedor/SKU legado solo si no existen referencias explícitas. El precio es obligatorio y manual: no se presume que el precio de venta o último coste correspondan a ese proveedor.

En el segundo paso se introduce fecha de entrega (hoy o posterior, zona Europe/Dublin), nombre de cliente/local, número de cliente opcional, dirección de entrega, email de respuesta, teléfono y comentario opcionales. No existen credenciales/datos de ningún negocio preconfigurados. El tercer paso guarda el pedido, muestra destinatario, asunto, HTML representado, tabla y total, y permite descargar ambos adjuntos generados exclusivamente a partir de ese pedido. Una confirmación separada hace explícito el envío real. Se pueden consultar los pedidos históricos por páginas.

## API y persistencia

- `GET /api/purchase-orders/settings`: fecha operativa y motivo de bloqueo de SMTP.
- `GET /api/purchase-orders/catalog/{supplierId}`: catálogo escalar de ofertas (producto, SKU, unidad y tamaño de barril) sin imágenes ni precio.
- `POST /api/purchase-orders`: crea un snapshot con UUID de intento y datos validados; la misma cuenta y payload recuperan el pedido original. Un UUID reutilizado con otro payload o cuenta da 409. Cantidades positivas, precisión/escala acotadas, unidades discretas enteras, importe redondeado por línea. Los SKU ajenos, inactivos y repetidos son rechazados.
- `GET /api/purchase-orders?page=0`, `GET /api/purchase-orders/{uuid}`: historial y detalle.
- `GET /api/purchase-orders/{uuid}/documents/pdf|csv`: descarga exactamente los bytes guardados (también en prueba), nunca recalcula un pedido con catálogo actual.
- `POST /api/purchase-orders/{uuid}/send`: confirmación y destinatario esperado. Una transacción bloquea la fila y registra SENDING antes de SMTP. Cualquier reintento devuelve el estado existente sin reenviar. SENT significa que el servidor SMTP aceptó el mensaje, no que llegó a la bandeja del proveedor. UNCERTAIN significa que el transporte falló y pudo haber aceptado el mensaje; tras caída del proceso puede quedar SENDING. Ambos casos requieren verificación con el proveedor, sin reintento automático. El estado registra actor y marcas de tiempo; no se borra ni resuelve automáticamente.

`PurchaseOrder` es independiente de los productos/proveedores mediante snapshot inmutable: nombre, referencia, destinatario, fecha, contacto, cantidades, precios, unidades, productos y total quedan registrados. Se guarda también HTML escapado, CSV UTF-8 (cabeceras compatibles con el ejemplo; se neutralizan fórmulas) y PDF con paginación. Los PDF admiten alfabeto latino; los caracteres incompatibles producen rechazo antes de guardar. La migración aditiva `V7__supplier_purchase_orders.sql` y mapeo JPA facilitan tanto PostgreSQL versionado como H2/Hibernate update. No cambia stock ni crea factura; la recepción seguirá el flujo existente de Facturas. El área demo utiliza su propia tabla, excluye todo envío y la elimina al limpiar los datos ficticios.

## SMTP (deshabilitado por defecto)

El servidor requiere configuración explícita, en variables de entorno secretas:

- `BARSTOCK_PO_MAIL_ENABLED=true` (por defecto false).
- `BARSTOCK_PO_SMTP_HOST`, `BARSTOCK_PO_SMTP_PORT` (587 por defecto).
- `BARSTOCK_PO_SMTP_USERNAME`, `BARSTOCK_PO_SMTP_PASSWORD`.
- `BARSTOCK_PO_MAIL_FROM`: dirección autorizada por el proveedor SMTP.

Se exige autenticación y STARTTLS con verificación de identidad TLS. Establecer primero las demás variables y activar el interruptor al final, solo cuando se haya probado con un buzón controlado. Nunca versionar contraseñas ni datos de pedidos. En aislamiento de datos demo el envío se bloquea incluso si las variables habilitan el servicio. No se habilita SMTP ni se despliega desde esta rama.

```mermaid
flowchart LR
  UI[Proveedor, artículos, cantidades/precios] --> API[Validación oferta y contacto]
  API --> DB[(Snapshot, documentos y estado DRAFT)]
  DB --> Review[Vista previa + descarga]
  Review --> Confirm[Confirmación explícita de ADMIN]
  Confirm --> Claim[Registro durable SENDING]
  Claim --> SMTP[SMTP autenticado STARTTLS]
  SMTP --> State[SENT o UNCERTAIN]
  DB -. sin alterar .-> Receiving[Facturas/recepción existente]
```

Código: [PurchaseOrders.tsx](../../../frontend/src/PurchaseOrders.tsx), [PurchaseOrders.java](../../../src/main/java/com/barstock/orders/PurchaseOrders.java), [PurchaseOrderController.java](../../../src/main/java/com/barstock/orders/PurchaseOrderController.java), [OrderDocuments.java](../../../src/main/java/com/barstock/orders/OrderDocuments.java), [OrderMail.java](../../../src/main/java/com/barstock/orders/OrderMail.java). No requiere SMTP real para ejecutar pruebas: las pruebas sustituyen el transporte por un doble de prueba.
