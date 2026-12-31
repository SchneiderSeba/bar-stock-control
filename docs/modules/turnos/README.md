# Turnos y horas

## Código y datos

[`GeneralShifts.tsx`](../../../frontend/src/GeneralShifts.tsx) implementa `/general/shifts`; [`api.ts`](../../../frontend/src/api.ts) define `generalApi`. [`ShiftController.java`](../../../src/main/java/com/barstock/api/ShiftController.java) ofrece `GET /api/general/shifts?startDate=&endDate=` y `PUT /api/general/shifts`. [`ShiftEntry.java`](../../../src/main/java/com/barstock/model/ShiftEntry.java) se guarda en `shift_entries`, con unicidad empleado + fecha. El empleado proviene de [`TipEmployee.java`](../../../src/main/java/com/barstock/model/TipEmployee.java).

```mermaid
flowchart LR
  A[GeneralShifts: empleado, día, horas, nota] --> B[PUT /api/general/shifts]
  B --> C[Validar 0-24 h y empleado]
  C --> D[(shift_entries)]
  D --> E[GET por rango: matriz semanal]
  D --> F[Importación opcional a Cash Tip Payout]
```

La vista es una matriz semanal (lunes–domingo) con una fila por empleado y controles por fecha, semana anterior/siguiente y Hoy. El encabezado y la primera columna quedan fijos al desplazar la tabla. El buscador filtra nombres y puestos; los totales no cambian con el filtro. Cada celda distingue **planificación** de **horas registradas**. Pulsar «Registrar horas» o una tarjeta verde de horas abre el editor existente, vinculado a la persona y fecha. Guardar 0 horas conserva el registro pero oculta su tarjeta. La API acepta un rango máximo de 91 días y hace alta o actualización por empleado y fecha; un empleado inactivo no puede recibir un registro nuevo. Los días se calculan con `Europe/Dublin`.

La entrada directa a Turnos consulta los tres recursos de este módulo (turnos, empleados y objetivos), sin precargar datos de Bar Management. El selector de turnos lee empleados desde `GET /api/general/employees`. La creación y edición de datos personales se trasladaron a la sección [Empleados](../empleados/README.md), enlazada desde esta pantalla. Los turnos históricos conservan su relación con el mismo ID de empleado.

Las metas globales se guardan en `labor_targets` mediante `GET/PUT /api/general/labor-targets`: una fila por lunes de semana y otra por primer día de mes, con `expectedHours`. La vista suma las horas de todos los empleados en cada período, indica horas faltantes o excedidas, y muestra el porcentaje de cumplimiento en el tooltip. La meta semanal corresponde a la semana visible; la mensual corresponde al mes de la fecha elegida. El costo asignado suma horas × costo horario vigente del empleado.

La interfaz muestra ambas metas en tarjetas de resumen con progreso, horas restantes y coste. Al pulsar «Objetivo» se abren los formularios de edición semanal y mensual; «Cerrar objetivos» vuelve al calendario compacto. Estos controles usan los mismos endpoints y tablas indicados arriba.

Los controles tienen foco visible, fecha de hoy destacada y estados de datos no disponibles.

Los temas claro y oscuro usan los tokens propios de BarStock: tarjetas de planificación en el acento verde/lima y horas registradas en verde de estado. El editor de turnos agrupa sus campos con espacio suficiente, encabezado separado y una acción principal clara; conserva el mismo guardado de horas y nota.

La edición de horas reales no cambia automáticamente horas de repartos ya creados ni su estado. `POST /api/tips/periods/{id}/import-shifts` copia horas positivas de los 14 días a un período `DRAFT` solo donde aún no existe `TipHours`; repetirlo no duplica filas y conserva las ediciones manuales. Estas horas también alimentan el dashboard general.

## Presentación

El calendario, los objetivos y el editor comparten la paleta del tema activo. En pantallas estrechas el calendario conserva sus siete columnas y se desplaza dentro de su panel con la columna de personas y la cabecera fijas. No cambia el guardado de turnos ni objetivos.

## Área de prueba

El área de prueba incluye turnos registrados y planificados cercanos a la fecha actual (incluidos nocturnos), objetivos semanales y mensuales. El borrado elimina primero las planificaciones de prueba; no toca los datos reales. Ver [Datos de prueba](../datos-prueba/README.md) para el flujo y la separación de datos.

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

## Planificación de horarios

[`PlannedShiftController.java`](../../../src/main/java/com/barstock/api/PlannedShiftController.java) sirve
`GET /api/general/planned-shifts?startDate=&endDate=`, `POST /api/general/planned-shifts`,
`PUT /api/general/planned-shifts/{id}` y `DELETE /api/general/planned-shifts/{id}?employeeId=&version=`.
La UI utiliza [`plannedShiftsApi.ts`](../../../frontend/src/plannedShiftsApi.ts) y
[`weeklyRoster.ts`](../../../frontend/src/weeklyRoster.ts). Las fechas y horas locales se interpretan
como planificación civil en Europe/Dublin; la duración es la diferencia nominal entre inicio y fin,
no una medición de tiempo fichado. Se rechazan horas inexistentes en el cambio de horario.
La casilla «Termina al día siguiente» permite jornadas nocturnas y +1 las identifica.
Los intervalos duran como máximo 24 horas, tienen precisión de minuto, se pueden dividir (sin
superposición), y los días y totales de planificación agrupan por fecha de inicio. No se asignan turnos
nuevos a empleados inactivos; su planificación histórica puede retirarse, no se elimina en cascada.
El puesto procede del perfil vigente; no se crean fichajes, contratos ni ventas ficticias.
Los costes del calendario corresponden exclusivamente a horas registradas (tarifa vigente y marca
de parcialidad/ausencia de datos), no una estimación a partir del turno planificado.

```mermaid
flowchart LR
  A[Horario planificado: empleado, inicio, fin, nota] --> B[POST PUT DELETE planned-shifts]
  B --> C[Validar intervalo, lock empleado, versión]
  C --> D[(planned_shifts)]
  D --> E[GET semana: matriz]
  F[(shift_entries)] --> E
  F --> G[Cash Tip Payout]
```

La entidad `PlannedShift` se persiste en la tabla nueva `planned_shifts`, relacionada con
`tip_employee`; migración aditiva `V6__planned_shifts.sql` y mapeo JPA para ambos espacios.
Lock pesimista por empleado serializa comprobaciones de solapamiento incluso entre fechas;
la revisión optimista impide sobrescribir/borrar una planificación editada por otra sesión.
En caso de fallo de refresco tras una escritura confirmada, el reintento repite solo GET.
Los datos de planificación usan un ámbito semanal independiente; los turnos registrados y
objetivos conservan su ámbito mensual de consulta. No se copian datos entre ambos modelos
ni se modifica el cálculo o importación de propinas.


### Aislamiento multiempresa (modo migrado)
Las consultas y escrituras de este módulo pasan por el contexto autenticado y las políticas RLS de PostgreSQL, incluidas las relaciones y los datos de prueba. Los identificadores de otra empresa no dan acceso. Consulte [Multiempresa y migración](../multiempresa/README.md); la activación requiere ensayo y asignación explícita de los datos existentes.

El calendario sigue mostrando el puesto efectivo de la ficha del empleado (el valor del catálogo V17 o, si todavía no se resolvió, su etiqueta histórica). Si no hay puesto asignado, conserva la presentación vacía anterior; no modifica ni reclasifica turnos.


### Vista opcional «Planilla»

En General Management → Horarios, el selector **Calendario / Planilla** mantiene la vista semanal existente (incluye horas reales) y permite alternar a una matriz de 14 días consecutivos, desde el lunes de la semana seleccionada. Cada fecha tiene dos celdas adyacentes Inicio/Fin, con encabezado y nombres fijos, desplazamiento horizontal, totales de planificación y colores del tema (verde para intervalos confirmados, gris cuando no hay planificación). El buscador es el mismo y no altera los totales. «Anterior»/«Siguiente» avanza 14 días en la planilla y 7 en el calendario; Hoy vuelve a la semana actual. Las tarjetas de objetivos/horas reales siguen siendo semanal y mensual, no estimaciones de una quincena.

[`RosterSpreadsheet.tsx`](../../../frontend/src/RosterSpreadsheet.tsx), [`rosterSpreadsheet.ts`](../../../frontend/src/rosterSpreadsheet.ts) y `roster-spreadsheet.css` usan el modelo de planificación existente. Los campos de hora usan HH:mm (24 h, independiente de la configuración regional del navegador; también se admite teclear cuatro dígitos, por ejemplo 1730). Editar las dos horas en la celda abre un borrador local de un único intervalo; no se guarda al teclear o abandonar una celda. Guardar o Enter envía un POST para una pareja nueva, o PUT con el ID, versión y nota de la existente. La casilla +1 indica salida al día siguiente, nunca se deduce automáticamente. Tab recorre los campos; Escape cancela un borrador no enviado. «+ Turno» agrega otra pareja del mismo empleado/día sin combinar ni reemplazar las existentes. No se asigna a un empleado inactivo; un turno histórico puede borrarse con confirmación explícita. Borrar una hora del formulario no elimina una planificación.

El GET de planificación usa exactamente el rango visible (7 o 14 días), conserva los últimos datos confirmados solo del mismo ámbito, muestra falta de datos de forma distinta a una celda libre y deshabilita escrituras si la lectura no está lista. Los solapamientos, versiones y reglas de calendario Dublin siguen validados en el servidor, con duración local de 1 minuto–24 h. Conflictos o respuestas ambiguas requieren descartar y recargar antes de reintentar; si se guardó pero falló GET, el botón de recuperación repite solo GET. Cambiar fecha, filtro o vista queda bloqueado mientras hay un borrador en edición.

No se crean tablas, endpoints, horarios reales, ausencias o fichajes nuevos; la interfaz escribe únicamente `planned_shifts` por `plannedShiftsApi`, con la autorización y separación multiempresa/de prueba ya existentes. Una celda vacía significa sin turno planificado, no un registro de ausencia o cero horas reales. Las pruebas sintéticas cubren quincena y cambio de año, varios intervalos, nota/versión, borradores parciales, +1 y recuperación de una escritura ambigua.


### Guías visuales, impresión y PDF de la planilla

Al pasar el puntero o enfocar una celda Inicio/Fin, el borde de esa celda se ilumina y la guía verde alcanza solo las celdas a su izquierda en el mismo intervalo, y las celdas anteriores de su misma subcolumna hacia la fecha. Se indican también el nombre del empleado y el encabezado del día; las celdas a la derecha y debajo no cambian. Funciona con ratón, teclado, turnos divididos, desplazamiento y temas claro/oscuro. No añade capas que intercepten clics ni cambia la planificación. `rosterSheetGuide.ts` resuelve la posición lógica por ID de persona y subfila, no por posición de pantalla.

En la vista Planilla aparecen **Imprimir** y **Exportar PDF**. Los dos generan una representación limpia en A3 horizontal de las 14 fechas completas (también las que quedan fuera de la zona visible) y las personas del filtro actual, con pares HH:mm de inicio/fin, +1 de salida al día siguiente, intervalos divididos y encabezados repetidos en cada página. No incluye notas, identificadores, horas reales, costes, controles ni las guías. El nombre del local no se inventa: la planificación actual no ofrece selector de local. Solo se habilita con lecturas confirmadas y sin borradores o escrituras pendientes.

`RosterSheetExport.tsx` crea el documento desde `rosterSheetDocument.ts`; imprimir usa el árbol de impresión separado y CSS de página A3; el PDF es un archivo descargable real generado localmente con `pdf-lib` (carga diferida), sin enviar los datos a un servidor ni subirlos a terceros. El texto y la cuadrícula son vectoriales; para nombres con caracteres no representables por la fuente PDF estándar se conserva la representación visual mediante un pequeño raster local de texto. Las pruebas incluyen dirección de guía, separación de subfilas/empleados, quincena completa, filtro, privacidad de datos, nocturnos y paginación. No hay migración ni cambios de API o persistencia.
