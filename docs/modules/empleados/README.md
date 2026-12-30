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
