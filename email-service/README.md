# BarStock email-service

HTTP privado independiente, Node.js 22 sin dependencias externas. El backend es el único cliente autenticado. No tiene conexión a la base de datos ni dominio público. El proceso sigue vivo si Resend no está configurado. Ver [contrato y despliegue](../docs/modules/pedidos/README.md#microservicio-resend-aislado-deshabilitado-hasta-configurarlo).

`npm test`: pruebas con transporte de Resend simulado, sin ningún email real. `npm start`: usa PORT (8080 por defecto), MAIL_INTERNAL_TOKEN, MAIL_FROM, RESEND_API_KEY y MAIL_SEND_ENABLED (false por defecto). No se versionan valores de producción.

El contrato admite referencias nuevas `PO[0-9A-Z]{4}[0-9]{6}[A-Z]` y las históricas `BS-UUID`. La referencia persistida se mantiene en nombres de adjuntos y clave de idempotencia; no se transforma durante el envío.

### Multiempresa
El backend conserva el orden y destinatario dentro de su empresa y toma el contacto desde companies.reply_to; el servicio sigue siendo interno y compartido, y no resuelve datos de empresas por su cuenta. El modo soporte y demo no permiten enviar correos.
