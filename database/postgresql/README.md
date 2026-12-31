# Evolución del esquema PostgreSQL

El perfil `postgres` usa el esquema habitual `public` y la zona de datos de prueba `barstock_demo`. Los scripts históricos de MySQL en `database/` no son migraciones de PostgreSQL.

`BARSTOCK_VERSIONED_SCHEMA` queda desactivada por defecto. En ese modo se conserva el arranque compatible con Hibernate. El modo versionado usa Flyway en ambos esquemas y configura Hibernate para **validar**, no modificar: aplica V1 a esquemas nuevos, identifica un esquema anterior compatible para empezar en V2 y se detiene si detecta un esquema parcial. Validar las columnas y restricciones contra una copia sigue siendo necesario antes de habilitarlo en producción. La demo tiene su propio historial y migra cuando se abre por primera vez.

- **V1:** estructura PostgreSQL de referencia anterior al apartado 5.
- **V2:** unidades y saldos de apertura opcionales, fila de coordinación de períodos de propinas e índices de consulta. Los históricos sin evidencia conservan sus campos nuevos nulos.
- **V3:** copia única e inequívoca de códigos proveedor/SKU y FK para nuevas referencias de recetas. Si quedan referencias históricas huérfanas, la FK queda pendiente de validación completa; no se borran ni reescriben ventas ni las recetas históricas.

- **V4:** tabla aditiva de auditoría de liquidaciones de factura, una por factura. Sin retroactividad, no cambia importes ni stock ni inventa registros de pagos históricos. Con modo versionado desactivado se crea mediante el modelo JPA en cada esquema; no activar Flyway hasta repetir el ensayo de compatibilidad sobre copia.

## Preparación y activación en Railway

1. Revisar una copia restaurada y anonimizada, aislada de la app pública, con [inventario de esquema](schema_inventory.sql) y [auditoría de referencias](audit_supplier_recipe_references.sql). Comparar las claves y unicidades, escalas, nulabilidad e índices con V1 y el modelo JPA. No adjuntar copias ni credenciales al repositorio.
2. Ensayar el ciclo de respaldo y restauración en una base desechable. Usar `pg_dump -Fc -f barstock.dump` y `pg_restore --no-owner --exit-on-error -d barstock_ensayo barstock.dump` con las conexiones de origen y destino configuradas por separado. La segunda base tiene que estar vacía; la copia puede contener información privada.
3. Probar también en una base PostgreSQL vacía. Iniciar con `SPRING_PROFILES_ACTIVE=postgres` y `BARSTOCK_VERSIONED_SCHEMA=true`. Verificar `/api/health`, abrir Datos de prueba, generar y borrar ejemplos en el ensayo, y comprobar que el catálogo habitual no cambia. Revisar `flyway_schema_history` en ambos esquemas. Reiniciar y comprobar que no se repiten migraciones ni cambian los registros históricos.
4. Ejecutar [los planes de consulta](index_plans.sql) antes y después, con `ANALYZE`, fechas representativas y el mismo volumen. Comparar planes y buffers, y el costo de inserciones en la copia, no en la base activa.
5. Con el ensayo aprobado, tomar un nuevo respaldo antes del cambio real y programar la ventana. Habilitar la variable en el servicio de aplicación, no en la base. Validar arranque y ambos espacios. Si no arranca, detener la activación y revisar la causa antes de reintentar; quitar la variable no deshace migraciones aplicadas. No restaurar un respaldo sobre producción sin evaluar las escrituras posteriores.

Mantener **una réplica de la aplicación** durante el piloto. PostgreSQL coordina la generación y limpieza de la demo entre procesos, pero eso no comparte las sesiones de aplicación entre réplicas.

## Ensayo local de referencia

Se restauró un volcado sintético de PostgreSQL 17 con ambos esquemas (por esquema: 100 productos, 50.000 movimientos, 20.000 facturas, 20.000 reportes y 25.000 turnos). Se comprobó el historial V1–V3 tras dos arranques y que se conservaran los saldos anteriores, las unidades desconocidas, un reparto pagado y una referencia histórica huérfana.

| Consulta | Antes | Con índices de V2 |
| --- | ---: | ---: |
| 50 movimientos recientes de un producto | 3,03 ms | 0,09 ms |
| Turnos en un rango de 11 días | 2,34 ms | 0,40 ms |
| 25 facturas recientes | 2,21 ms | 0,04 ms |
| Reportes aplicados que cubren el rango | 3,57 ms | 0,03 ms |

En el mismo entorno, la mediana de cinco inserciones de 1.000 movimientos (con rollback, sin medir el commit) pasó de 9,92 a 13,36 ms. Son mediciones locales, no resultados de Railway: repetir con datos representativos antes de elegir los índices para producción.

**V13 (Managers Notes):** tabla aditiva de informes diarios. En trabajo legado versionado Flyway la crea en ambos esquemas; en una base multiempresa ya migrada se debe usar el script administrativo `database/multi-tenant/managers-notes.sql` con `runtime_role` explícito, tras ensayar respaldo/restauración y antes de desplegar el nuevo backend. El script instala y valida RLS forzada, restricciones de localización y los permisos limitados del runtime tanto en `public` como en `barstock_demo`. No migra datos históricos del Excel. Véase [Managers Notes](../../docs/modules/managers-notes/README.md).


**V14 (Managers Notes Toast):** tablas aditivas de configuración cifrada, ventas diarias, recibos de checks y confirmaciones auditadas de ausencia de pedidos. Mantiene configuración global y por local desactivada inicialmente; no modifica ni importa las ventas históricas. En una base multiempresa ya migrada (tras V13) ejecutar el script administrativo `database/multi-tenant/managers-notes-toast.sql` con `runtime_role` explícito, tras ensayar respaldo/restauración y antes de desplegar el nuevo backend. El script instala o valida RLS forzada, restricciones de localización, unicidad por empresa y permisos del runtime en ambos esquemas; el ciphertext no se copia a auditoría. Véase [Managers Notes](../../docs/modules/managers-notes/README.md).
**V15 (Managers Notes PDF/correo):** tres tablas aditivas para destinatarios por local, PDF exacto por informe y registro durable por destinatario. En una base multiempresa ya migrada (tras V13/V14), aplicar como propietario `database/multi-tenant/managers-notes-mail.sql` con `runtime_role` explícito, tras ensayar respaldo/restauración, antes del backend. Instala/valida RLS forzada, claves compuestas y permisos en ambos esquemas. No programa emails ni modifica históricos.
