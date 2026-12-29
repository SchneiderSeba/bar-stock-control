# BarStock email-service

HTTP privado independiente, Node.js 22 sin dependencias externas. El backend es el único cliente autenticado. No tiene conexión a la base de datos ni dominio público. El proceso sigue vivo si Resend no está configurado. Ver [contrato y despliegue](../docs/modules/pedidos/README.md#microservicio-resend-aislado-deshabilitado-hasta-configurarlo).

`npm test`: pruebas con transporte de Resend simulado, sin ningún email real. `npm start`: usa PORT (8080 por defecto), MAIL_INTERNAL_TOKEN, MAIL_FROM, RESEND_API_KEY y MAIL_SEND_ENABLED (false por defecto). No se versionan valores de producción.
