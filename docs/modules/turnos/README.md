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

La entrada directa a Turnos consulta los tres recursos de este módulo (turnos, empleados y objetivos), sin precargar datos de Bar Management. El selector de turnos lee empleados desde `GET /api/general/employees`. La creación y edición de datos personales se trasladaron a la sección [Empleados](../empleados/README.md), enlazada desde esta pantalla. Los turnos históricos conservan su relación con el mismo ID de empleado.

Las metas globales se guardan en `labor_targets` mediante `GET/PUT /api/general/labor-targets`: una fila por lunes de semana y otra por primer día de mes, con `expectedHours`. La vista suma las horas de todos los empleados en cada período, indica horas faltantes o excedidas, y muestra el porcentaje de cumplimiento en el tooltip. La meta semanal se elige con fecha dentro del calendario visible; la mensual corresponde al mes visible. El costo asignado suma horas × costo horario vigente del empleado.

La interfaz muestra ambas metas en tarjetas de resumen con progreso, horas restantes y coste. Al pulsar «Objetivo» se abren los formularios de edición semanal y mensual; «Cerrar objetivos» vuelve al calendario compacto. Estos controles usan los mismos endpoints y tablas indicados arriba.

Los días del calendario resaltan el borde en verde y aumentan ligeramente de tamaño al pasar el cursor o enfocar un control interior. La transición se desactiva cuando el sistema solicita movimiento reducido.

El tema claro usa celdas blancas, turnos verde suave y controles de objetivo con texto oscuro legible. El editor de turnos agrupa sus campos con espacio suficiente, encabezado separado y una acción principal clara; conserva el mismo guardado de horas y nota.

La edición de horas reales no cambia automáticamente horas de repartos ya creados ni su estado. `POST /api/tips/periods/{id}/import-shifts` copia horas positivas de los 14 días a un período `DRAFT` solo donde aún no existe `TipHours`; repetirlo no duplica filas y conserva las ediciones manuales. Estas horas también alimentan el dashboard general.

## Presentación

El calendario, los objetivos y el editor comparten la paleta del tema activo. En pantallas estrechas el calendario conserva sus siete columnas y se desplaza dentro de su panel. No cambia el guardado de turnos ni objetivos.

## Área de prueba

El área de prueba incluye turnos cercanos a la fecha actual y objetivos semanales y mensuales; los cambios no modifican horas reales. Ver [Datos de prueba](../datos-prueba/README.md) para el flujo y la separación de datos.

## Resultado de guardar un turno

El editor distingue rechazar la escritura de no poder refrescar el calendario.
Si `PUT /api/general/shifts` falla, muestra el motivo en el editor, conserva
empleado, fecha, horas y nota, y permite corregir y reenviar. Si el turno se
guardó pero falla la recarga, el editor lo informa y **Reintentar actualización**
repite solo el GET de turnos, sin otro PUT.
[`shiftSave.ts`](../../../frontend/src/shiftSave.ts) separa estos resultados.

[`businessCalendar.ts`](../../../frontend/src/businessCalendar.ts) comparte el
calendario comercial de Dublín, la semana lunes–domingo y el cálculo de coste
con el Dashboard general. Un objetivo de 0 h no es una meta ausente. Si faltan
tarifas de turnos con horas asignadas, se indica que el coste es parcial.

## Persistencia y consultas

Se mantiene una entrada por empleado y fecha; no se incorpora fichaje ni se consideran los objetivos como horas trabajadas. El sector laboral y el equipo para repartir propinas siguen siendo conceptos separados. La migración optativa de PostgreSQL prepara un índice por fecha y empleado para las vistas por rango sin sustituir la unicidad por empleado y fecha. Ver el [procedimiento PostgreSQL](../../../database/postgresql/README.md).

## Estado y recuperación de las consultas

`useScopedRead.ts` mantiene resultados independientes de turnos, empleados y
objetivos. Turnos y objetivos se asocian al rango exacto del calendario; al
cambiar de mes no se reutilizan datos de otro rango. La cuenta cambia
remontando la aplicación, y el espacio real/de prueba recarga el documento.
Las respuestas antiguas se ignoran incluso si llegan después de una respuesta
más reciente. Se conserva un resultado previo únicamente del mismo rango y
se etiqueta «Últimos datos confirmados; actualización pendiente» mientras se
recarga o falla.

El calendario y las tarjetas no interpretan la falta de respuesta como cero
horas ni coste cero: si faltan turnos u empleados, sus cifras correspondientes
se muestran no disponibles. Un array vacío confirmado sí representa cero horas;
una meta ausente no equivale a una meta de 0 h. Cada fuente tiene su propio
botón de reintento sin descartar las otras respuestas válidas. Alta y edición de
turnos requieren turnos y empleados confirmados; el guardado de objetivos
requiere objetivos confirmados.

Tras un PUT correcto de turnos se recarga solo turnos; tras cambiar un objetivo
se recargan solo objetivos. Si esa consulta falla, el botón de recuperación no
repite el PUT. No cambia la persistencia ni el calendario Europe/Dublin.
