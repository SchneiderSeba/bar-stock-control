# Datos de prueba

## Uso

Disponible solo para administradores en **Datos de prueba**, desde Bar o General Management.
1. **Generar datos de prueba** crea un juego ficticio. Repetir la acción no duplica el juego.
2. **Entrar al área de prueba** abre los mismos módulos en esa pestaña con un aviso permanente. Las operaciones de negocio funcionan normalmente, pero solo sobre el espacio de prueba. Podés volver a los datos reales desde el aviso, sin eliminar los ejemplos.
3. **Borrar todos los datos de prueba** pide confirmación y limpia todo lo que esté en ese espacio, incluidos los cambios y registros agregados allí manualmente. No borra registros de la base habitual ni registros históricos cuyo origen no se conoce.

Incluye catálogo, proveedores, facturas, movimientos de inventario, recetas, ventas con CSV descargable, empleados, turnos, objetivos, reparto de propinas y una cuenta ficticia sin acceso. Los dashboards se calculan con ejemplos cercanos a la fecha local de Dublín. No se crean cuentas de acceso ni se envían mensajes ni pagos.

## Archivos, API y persistencia

- [TestData.tsx](../../../frontend/src/TestData.tsx) muestra estado, acciones y confirmación; [testWorkspace.ts](../../../frontend/src/testWorkspace.ts) guarda el espacio en la pestaña y fuerza una navegación completa para descartar formularios y datos de la otra área.
- [api.ts](../../../frontend/src/api.ts) marca las llamadas de negocio de prueba con `X-BarStock-Workspace: demo`. Los enlaces directos de imágenes y reportes usan `barstockDemo=1`. Autenticación y cuenta usan siempre el esquema habitual.
- [DemoWorkspaceFilter](../../../src/main/java/com/barstock/demo/DemoWorkspaceFilter.java) se ejecuta después de autorización y CSRF. Solo admite rutas de negocio conocidas y administradores.
- [DemoDataController](../../../src/main/java/com/barstock/demo/DemoDataController.java): `GET` consulta si se generó el juego; `POST` genera; `DELETE` vacía. Los tres usan `/api/admin/test-data`. Generación y borrado son transaccionales.
- [WorkspaceDataSource](../../../src/main/java/com/barstock/demo/WorkspaceDataSource.java) usa un pool separado para el esquema reservado `barstock_demo`. El esquema se inicializa al abrir esta sección, no al arrancar. Si no puede abrirse, nunca se redirige al esquema real. En PostgreSQL, el usuario de la aplicación debe poder crear este esquema o ser propietario del esquema creado previamente; no requiere otro servicio. Con H2 en memoria, los ejemplos se reinician al reiniciar el proceso.
- El espacio es compartido entre administradores. El borrado no usa `CASCADE`; al agregar tablas de negocio, incluirlas en el orden de limpieza y en la prueba de integración.

```mermaid
flowchart LR
  A[Datos de prueba] --> B[Autorización ADMIN y CSRF]
  C[Módulo con área de prueba activa] --> B
  B --> D[DemoWorkspaceFilter]
  D --> E[Controlador de generación o negocio]
  E --> F[(barstock_demo)]
  G[Sesión y modo habitual] --> H[(Esquema habitual)]
```

El generador fecha los ejemplos con el mismo
[`BusinessCalendar`](../../../src/main/java/com/barstock/service/BusinessCalendar.java)
que el backend operativo: día de Dublín y comienzo de semana el lunes.

Generar o borrar ejemplos no precarga datos de otros módulos. Al volver a una pantalla, esa pantalla consulta el estado actual del área que esté activa.

En PostgreSQL, la generación, la limpieza y la inicialización de la demo tienen un bloqueo exclusivo en la base. Las operaciones de negocio de prueba comparten un bloqueo de lectura; el bloqueo usa conexiones reservadas para no agotar el pool del espacio real. Con H2 se conserva la coordinación local. Con Flyway activado, la demo mantiene su propio historial de migraciones. Ver [procedimiento PostgreSQL](../../../database/postgresql/README.md).

Las liquidaciones de facturas usan la misma separación de esquemas y no transfieren dinero. El borrado demo elimina primero `invoice_payments`, respetando la FK de factura; la prueba de integración registra un pago de ejemplo, comprueba el stock y el esquema habitual sin cambios y luego limpia los ejemplos.


## Pedidos de compra

La sección [Pedidos](../pedidos/README.md) usa el almacén de prueba aislado; nunca envía correos en ese espacio. Limpiar datos ficticios elimina sus snapshots de pedidos; los pedidos reales no se modifican.

Localización: la generación agrega dos sedes de ejemplo y la limpieza elimina únicamente `bar_locations` del esquema demo después de los pedidos de prueba. Los pedidos demo nunca envían correos.


### Aislamiento multiempresa (modo migrado)
Las consultas y escrituras de este módulo pasan por el contexto autenticado y las políticas RLS de PostgreSQL, incluidas las relaciones y los datos de prueba. Los identificadores de otra empresa no dan acceso. Consulte [Multiempresa y migración](../multiempresa/README.md); la activación requiere ensayo y asignación explícita de los datos existentes.

La generación incluye un borrador ficticio de Managers Notes con nota y checklist; su limpieza elimina `managers_notes` antes de las localizaciones, únicamente del esquema y empresa de prueba. No se consulta Toast ni se envía correo.

Los datos de Managers Notes incluyen configuración local, documentos y entregas de correo: su limpieza elimina primero entregas, luego PDF/configuración y después los informes/locales demo (sin CASCADE ni TRUNCATE). En demo no se configura ni envía correo, tampoco se consulta Resend; sí se puede descargar el PDF de las notas ficticias.

V16: cada ficha de empleado generada tiene un usuario sintético `EMPLOYEE` vinculado e inactivo en la misma base de prueba. No tiene contraseña utilizable. Las operaciones administrativas de configuración de credenciales, vinculación y rol se prohíben en demo. El borrado demo elimina fichas antes de sus cuentas y no toca las identidades o registros reales.

Managers Notes: el checklist sintético inicial selecciona a Robin Demo (Management) por ID y conserva iniciales/nombre y atribución de la cuenta de prueba. No depende de una ficha ni identidad real de la empresa.

En multiempresa, las altas con email que emitirían una credencial real se rechazan en demo; las fichas sin email siguen creando solamente placeholders sintéticos inactivos. No se envían correos desde el flujo de empleados.
