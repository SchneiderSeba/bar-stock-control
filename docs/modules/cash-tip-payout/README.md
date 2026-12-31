# Cash Tip Payout

## Código y persistencia

[`CashTipPayout.tsx`](../../../frontend/src/CashTipPayout.tsx) implementa `/general/cash-tips`; [`api.ts`](../../../frontend/src/api.ts) contiene `tipsApi`. [`TipController.java`](../../../src/main/java/com/barstock/api/TipController.java) valida entradas HTTP y expone `/api/tips/employees`, `/api/tips/periods`, `/days`, `/hours`, `/import-shifts`, `/confirm` y `/pay`. Las entidades [`TipEmployee.java`](../../../src/main/java/com/barstock/model/TipEmployee.java), [`TipPeriod.java`](../../../src/main/java/com/barstock/model/TipPeriod.java), [`TipDay.java`](../../../src/main/java/com/barstock/model/TipDay.java) y [`TipHours.java`](../../../src/main/java/com/barstock/model/TipHours.java) guardan entradas y estado. [`TipPayoutService`](../../../src/main/java/com/barstock/tips/TipPayoutService.java) prepara la consulta, valida y confirma dentro de una transacción; [`WeeklyTipAllocation`](../../../src/main/java/com/barstock/tips/WeeklyTipAllocation.java) calcula cada semana sin Spring ni base de datos. Los importes calculados se devuelven en `PeriodView`.

```mermaid
flowchart LR
  L[Selector: GET periods/summary] --> M[(tip_period: ID, fecha, estado)]
  L --> N[GET periods/id: solo el seleccionado]
  N --> G
  A[POST periods: inicio de quincena] --> S[Bloquear alta y comprobar solapamiento]
  S --> B[(tip_period: DRAFT)]
  C[Propina diaria] --> T[Bloquear período y validar DRAFT]
  E[Horas manuales o desde shift_entries] --> T
  T --> D[(tip_day)]
  T --> F[(tip_hours)]
  B --> G[WeeklyTipAllocation: cálculo por semana]
  D --> G
  F --> G
  G --> H[React: revisar reparto y errores]
  H --> I[Confirmar: bloquear período y guardar desglose]
  I --> J[Marcar pagado: PAID]
  I --> K[PeriodView de respuesta: actualizar en React]
  J --> K
```

Cada período empieza un lunes y dura 14 días; no se permiten períodos solapados. En `DRAFT` se editan propinas y horas, o se copian turnos reales. La lista del equipo enlaza a la [ficha de cada empleado](../empleados/README.md); las altas y ediciones de empleados se realizan en esa sección. El equipo de propinas (`FLOOR`, `KITCHEN`, `MANAGER`) sigue siendo independiente del sector laboral (`MANAGERS`, `BAR`, `FLOOR`). El cálculo separa semanalmente 85 % para sala y 15 % para cocina; distribuye cada bolsa en proporción a horas del equipo. Las horas de manager se registran pero no reciben reparto. La API calcula pagos en múltiplos de €5 y remanente; si faltan horas elegibles muestra errores e impide confirmar. Confirmar bloquea edición; pagar solo se permite desde `CONFIRMED`. La pantalla carga el equipo y las cabeceras con `GET /api/tips/periods/summary` (proyección SQL de ID, fecha inicial y estado), y pide por `GET /api/tips/periods/{id}` solo los días, horas y reparto del período seleccionado. Un enlace con `?period=ID` pide ese detalle directamente después de validar la cabecera. La lista completa `GET /api/tips/periods` se conserva para el dashboard general. Crear, editar, copiar turnos, confirmar o marcar pagado reemplaza el detalle y actualiza la cabecera en memoria a partir del `PeriodView` devuelto por la escritura: no se vuelven a pedir el equipo ni el historial.

Las cuotas exactas se muestran con dos decimales, pero los billetes se asignan con el cociente real. Por ejemplo, **99,99 € permiten repartir 95 €, con 4,99 € de remanente**. Los empates se resuelven por resto, horas e ID. La confirmación comprueba que la suma de pagos más el remanente coincide con la caja y guarda en `tip_period.payout_snapshot` el desglose por semana, empleado y equipo junto a su versión. Las consultas y la transición a pagado leen ese desglose sin recalcular el importe.

Los períodos cerrados anteriores a este cambio usan la fórmula histórica y se marcan `reconstructed=true`; no se presentan como evidencia de un desembolso real. Si uno se marca como pagado, se congela la reconstrucción sin cambiar los importes ni eliminar la etiqueta. Si el cálculo histórico no cuadra con la caja, su consulta se conserva, pero no se permite marcarlo como pagado ahora. Para conciliar un reparto histórico, usá su comprobante.

La vista presenta el equipo y los resúmenes de cada semana como tarjetas con bordes, fondos y campos coherentes con el tema claro u oscuro. Este ajuste visual no altera el cálculo ni el flujo de guardado.

## Área de prueba

El área de prueba incluye un período con efectivo ficticio y horas importadas de los turnos de prueba. Confirmar o marcar pagado allí no afecta ningún registro real. Ver [Datos de prueba](../datos-prueba/README.md) para el flujo y la separación de datos.

La tabla de horas se monta en
[`CashTipHoursTable.tsx`](../../../frontend/src/CashTipHoursTable.tsx) con un
índice por empleado y fecha. Los totales se muestran en
[`CashTipWeeklySummary.tsx`](../../../frontend/src/CashTipWeeklySummary.tsx);
la pantalla conserva el flujo de confirmación.

## Concurrencia y períodos

`POST /api/tips/periods` conserva el inicio en lunes y los 14 días. Antes de buscar solapamientos, toma un bloqueo de fila de la base (`tip_period_creation_lock`, id 1) dentro de la misma transacción; luego busca los inicios en el rango inclusivo de ±13 días usando la clave de fecha. Si dos altas comparten días, una sola se registra y la otra obtiene el error de solapamiento existente. Un inicio a 14 días no se solapa. Real y prueba bloquean su propia tabla, y no se cambian períodos históricos en la migración.

Las escrituras de caja, horas e importación y la confirmación toman el mismo bloqueo de fila del período antes de consultar su estado: una edición que termina primero forma parte de la confirmación; si la confirmación termina primero, la edición se rechaza y el desglose registrado queda intacto. Marcar un período como pagado sigue sin mover dinero.


### Aislamiento multiempresa (modo migrado)
Las consultas y escrituras de este módulo pasan por el contexto autenticado y las políticas RLS de PostgreSQL, incluidas las relaciones y los datos de prueba. Los identificadores de otra empresa no dan acceso. Consulte [Multiempresa y migración](../multiempresa/README.md); la activación requiere ensayo y asignación explícita de los datos existentes.

Las altas de empleados en propinas comparten `EmployeeService` y crean una cuenta inactiva propia. La edición de propinas conserva la ficha de local/sector y no otorga por sí sola un rol de administrador. Los equipos históricos y las reglas de cálculo de propinas no cambian.
