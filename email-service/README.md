# BarStock email-service

HTTP privado independiente, Node.js 22 sin dependencias externas. El backend es el único cliente autenticado. No tiene conexión a la base de datos ni dominio público. El proceso sigue vivo si Resend no está configurado. Ver [contrato y despliegue](../docs/modules/pedidos/README.md#microservicio-resend-aislado-deshabilitado-hasta-configurarlo).

`npm test`: pruebas con transporte de Resend simulado, sin ningún email real. `npm start`: usa PORT (8080 por defecto), MAIL_INTERNAL_TOKEN, MAIL_FROM, RESEND_API_KEY y MAIL_SEND_ENABLED (false por defecto). No se versionan valores de producción.

El contrato admite referencias nuevas `PO[0-9A-Z]{4}[0-9]{6}[A-Z]` y las históricas `BS-UUID`. La referencia persistida se mantiene en nombres de adjuntos y clave de idempotencia; no se transforma durante el envío.

### Multiempresa
El backend conserva el orden y destinatario dentro de su empresa y toma el contacto desde companies.reply_to; el servicio sigue siendo interno y compartido, y no resuelve datos de empresas por su cuenta. El modo soporte y demo no permiten enviar correos.

### Consulta privada de estado (opcional)

`POST /delivery-status` exige el mismo Bearer interno y recibe exclusivamente UUID de Resend, destinatario y asunto. No acepta una URL ni devuelve cuerpo del mensaje; consulta HTTPS GET fijo a Resend, verifica los tres campos y devuelve un estado normalizado. Límites: una consulta por segundo global por instancia, cuatro solicitudes simultáneas compartidas y timeout de 8 segundos; backend limita por pedido a una consulta/minuto. No se reintenta un envío desde este endpoint, incluso si hay un rebote. Funciona independientemente de `MAIL_SEND_ENABLED`.

La API de consulta de Resend requiere una clave con Full access (https://resend.com/docs/dashboard/api-keys/permissions); la clave opcional dedicada `RESEND_STATUS_API_KEY` debe estar **solo** en el microservicio privado, no en el backend ni en el navegador (la clave actual de envío se conserva). Si el alcance adicional no es aceptable, dejarla sin configurar y reconciliar manualmente desde el dashboard. No se crea ninguna clave ni se activa automáticamente. Usar únicamente UUID de la orden y verificar coincidencia de asunto/destinatario; no volcar datos de Resend a logs. Una consulta no comprueba lectura humana y jamás autoriza reenvío automático.

## Lectura MyAdmin Cloud (opcional)
`GET /internal/telemetry` se habilita con `MYADMIN_TELEMETRY_ENABLED=true`
y un `MYADMIN_TELEMETRY_READ_TOKEN` aleatorio propio del servicio (32–256
caracteres, distinto de MAIL_INTERNAL_TOKEN). No habilita el envío de correo.
Validación de token exclusivamente por Bearer y comparación constante de hashes;
404 por defecto, 401 sin token, JSON 200 no-store con token válido. No necesita
ninguna clave de Resend nueva ni envía tráfico a MyAdmin. Usar HTTPS en ingreso
autorizado y permitir la consulta solo al colector. El backend del producto
mantiene su flujo habitual independientemente de MyAdmin.

La métrica `email_accepted` cuenta respuestas del proveedor con referencia válida;
`email_failed` cuenta intentos reales rechazados o ambiguos, no errores de
validación/auth antes del envío. No equivalen a correos únicos ni entregados;
la misma operación puede intentarse de nuevo según el flujo existente.
`resend` refleja el último resultado operativo reciente, unknown sin evidencia;
el servicio no realiza solicitudes de prueba. No se exportan identificadores de
correo, destinatarios, asuntos, cuerpo o documentos. Conservación de contadores
en memoria desde el inicio del proceso, nunca reset al consultar; ventana
de latencia configurable en `MYADMIN_TELEMETRY_LATENCY_WINDOW_SECONDS`.
Ver [contrato y variables](../docs/modules/plataforma/README.md).
Pruebas: `npm test` con receptor local y proveedores sintéticos.

## Managers Notes (opcional, separado de pedidos)

El backend genera y conserva el PDF final por local/jornada. Además de `MAIL_SEND_ENABLED=true` (interruptor global), el servicio exige `MAIL_MANAGERS_REPORT_ENABLED=true` para aceptar `GET /report-status` y `POST /send-managers-report`. El valor predeterminado es false; activar pedidos no activa reportes.

La ruta acepta únicamente la referencia UUID de entrega, un destinatario registrado por el backend, el nombre del local, la fecha ISO real y un único PDF válido y acotado. El servicio genera remitente, asunto con UUID, texto inglés, HTML escapado y nombre del adjunto; no utiliza opciones arbitrarias del cliente. Usa `Idempotency-Key: barstock-managers-report/<uuid>`, el mismo límite de concurrencia y timeout que pedidos, y devuelve exclusivamente resultado normalizado y UUID de Resend (sin contenido privado). El backend dispone de interruptor separado `BARSTOCK_MANAGERS_MAIL_ENABLED` y registra el claim antes de contactar este endpoint. Ante una confirmación ambigua no reintenta. `POST /delivery-status` permite consultar una entrega conocida con destinatario/asunto exactos, nunca reenviar.

Los estados y métricas siguen distinguiendo aceptación del proveedor y entrega; no hay destinatarios hardcodeados ni nuevos secretos ni correos reales en pruebas. Ver [módulo Managers Notes](../docs/modules/managers-notes/README.md).

### Managers Notes dashboard v3

The private authenticated `GET /report-status` advertises `reportTemplate:3`. New report claims use `POST /send-managers-report-v3` with the same delivery reference, recipient, location, ISO date, PDF and an additional bounded data-only `report` projection: final statuses, sales metrics and signed deltas, diagnostics, three operation sections with author/timestamp snapshots, and closing tasks. The service validates the contract, escapes all dynamic content and renders an email-safe table layout with inline styles and a separate plain-text report. It never uses client-supplied HTML or external assets and does not store or log report content. The recipient, subject, sender, attachment filename and Resend idempotency key retain the existing definitions. Claims archived with v1/v2 use the original `/send-managers-report` route and original minimal body. Deploy this service before the new backend; otherwise new-format sends remain blocked until the status capability is available. Tests use synthetic data and fake provider responses only.
