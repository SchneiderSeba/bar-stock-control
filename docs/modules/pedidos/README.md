# Pedidos a proveedores (Bar Management)

Ruta de administración `/purchase-orders`. Solo ADMIN puede listar, crear, descargar o enviar órdenes; el registro libre de cuentas no concede permiso de compra. En "Pedidos" se selecciona un proveedor, se buscan sus artículos por nombre/SKU y se indican cantidades de varios productos en una misma orden (hasta 100 ofertas distintas). El resumen de artículos agregados conserva la selección al filtrar y permite quitar cada línea. Cada SKU del proveedor identifica una oferta, incluso si varias corresponden al mismo producto interno. El catálogo excluye artículos inactivos y conserva la compatibilidad con el proveedor/SKU legado solo si no existen referencias explícitas. **No se introducen precios ni importes para pedidos nuevos**: la compra no es una factura y no modifica stock.

En el segundo paso se selecciona un local registrado en [Localización](../localizaciones/README.md). Nombre y dirección se cargan automáticamente; el servidor deriva ambos de la entidad y no confía en datos de nombre/dirección enviados por el cliente. Se introduce fecha de entrega (hoy o posterior, zona Europe/Dublin), número de cliente, teléfono y comentario opcionales. Se usa el email del Bar Manager configurado en `BARSTOCK_PO_DEFAULT_REPLY_TO`; si falta se requiere un email válido para contacto, y demo no utiliza el email real. El tercer paso guarda el pedido, muestra destinatario, asunto, HTML representado con el nombre del local en cabecera verde y la frase "For any questions or issues, please contact the Bar Manager", tabla de cantidades y ambos adjuntos. Confirmación separada antes de enviar. Se pueden consultar los pedidos históricos por páginas, identificando el local.

El identificador de persistencia sigue siendo UUID para reintentos, detalle y descargas. La referencia nueva sigue `POI7LC000015U` como patrón (PO, código de local base 36 de cuatro caracteres, contador decimal de seis cifras y letra de control). El contador es por local y transaccional, no se obtiene del número de pedidos ni se reutiliza por carreras. El formato es propio de BarStock, no afirma replicar el algoritmo de otro software. Los pedidos históricos `BS-UUID` conservan su numeración, importes y documentos originales, y el servicio sigue admitiéndolos. La vista previa muestra precio/total solo cuando corresponden a un snapshot histórico. El CSV conserva las 15 columnas para integración con proveedores; `unit_price` y `total_price` quedan vacías en pedidos nuevos. El PDF nuevo tiene cuatro columnas y separadores con espacio entre filas.

## API y persistencia

- `GET /api/purchase-orders/settings`: fecha operativa y motivo de bloqueo del servicio de correo y email de respuesta predeterminado.
- `GET /api/purchase-orders/catalog/{supplierId}`: catálogo escalar de ofertas (producto, SKU, unidad y tamaño de barril) sin imágenes ni precio.
- `POST /api/purchase-orders`: crea un snapshot con UUID de intento, ID de local, referencia PO y datos validados; la misma cuenta y payload recuperan el pedido original. Un UUID reutilizado con otro payload o cuenta da 409. Cantidades positivas, precisión/escala acotadas, unidades discretas enteras, sin cálculo de importe. Los SKU ajenos, inactivos y repetidos son rechazados.
- `GET /api/purchase-orders?page=0`, `GET /api/purchase-orders/{uuid}`: historial y detalle.
- `GET /api/purchase-orders/{uuid}/documents/pdf|csv`: descarga exactamente los bytes guardados (también en prueba), nunca recalcula un pedido con catálogo actual.
- `POST /api/purchase-orders/{uuid}/send`: confirmación y destinatario esperado. Una transacción bloquea la fila y registra SENDING antes de contactar el microservicio de correo. Cualquier reintento devuelve el estado existente sin reenviar. SENT significa que Resend aceptó el mensaje, no que llegó a la bandeja del proveedor. UNCERTAIN significa que el transporte falló y pudo haber aceptado el mensaje; tras caída del proceso puede quedar SENDING. Ambos casos requieren verificación con el proveedor, sin reintento automático. El estado registra actor y marcas de tiempo; no se borra ni resuelve automáticamente.

`PurchaseOrder` es independiente de los productos/proveedores mediante snapshot inmutable: nombre, referencia, destinatario, fecha, contacto, cantidades, unidades, productos y localización quedan registrados (precios y total solo en históricos). Se guarda también HTML escapado, CSV UTF-8 (cabeceras compatibles con el ejemplo; se neutralizan fórmulas) y PDF con paginación. Los PDF admiten alfabeto latino; los caracteres incompatibles producen rechazo antes de guardar. La migración aditiva `V7__supplier_purchase_orders.sql` y mapeo JPA facilitan tanto PostgreSQL versionado como H2/Hibernate update. No cambia stock ni crea factura; la recepción seguirá el flujo existente de Facturas. El área demo utiliza su propia tabla, excluye todo envío y la elimina al limpiar los datos ficticios.

## Microservicio Resend (aislado, deshabilitado hasta configurarlo)

BarStock conserva el pedido, PDF y CSV. El servicio Node independiente no tiene acceso a PostgreSQL y no es una dependencia de arranque de la aplicación. Por HTTP interno cifrado por la red privada de Railway, el backend consulta `GET /status` (máximo 1,6 s) antes de reclamar un envío, y llama `POST /send` (máximo 12 s) después de confirmar el pedido y liberar la transacción. `GET /health` es la sonda de vida de Railway; responde aunque Resend no esté configurado. No se publica un dominio HTTP para el servicio. Nunca registra datos de pedidos, adjuntos, credenciales ni respuestas detalladas de Resend.

El servicio devuelve `code`, `attempted` y, al aceptar, la referencia de Resend. Si está caído antes de enviar, el backend devuelve 503 y conserva DRAFT. Un rechazo explícito antes de contactar Resend devuelve DRAFT con un código de error persistido, reutilizando la misma orden. Un fallo ambiguo después de reclamar el envío termina en UNCERTAIN; no reenvía automáticamente, aunque se recupere el servicio. SENT significa aceptación por la API, no entrega. El proceso de correo limita a cuatro solicitudes simultáneas, valida la referencia, las direcciones y los adjuntos, y usa `Idempotency-Key: barstock-order/<referencia>`. Resend puede rechazar peticiones por cuota, configuración o dominio; los errores no afectan a inventario, facturas, otros módulos ni la descarga de archivos. V8 añade un código de error por pedido; V9 añade el registro de locales, sin reescribir snapshots. El demo nunca envía.

### Railway
- Backend: `BARSTOCK_PO_MAIL_URL=http://email-service.railway.internal:8080`, `BARSTOCK_PO_MAIL_TOKEN`, `BARSTOCK_PO_MAIL_ENABLED=true` y opcional `BARSTOCK_PO_DEFAULT_REPLY_TO`. El valor de reply-to es una sugerencia editable y cada orden guarda su contacto.
- Servicio `email-service` (directorio `/email-service`, Dockerfile propio, puerto 8080, healthcheck `/health`): `MAIL_INTERNAL_TOKEN` (mismo secreto que el backend), `MAIL_SEND_ENABLED=false`, `RESEND_API_KEY` (solo permisos de envío, dominio restringido) y `MAIL_FROM` (una dirección de dominio verificado).
- Configurar dominio y remitente en Resend, probar con una bandeja controlada y activar `MAIL_SEND_ENABLED=true` únicamente cuando se autorice. No guardar secretos en Git. La clave de Resend solo existe en el microservicio.
- Las comprobaciones del servicio de correo se realizan al abrir Pedidos, consultar una orden y enviar; la fecha operativa se consulta por separado. No hay ping continuo a Resend. La sonda de estado distingue servicio vivo sin configuración de servicio inaccesible. Una caída total no puede emitir su propio aviso: el backend detecta el timeout.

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


### Aislamiento multiempresa (modo migrado)
Las consultas y escrituras de este módulo pasan por el contexto autenticado y las políticas RLS de PostgreSQL, incluidas las relaciones y los datos de prueba. Los identificadores de otra empresa no dan acceso. Consulte [Multiempresa y migración](../multiempresa/README.md); la activación requiere ensayo y asignación explícita de los datos existentes.
### Borradores vencidos y nueva fecha

`GET /api/purchase-orders/business-date` (solo ADMIN, sin caché) devuelve la fecha vigente de Dublín y el tiempo hasta su próxima medianoche, calculados con el mismo reloj del backend. La interfaz la revalida al abrir, recuperar foco/visibilidad y al vencer el plazo (máximo 60 s de validez), sin usar la zona del navegador ni consultar Resend para conocer la fecha. Una fecha desconocida impide crear/enviar; una fecha de entrega anterior a hoy se muestra como **Vencido · no enviado** en historial y vista previa del borrador. El servidor mantiene su validación de fecha tanto antes de consultar el correo como bajo bloqueo antes del intento de envío, para cubrir carreras de medianoche.

Desde un DRAFT vencido, **Duplicar y cambiar fecha** vuelve al formulario de proveedor/artículos. Se consultan los proveedores, locales y catálogo actuales. Solo se recuperan cantidades de ofertas que conservan producto, SKU y unidad/capacidad exacta; las líneas no copiadas requieren revisión explícita y pueden seleccionarse alternativas. El local registrado se recupera si sigue disponible. El administrador revisa los datos actuales, elige una fecha vigente explícitamente y obtiene una nueva vista previa con un UUID y referencia distintos. El pedido anterior, su PDF/CSV y estado DRAFT permanecen íntegros; esto no envía correo, no modifica stock ni reabre SENT, SENDING o UNCERTAIN. El envío del nuevo borrador requiere la confirmación habitual de destinatario y adjuntos. No hay migración de base de datos. Pruebas: cruce de medianoche, DST Dublin, revalidación de cantidades/unidad y preservación de documentos.

### Borradores con destino desactualizado

El detalle de un pedido DRAFT devuelve `destinationChangedReason` (nulo si coincide) y se consulta sin caché. Java compara el email actual del proveedor registrado y el nombre/dirección del local contra el snapshot. Proveedores inexistentes o sin email válido, locales inexistentes o pedidos legados sin local registrado verificable se bloquean igualmente. El POST de envío repite la verificación antes de consultar el servicio de correo y, nuevamente, dentro de la transacción bajo los bloqueos del pedido, proveedor y local **antes de reservar SENDING**. Si no coincide responde 409 sin llamar al envío SMTP/Resend ni alterar el snapshot. No se mantienen locks al contactar el servicio remoto: el claim durable fija el destino autorizado en ese instante. No se vuelven a verificar pedidos ya reclamados (SENDING/SENT/UNCERTAIN), ni se reenvían.

La UI muestra el motivo, retira la confirmación y deshabilita el envío. Si falla el POST, recupera el detalle vigente; si no puede hacerlo, exige actualizar estado manualmente antes de volver a enviar. **Duplicar y revisar destino** abre el mismo flujo seguro de copia que los borradores vencidos: conserva el histórico original, recarga proveedores/locales/catálogo actuales y requiere fecha, revisión y confirmación de los documentos nuevos. Solo DRAFT puede duplicarse por este motivo. No hay migración ni cambios en productos/stock; las rutas conservan el aislamiento multiempresa existente.

### Seguimiento de entrega Resend (consulta, no reenvío)

El envío aceptado conserva el UUID devuelto por Resend en `purchase_orders.provider_message_id` (único); aceptación y entrega son estados distintos. El historial y la vista de pedido muestran aceptación, entrega, rebote, demora, fallo, supresión, queja, actividad sin entrega verificada o resultado desconocido. Las consultas fallidas conservan el último resultado confirmado. Un correo aceptado no implica que el proveedor leyera el pedido.

Desde el pedido, un administrador de su empresa puede consultar la entrega con `POST /api/purchase-orders/{id}/delivery-status`, sin editar la orden ni enviar correo. Demo y Master no consultan Resend. Cada orden admite una consulta por minuto; el microservicio también limita concurrencia y frecuencia. Para pedidos históricos sin UUID o envíos inciertos, buscar manualmente en Resend la referencia exacta (asunto con número de pedido y destinatario). Introducir su UUID en la vista: el servicio confirma UUID, destinatario único y asunto del snapshot inmutable antes de guardar la asociación, fecha y actor. No se inventan referencias anteriores ni se reenvían órdenes inciertas. Si no se encuentra el mensaje, verificar con el proveedor antes de crear cualquier nuevo pedido; un fallo de consulta no prueba que no hubo envío. Los estados de actividad/indefinidos no sustituyen un resultado terminal ya observado.

**Rollout:** ejecutar como propietario, tras verificar backup y restauración en staging, `psql -f database/multi-tenant/purchase-order-delivery.sql` antes de desplegar backend (migración aditiva V12 en `public` y `barstock_demo`, sin permisos DDL al runtime). Mantener aislado el servicio de correo. Configurar opcionalmente `RESEND_STATUS_API_KEY` solo en dicho servicio; la consulta requiere permiso Full access de Resend (no elevar ni reemplazar la clave de envío). Revisar si la exposición de ese permiso es aceptable antes de activarlo. Sin clave, el envío sigue funcionando y el estado de consulta avisa que no está configurado. No almacenar la clave en frontend, backend, logs o repo. Ver `email-service/README.md`.

### Telemetría de pedidos (opcional, MyAdmin Cloud)
Cuando el operador habilita la lectura protegida de telemetría (ver [Plataforma](../plataforma/README.md)),
`PurchaseOrders.java` incrementa contadores en memoria únicamente después de
transiciones confirmadas por la transacción: `orders_created` (nuevo pedido, no
reintento idempotente), `orders_sent` (aceptación confirmada o reconciliada, no
entrega), `orders_failed` (intento de envío rechazado o incierto persistido, no
validación previa), `orders_delivered` (transición observada a entregado durante
una consulta de estado). Son transiciones, no conteo histórico de pedidos únicos;
se excluyen pedidos de prueba, y no se ejecutan consultas adicionales ni envíos.
`OrderMail.java` deja evidencia reciente de disponibilidad del servicio de correo
en sus consultas existentes. El colector recibe únicamente agregados acumulados;
no recibe referencias, destinatarios, documentos, ni datos de ninguna empresa.
No cambia la interfaz de pedidos ni las reglas de envío o BD.

El mismo microservicio admite opcionalmente informes diarios a través de una ruta y bandera separadas (ver [Managers Notes](../managers-notes/README.md#pdf-diario-y-envío-manual-mediante-correo-privado)). Los estados de preparación y los destinatarios de reportes no alteran pedidos ni el estado de su ruta de disponibilidad.
