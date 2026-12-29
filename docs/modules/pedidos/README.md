# Pedidos a proveedores (Bar Management)

Ruta de administración `/purchase-orders`. Solo ADMIN puede listar, crear, descargar o enviar órdenes; el registro libre de cuentas no concede permiso de compra. En "Pedidos" se selecciona un proveedor, se buscan sus artículos por nombre/SKU y se indica cantidad y precio unitario acordado. Cada SKU del proveedor identifica una oferta, incluso si varias corresponden al mismo producto interno. El catálogo excluye artículos inactivos y conserva la compatibilidad con el proveedor/SKU legado solo si no existen referencias explícitas. El precio es obligatorio y manual: no se presume que el precio de venta o último coste correspondan a ese proveedor.

En el segundo paso se introduce fecha de entrega (hoy o posterior, zona Europe/Dublin), nombre de cliente/local, número de cliente opcional, dirección de entrega, email de respuesta, teléfono y comentario opcionales. No existen credenciales/datos de ningún negocio preconfigurados. El tercer paso guarda el pedido, muestra destinatario, asunto, HTML representado, tabla y total, y permite descargar ambos adjuntos generados exclusivamente a partir de ese pedido. Una confirmación separada hace explícito el envío real. Se pueden consultar los pedidos históricos por páginas.

## API y persistencia

- `GET /api/purchase-orders/settings`: fecha operativa y motivo de bloqueo del servicio de correo y email de respuesta predeterminado.
- `GET /api/purchase-orders/catalog/{supplierId}`: catálogo escalar de ofertas (producto, SKU, unidad y tamaño de barril) sin imágenes ni precio.
- `POST /api/purchase-orders`: crea un snapshot con UUID de intento y datos validados; la misma cuenta y payload recuperan el pedido original. Un UUID reutilizado con otro payload o cuenta da 409. Cantidades positivas, precisión/escala acotadas, unidades discretas enteras, importe redondeado por línea. Los SKU ajenos, inactivos y repetidos son rechazados.
- `GET /api/purchase-orders?page=0`, `GET /api/purchase-orders/{uuid}`: historial y detalle.
- `GET /api/purchase-orders/{uuid}/documents/pdf|csv`: descarga exactamente los bytes guardados (también en prueba), nunca recalcula un pedido con catálogo actual.
- `POST /api/purchase-orders/{uuid}/send`: confirmación y destinatario esperado. Una transacción bloquea la fila y registra SENDING antes de contactar el microservicio de correo. Cualquier reintento devuelve el estado existente sin reenviar. SENT significa que Resend aceptó el mensaje, no que llegó a la bandeja del proveedor. UNCERTAIN significa que el transporte falló y pudo haber aceptado el mensaje; tras caída del proceso puede quedar SENDING. Ambos casos requieren verificación con el proveedor, sin reintento automático. El estado registra actor y marcas de tiempo; no se borra ni resuelve automáticamente.

`PurchaseOrder` es independiente de los productos/proveedores mediante snapshot inmutable: nombre, referencia, destinatario, fecha, contacto, cantidades, precios, unidades, productos y total quedan registrados. Se guarda también HTML escapado, CSV UTF-8 (cabeceras compatibles con el ejemplo; se neutralizan fórmulas) y PDF con paginación. Los PDF admiten alfabeto latino; los caracteres incompatibles producen rechazo antes de guardar. La migración aditiva `V7__supplier_purchase_orders.sql` y mapeo JPA facilitan tanto PostgreSQL versionado como H2/Hibernate update. No cambia stock ni crea factura; la recepción seguirá el flujo existente de Facturas. El área demo utiliza su propia tabla, excluye todo envío y la elimina al limpiar los datos ficticios.

## Microservicio Resend (aislado, deshabilitado hasta configurarlo)

BarStock conserva el pedido, PDF y CSV. El servicio Node independiente no tiene acceso a PostgreSQL y no es una dependencia de arranque de la aplicación. Por HTTP interno cifrado por la red privada de Railway, el backend consulta `GET /status` (máximo 1,6 s) antes de reclamar un envío, y llama `POST /send` (máximo 12 s) después de confirmar el pedido y liberar la transacción. `GET /health` es la sonda de vida de Railway; responde aunque Resend no esté configurado. No se publica un dominio HTTP para el servicio. Nunca registra datos de pedidos, adjuntos, credenciales ni respuestas detalladas de Resend.

El servicio devuelve `code`, `attempted` y, al aceptar, la referencia de Resend. Si está caído antes de enviar, el backend devuelve 503 y conserva DRAFT. Un rechazo explícito antes de contactar Resend devuelve DRAFT con un código de error persistido, reutilizando la misma orden. Un fallo ambiguo después de reclamar el envío termina en UNCERTAIN; no reenvía automáticamente, aunque se recupere el servicio. SENT significa aceptación por la API, no entrega. El proceso de correo limita a cuatro solicitudes simultáneas, valida la referencia, las direcciones y los adjuntos, y usa `Idempotency-Key: barstock-order/<referencia>`. Resend puede rechazar peticiones por cuota, configuración o dominio; los errores no afectan a inventario, facturas, otros módulos ni la descarga de archivos. V8 añade únicamente un código de error por pedido. El demo nunca envía.

### Railway
- Backend: `BARSTOCK_PO_MAIL_URL=http://email-service.railway.internal:8080`, `BARSTOCK_PO_MAIL_TOKEN`, `BARSTOCK_PO_MAIL_ENABLED=true` y opcional `BARSTOCK_PO_DEFAULT_REPLY_TO`. El valor de reply-to es una sugerencia editable y cada orden guarda su contacto.
- Servicio `email-service` (directorio `/email-service`, Dockerfile propio, puerto 8080, healthcheck `/health`): `MAIL_INTERNAL_TOKEN` (mismo secreto que el backend), `MAIL_SEND_ENABLED=false`, `RESEND_API_KEY` (solo permisos de envío, dominio restringido) y `MAIL_FROM` (una dirección de dominio verificado).
- Configurar dominio y remitente en Resend, probar con una bandeja controlada y activar `MAIL_SEND_ENABLED=true` únicamente cuando se autorice. No guardar secretos en Git. La clave de Resend solo existe en el microservicio.
- Las comprobaciones de estado se realizan al abrir Pedidos, consultar una orden y enviar; no es necesario un proceso de ping continuo. La sonda de estado distingue servicio vivo sin configuración de servicio inaccesible. Una caída total no puede emitir su propio aviso: el backend detecta el timeout.

```mermaid
flowchart LR
  UI[Pedido y confirmación ADMIN] --> API[Backend Java]
  API --> DB[(Pedido y documentos durables)]
  API -->|status / send; timeout| Email[Servicio Node privado]
  Email -->|HTTPS e idempotencia| Resend
  Email -->|Resultado explícito| API
  API -->|Estado y motivo| UI
```

Código: [PurchaseOrders.tsx](../../../frontend/src/PurchaseOrders.tsx), [PurchaseOrders.java](../../../src/main/java/com/barstock/orders/PurchaseOrders.java), [OrderMail.java](../../../src/main/java/com/barstock/orders/OrderMail.java), [email-service](../../../email-service/README.md). Pruebas Java/H2/PostgreSQL y Node con proveedor ficticio.
