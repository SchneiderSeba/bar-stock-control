# Turnos y horas

## Código y datos

[`GeneralShifts.tsx`](../../../frontend/src/GeneralShifts.tsx) implementa `/general/shifts`; [`api.ts`](../../../frontend/src/api.ts) define `generalApi`. [`ShiftController.java`](../../../src/main/java/com/barstock/api/ShiftController.java) ofrece `GET /api/general/shifts?startDate=&endDate=` y `PUT /api/general/shifts`. [`ShiftEntry.java`](../../../src/main/java/com/barstock/model/ShiftEntry.java) se guarda en `shift_entries`, con unicidad empleado + fecha. El empleado proviene de [`TipEmployee.java`](../../../src/main/java/com/barstock/model/TipEmployee.java).

```mermaid
flowchart LR
  A[GeneralShifts: empleado, día, horas, nota] --> B[PUT /api/general/shifts]
  B --> C[Validar 0-24 h y empleado]
  C --> D[(shift_entries)]
  D --> E[GET por rango: vista de 14 días]
  D --> F[Importación opcional a Cash Tip Payout]
```

La vista es un calendario mensual de seis filas. Cada día muestra una tarjeta por empleado con horas positivas; al pulsarla se corrige la cantidad y nota mediante `PUT /api/general/shifts`. El botón `+` agrega un turno. Guardar 0 horas conserva el registro pero oculta la tarjeta. La API acepta un rango máximo de 91 días y hace alta o actualización por empleado y fecha; un empleado inactivo no puede recibir un registro nuevo. Los días se calculan con `Europe/Dublin`.

La sección **Empleados** usa `GET/POST /api/general/employees` y `PUT /api/general/employees/{id}`. Guarda nombre, puesto, sector (`MANAGERS`, `BAR`, `FLOOR`), email, teléfono, costo horario, estado activo y el equipo que usa Cash Tip Payout. Se usa la entidad `TipEmployee`, ampliada con estos campos. Nombre y equipo de propinas no pueden cambiar si el empleado tiene repartos confirmados.

Las metas globales se guardan en `labor_targets` mediante `GET/PUT /api/general/labor-targets`: una fila por lunes de semana y otra por primer día de mes, con `expectedHours`. La vista suma las horas de todos los empleados en cada período, indica horas faltantes o excedidas, y muestra el porcentaje de cumplimiento en el tooltip. La meta semanal se elige con fecha dentro del calendario visible; la mensual corresponde al mes visible. El costo asignado suma horas × costo horario vigente del empleado.

La edición de horas reales no cambia automáticamente horas de repartos ya creados ni su estado. `POST /api/tips/periods/{id}/import-shifts` copia horas positivas de los 14 días a un período `DRAFT` solo donde aún no existe `TipHours`; repetirlo no duplica filas y conserva las ediciones manuales. Estas horas también alimentan el dashboard general.
