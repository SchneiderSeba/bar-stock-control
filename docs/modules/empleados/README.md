# Empleados

## Código y rutas

La sección **General Management → Empleados** vive en `/general/employees`. [`GeneralEmployees.tsx`](../../../frontend/src/GeneralEmployees.tsx) muestra el listado, el formulario de alta (`/general/employees/new`) y la ficha individual (`/general/employees/:id`). [`App.tsx`](../../../frontend/src/App.tsx) configura navegación y rutas; [`SpaController.java`](../../../src/main/java/com/barstock/config/SpaController.java) permite abrirlas directamente.

[`api.ts`](../../../frontend/src/api.ts) llama a `GET/POST /api/general/employees` y `GET/PUT /api/general/employees/{id}` de [`GeneralLaborController.java`](../../../src/main/java/com/barstock/api/GeneralLaborController.java). Todos los datos se guardan en la entidad [`TipEmployee.java`](../../../src/main/java/com/barstock/model/TipEmployee.java): nombre, puesto, sector (`MANAGERS`, `BAR`, `FLOOR`), equipo de propinas (`MANAGER`, `FLOOR`, `KITCHEN`), email, teléfono, costo horario y estado activo.

## Flujo de datos

```mermaid
flowchart LR
  A[Lista de empleados] --> B[GET /api/general/employees]
  B --> C[(tip_employee)]
  A --> D[Ficha individual]
  D --> E[GET /api/general/employees/id]
  E --> C
  D --> F[Editar ficha / crear empleado]
  F --> G[POST o PUT /api/general/employees]
  G --> C
  C --> H[Turnos: selector y costo horario]
  C --> I[Cash Tip Payout: equipo y estado]
```

El listado enlaza a cada ficha. La ficha muestra todos los campos guardados, permite editarlos y consulta `GET /api/general/shifts` para mostrar los turnos de los últimos 90 días del empleado. La creación se realiza solo aquí. Turnos y horas y Cash Tip Payout enlazan a esta sección, sin formularios duplicados.

[`EmployeeService`](../../../src/main/java/com/barstock/tips/EmployeeService.java) concentra la validación compartida de las dos interfaces. El contrato de propinas `PUT /api/tips/employees/{id}` solo edita nombre, equipo y estado activo: no modifica sector, teléfono, tarifa ni otros campos de la ficha. `PUT /api/general/employees/{id}` mantiene su contrato de ficha completa. Cuando cambia el nombre o equipo, el servicio consulta en la base si el empleado tiene horas vinculadas a un período confirmado o pagado, sin recorrer todos los períodos. Si el empleado aparece en un reparto confirmado, impide cambiar su nombre o equipo de propinas; los otros campos siguen editables. El equipo de propinas y el sector laboral son conceptos independientes. Desactivar un empleado lo conserva en fichas y registros históricos, pero impide asignarle turnos nuevos. El costo de turnos y dashboard usa la tarifa **actual**, sin historial de tarifas.

## Área de prueba

Este módulo incluye tres perfiles ficticios en el área de prueba, sin usar datos de contacto reales. Ver [Datos de prueba](../datos-prueba/README.md) para el flujo y la separación de datos.


### Aislamiento multiempresa (modo migrado)
Las consultas y escrituras de este módulo pasan por el contexto autenticado y las políticas RLS de PostgreSQL, incluidas las relaciones y los datos de prueba. Los identificadores de otra empresa no dan acceso. Consulte [Multiempresa y migración](../multiempresa/README.md); la activación requiere ensayo y asignación explícita de los datos existentes.

## Cuenta individual y acceso personal (V16)

Cada alta desde Empleados o Cash Tip Payout crea, en la misma transacción, una cuenta `EMPLOYEE` desactivada con usuario único y credencial inutilizable. La cuenta y la ficha no son la misma entidad: `tip_employee.user_id` vincula exactamente una cuenta; `home_location_id` vincula opcionalmente un local de la misma empresa. El email de contacto de la ficha no se usa como identidad ni se inventa una dirección. Para acceder pueden usarse los emails existentes o un **nombre de usuario** sin `@` (entre 3 y 80 caracteres, normalizado a minúsculas). El campo histórico `app_users.email` conserva ese identificador de acceso por compatibilidad y NO se emplea como dirección de correo cuando es un usuario.

La ficha permite Sala (`FLOOR`), Cocina (`KITCHEN`), Bar y Management (`MANAGERS`). El equipo de propinas sigue siendo una configuración operativa separada: FOH → `FLOOR`, BOH → `KITCHEN`, Management → `MANAGER`. Management no implica automáticamente permisos administrativos. Solo una cuenta de un empleado activo con sector `MANAGERS` y equipo `MANAGER` puede recibir `COMPANY_ADMIN`, por decisión explícita de un administrador autorizado. Para cambiar el sector/equipo de una cuenta administradora se debe retirar primero la administración. No se toca el rol de administradores existentes sin vinculación; no se puede retirar la última cuenta administradora activa ni el acceso administrativo propio.

**Flujo desde General Management → Empleados → ficha → Cuenta de acceso:**
1. Crear la ficha, seleccionar el local cuando se conozca. El usuario generado se mantiene desactivado; no hay credencial inicial utilizable.
2. Configurar acceso con un usuario único, contraseña temporal (mínimo 12 caracteres, máximo 72 bytes), motivo y activación explícita. Si hay una cuenta ya verificada, seleccionar Vincular cuenta existente: solo se sustituye el placeholder inactivo nunca configurado, la contraseña existente no se cambia y el antiguo placeholder queda inactivo. Si el usuario previo tenía `USER`, pasa explícitamente a `EMPLOYEE` y sus sesiones se revocan; `COMPANY_ADMIN` solo se vincula a Management.
3. Otorgar o retirar administración mediante una acción separada. La cuenta sigue inactiva si aún no fue habilitada, y cualquier cambio de rol revoca las sesiones. Administrar cuentas permite restablecer o desactivar/reactivar una cuenta configurada, con motivo y revocación de sesiones. Desactivar la ficha desactiva la cuenta activa; reactivar la ficha **no** reactiva el acceso.
4. Compartir credenciales temporales exclusivamente por un canal privado autorizado. En el primer inicio de sesión la persona cambia la contraseña; no se registra ni se devuelve la contraseña. Una cuenta `EMPLOYEE` solo recibe `GET /api/employee/me` y sus propias acciones de autenticación. No puede abrir interfaces ni alcanzar endpoints de administración, inventario, propinas, colegas, ventas, empresas, documentos o futuras rutas API que no estén expresamente permitidas.

Implementación: `GeneralEmployees.tsx`, `EmployeeAccountPanel.tsx`, `EmployeeHome.tsx`, `Auth.tsx` y `App.tsx` → `GeneralLaborController` / `EmployeeAccountController` → `EmployeeService`, `EmployeeAccounts`, `CompanyAccounts` → `tip_employee`, `app_users`, `bar_locations`. Los endpoints administrativos `GET /api/admin/employees/{id}/account` y `PUT .../setup`, `.../link`, `.../role` requieren sesión y empresa autorizada, están deshabilitados en demo y no devuelven credenciales ni hashes. Las transiciones de identidad se serializan por empresa antes de bloquear las filas. Los FK compuestos y RLS impiden que una ficha quede vinculada a otro tenant. Una ficha de demo tiene su propia cuenta sintética inactiva dentro de la base demo; nunca se crea una identidad real a partir de ella.

```mermaid
flowchart LR
  Admin[Admin de empresa] --> Ficha[Ficha empleado]
  Ficha -->|Alta atómica| Placeholder[Cuenta EMPLOYEE desactivada]
  Placeholder -->|Configurar y activar explícitamente| Login[Usuario + contraseña temporal]
  Login --> Cambio[Primer inicio: cambiar contraseña]
  Cambio --> Perfil[Mi perfil: datos limitados]
  Ficha -->|Management + permiso explícito| AdminRol[COMPANY_ADMIN]
```

La ruta personal `/employee` también se resuelve directamente mediante `SpaController` (recargar o compartir el enlace no devuelve 404); el endpoint `/api/employee/me` sigue protegido por autenticación y rol.

## Catálogo cerrado de puestos (V17)

Al crear una ficha completa, `Puesto` requiere una de estas opciones del servidor: Bartender, Waiter, Cleaner, Commi Chef, Sub Chef, Kitchen Porter, Bar Manager, FOH Supervisor, Bar Supervisor, General Manager o Pub Manager. La interfaz reemplaza el campo libre por un desplegable y consulta `GET /api/general/employees/positions`; no permite guardar si el catálogo no está disponible. `EmployeePosition` define los valores válidos y `EmployeeService` verifica tanto altas como ediciones en el backend. El puesto laboral no modifica el sector, equipo de propinas ni rol de acceso; por ejemplo, seleccionar Bar Manager no concede permisos de administración. El contrato reducido de propinas conserva el puesto de la ficha y las altas de propinas sin ficha completa pueden mantenerlo sin asignar.

La migración `V17__employee_positions.sql` normaliza variantes de capitalización y espacio de las opciones conocidas, y resuelve las equivalencias aprobadas: Server → Waiter, Head Chef → Sub Chef y Sous Chef → Sub Chef. Cualquier otro valor antiguo se conserva literalmente en `tip_employee.legacy_position`, sin convertirse en una nueva opción del catálogo. En una ficha que ya tenía un valor histórico, se muestra ese valor con la indicación «histórico», y se permite mantenerlo al modificar otros campos; también se puede elegir explícitamente un puesto del catálogo para sustituirlo. Un valor histórico sin puesto sigue sin inventar uno. Una vez sustituido no se puede volver a escribir texto libre. La cuenta, local, sector, equipo, tarifa y registros de turnos/propinas se conservan. Los controles SQL impiden escribir un puesto canónico no válido o almacenar simultáneamente un puesto canónico y un valor histórico.

En multiempresa, ejecutar primero `database/multi-tenant/employee-positions.sql` como propietario sobre una restauración de prueba y luego sobre el destino aprobado en mantenimiento, antes de desplegar esta versión. Se aplica a los esquemas real y demo, preserva RLS y es repetible. La migración no concede permisos ni modifica credenciales; el backend verifica sus restricciones al iniciar en modo multiempresa.
