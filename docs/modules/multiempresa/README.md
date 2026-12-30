# Multiempresa · rollout controlado

**No activar en producción hasta aprobar el ensayo de aislamiento y la titularidad de los datos.** Esta rama conserva el modo anterior únicamente para permitir pruebas de regresión; BARSTOCK_MULTI_TENANT=true exige PostgreSQL migrado, políticas RLS y credenciales runtime restringidas. La aplicación rechaza iniciar en modo legado si encuentra public.companies.

## Identidad y acceso

- public.companies: nombre, estado activo y email de contacto. app_users.company_id vincula la cuenta a una empresa; MASTER no pertenece a ninguna. El email sigue siendo globalmente único.
- MASTER crea empresas y administrador inicial, suspende/reactiva y abre soporte seleccionando explícitamente una empresa y un motivo. La selección queda fija para cada documento/pestaña; no se confía en un campo de empresa enviado por un usuario normal. En soporte se bloquea el envío real de pedidos.
- COMPANY_ADMIN gestiona cuentas y configuración de su empresa; USER no puede administrar empresas ni cuentas. El registro público se deshabilita en modo multiempresa. Las cuentas nuevas tienen contraseña temporal que exige cambio antes de acceder al negocio.
- TenantFilter vuelve a leer la identidad antes de cada API, verifica empresa y rol. TenantDatabase fija el contexto en **cada** préstamo de conexión y limpia al devolver al pool. La ausencia de contexto no permite leer ni escribir tablas de negocio. El filtro y RLS se aplican también a imágenes, documentos, históricos, agregados y SQL nativo. No es un filtro visual.
- PostgreSQL añade company_id obligatorio con default contextual y políticas FOR ALL (USING + WITH CHECK) en los 20 tipos de datos operativos; relaciones compuestas impiden FKs entre empresas. PK global; claves naturales únicas por compañía. El bloqueo singleton de períodos es infraestructura global (sin información de negocio).
- Datos ficticios: esquema barstock_demo separado + RLS por empresa, no envíos de correo. La limpieza sólo elimina filas del tenant seleccionado.
- Auditoría: tabla central company_audit; registra acciones de soporte y control de empresas, cambios de negocio realizados por master con valores anterior/nuevo (sin binarios/documentos generados ni contraseñas). Acceso de auditoría reservado al dueño de la BD. Configurar MFA para master antes de habilitar uso comercial; no se incorpora un proveedor MFA en este cambio.

## Ensayo y migración
1. Detener backend/escrituras y respaldar base de datos incluyendo ambos esquemas. Verificar restauración a una base separada con acceso restringido. No utilizar base real en CI.
2. Inventariar titularidad de cuentas, ubicaciones, histórico, adjuntos, relaciones y demo. **El script suministrado acepta únicamente el caso expresamente confirmado de que todos los datos existentes son de una sola empresa.** Si hay múltiples propietarios o incertidumbre, preparar una asignación por fila y revisar relaciones; no ejecutar este script sobre producción.
3. Preparar ambos esquemas completos V1–V10 (incluidas las migraciones que antes hubiera creado Hibernate); revisar referencias antiguas huérfanas. Crear un rol login runtime dedicado sin SUPERUSER/BYPASSRLS/CREATE/CREATEROLE ni pertenencia al propietario. No compartir contraseña con rol de migración.
4. En la copia: psql -v ownership_confirmed=YES_ALL_ROWS_ONE_COMPANY -v legacy_company_name='Empresa aprobada' -v legacy_reply_to='manager@example.invalid' -v runtime_role=barstock_runtime -f database/multi-tenant/migrate.sql. Fallo revierte toda la transacción. No asigna automáticamente un correo de master ni borra registros.
5. Provisionar master con provision-master.sql, variables master_email y master_bcrypt (hash BCrypt generado offline). Usar contraseña única, no colocarla ni hash real en Git. Cambiar al primer acceso. Verificar login y rotación de credenciales.
6. Arrancar con credenciales runtime, BARSTOCK_MULTI_TENANT=true, BARSTOCK_VERSIONED_SCHEMA=false. La aplicación valida esquema Hibernate y políticas/privilegios; desactivar bootstrap de admin y demo de producción.
7. Validar dos empresas: cuentas, SKU iguales, CRUD, referencias cruzadas, documentos, reportes, demo, correo, aislamiento de pool y soporte. Contrastar totales, cantidades y archivos del histórico restaurado. Confirmar autorización de migración real y ventana de mantenimiento. No habilitar segunda empresa hasta aprobación final. Tras crear nuevas empresas **no volver al backend anterior**; rollback sólo a una versión compatible o restauración coordinada que preserve escrituras.

## Archivos
tenant/ (servicio, controlador, filtro, contexto y conexión), WorkspaceDataSource, AuthController, SecurityConfig, Companies.tsx, companyScope.ts, Auth.tsx, database/multi-tenant/. Flujo: sesión -> filtro de identidad -> contexto de empresa -> conexión runtime -> RLS -> respuesta. La API sólo usa parámetros de selección en modo MASTER con motivo explícito.
