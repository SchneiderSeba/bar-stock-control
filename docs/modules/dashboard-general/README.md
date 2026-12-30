# Dashboard de General Management

## Código y datos

[`GeneralDashboard.tsx`](../../../frontend/src/GeneralDashboard.tsx) implementa `/general`. Usa [`tipsApi.periods`](../../../frontend/src/api.ts) y `generalApi.shifts`; lee `tip_periods`, `tip_days`, `tip_hours` y `shift_entries` a través de [`TipController.java`](../../../src/main/java/com/barstock/api/TipController.java) y [`ShiftController.java`](../../../src/main/java/com/barstock/api/ShiftController.java). No guarda métricas ni tiene endpoint de dashboard propio.

```mermaid
flowchart LR
  A[(tip_periods, días y horas)] --> B[GET /api/tips/periods]
  C[(shift_entries)] --> D[GET /api/general/shifts: últimos 14 días]
  B --> E[GeneralDashboard: agregación en React]
  D --> E
  E --> F[Tarjetas, pendientes y enlaces a períodos]
```

La vista cuenta repartos `DRAFT` y `CONFIRMED`, suma el efectivo asignado de los confirmados pendientes de pago, calcula horas reales y empleados con horas en los últimos 14 días y muestra el último período. Los enlaces llevan a `/general/cash-tips?period={id}`.

Dos gráficos muestran las últimas cuatro semanas: horas asignadas frente a las metas semanales y costo laboral asignado. React combina `shift_entries`, `labor_targets` y el costo horario actual de `TipEmployee`; el costo se calcula como suma de horas × tarifa actual por empleado. Si falta una tarifa, el total es parcial. El exceso semanal se indica en horas y el porcentaje aparece en un tooltip. Las fechas se calculan en `Europe/Dublin`. Los datos se vuelven a consultar al montar la pantalla; no hay actualización en vivo ni un histórico de tarifas. No se calcula Labor Cost como porcentaje de ventas porque los reportes actuales representan consumo de inventario y ventas estimadas, sin ingresos reales de caja.

Ambos gráficos usan `ComposedChart` de Recharts. El primero muestra barras de horas asignadas y una línea de horas esperadas. El segundo muestra barras de coste en euros y una línea de horas asignadas con eje derecho independiente en horas. Los tooltips y leyendas identifican cada unidad.

Las series toman sus colores de variables del tema: tonos brillantes sobre fondo oscuro y verde/turquesa más profundos sobre fondo claro para mantener contraste.

## Presentación

El resumen usa una banda de indicadores y los gráficos de horas y costos comparten la paleta del tema activo. No cambian las métricas ni las fuentes.

## Área de prueba

Los gráficos y los indicadores de horas y costos se calculan a partir de turnos, empleados y objetivos ficticios en el área de prueba. Ver [Datos de prueba](../datos-prueba/README.md) para el flujo y la separación de datos.

## Semanas, objetivos y coste

[`businessCalendar.ts`](../../../frontend/src/businessCalendar.ts) comparte las
fechas comerciales de Dublín y el coste programado con Turnos. Los cuatro
períodos empiezan el lunes. La gráfica no dibuja un objetivo inexistente como
si fuera 0 h; un objetivo guardado de 0 h sí se compara con las horas programadas.
Los empleados con tarifa 0 se consideran cubiertos. Si falta una tarifa en un
turno con horas, el coste semanal se etiqueta como parcial. Sigue siendo una
estimación a las tarifas registradas actualmente, no un coste histórico liquidado.

## Carga parcial y recuperación

Las cuatro fuentes (repartos, turnos, empleados y metas) cargan de forma
independiente. Una fuente fallida se muestra como «No disponible», con su
propio botón Reintentar, sin borrar datos ya confirmados de otras fuentes.
Una lista vacía confirmada sí produce cero; una consulta fallida nunca lo
hace. Las series de horas, coste y metas se dibujan solo con sus dependencias
confirmadas: si faltan las tarifas, se mantienen las horas pero no se presenta
un coste; si faltan las metas se mantienen horas y propinas sin inferir que no
haya objetivos. Los datos de otro rango o de una petición anterior se ignoran.


### Aislamiento multiempresa (modo migrado)
Las consultas y escrituras de este módulo pasan por el contexto autenticado y las políticas RLS de PostgreSQL, incluidas las relaciones y los datos de prueba. Los identificadores de otra empresa no dan acceso. Consulte [Multiempresa y migración](../multiempresa/README.md); la activación requiere ensayo y asignación explícita de los datos existentes.
