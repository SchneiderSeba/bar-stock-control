# Cash Tip Payout

## Código y persistencia

[`CashTipPayout.tsx`](../../../frontend/src/CashTipPayout.tsx) implementa `/general/cash-tips`; [`api.ts`](../../../frontend/src/api.ts) contiene `tipsApi`. [`TipController.java`](../../../src/main/java/com/barstock/api/TipController.java) valida entradas HTTP y expone `/api/tips/employees`, `/api/tips/periods`, `/days`, `/hours`, `/import-shifts`, `/confirm` y `/pay`. Las entidades [`TipEmployee.java`](../../../src/main/java/com/barstock/model/TipEmployee.java), [`TipPeriod.java`](../../../src/main/java/com/barstock/model/TipPeriod.java), [`TipDay.java`](../../../src/main/java/com/barstock/model/TipDay.java) y [`TipHours.java`](../../../src/main/java/com/barstock/model/TipHours.java) guardan entradas y estado. [`TipPayoutService`](../../../src/main/java/com/barstock/tips/TipPayoutService.java) prepara la consulta, valida y confirma dentro de una transacción; [`WeeklyTipAllocation`](../../../src/main/java/com/barstock/tips/WeeklyTipAllocation.java) calcula cada semana sin Spring ni base de datos. Los importes calculados se devuelven en `PeriodView`.

```mermaid
flowchart LR
  A[Empleado y período de 14 días] --> B[(tip_employees, tip_periods: DRAFT)]
  C[Propina diaria] --> D[(tip_days)]
  E[Horas manuales o desde shift_entries] --> F[(tip_hours)]
  B --> G[WeeklyTipAllocation: cálculo por semana]
  D --> G
  F --> G
  G --> H[React: revisar reparto y errores]
  H --> I[Confirmar: bloquear período y guardar desglose]
  I --> J[Marcar pagado: PAID]
```

Cada período empieza un lunes y dura 14 días; no se permiten períodos solapados. En `DRAFT` se editan propinas y horas, o se copian turnos reales. La lista del equipo enlaza a la [ficha de cada empleado](../empleados/README.md); las altas y ediciones de empleados se realizan en esa sección. El equipo de propinas (`FLOOR`, `KITCHEN`, `MANAGER`) sigue siendo independiente del sector laboral (`MANAGERS`, `BAR`, `FLOOR`). El cálculo separa semanalmente 85 % para sala y 15 % para cocina; distribuye cada bolsa en proporción a horas del equipo. Las horas de manager se registran pero no reciben reparto. La API calcula pagos en múltiplos de €5 y remanente; si faltan horas elegibles muestra errores e impide confirmar. Confirmar bloquea edición; pagar solo se permite desde `CONFIRMED`. La pantalla consulta de nuevo `PeriodView` tras cada cambio para mostrar el cálculo del backend, fuente de verdad.

Las cuotas exactas se muestran con dos decimales, pero los billetes se asignan con el cociente real. Por ejemplo, **99,99 € permiten repartir 95 €, con 4,99 € de remanente**. Los empates se resuelven por resto, horas e ID. La confirmación comprueba que la suma de pagos más el remanente coincide con la caja y guarda en `tip_period.payout_snapshot` el desglose por semana, empleado y equipo junto a su versión. Las consultas y la transición a pagado leen ese desglose sin recalcular el importe.

Los períodos cerrados anteriores a este cambio usan la fórmula histórica y se marcan `reconstructed=true`; no se presentan como evidencia de un desembolso real. Si uno se marca como pagado, se congela la reconstrucción sin cambiar los importes ni eliminar la etiqueta. Si el cálculo histórico no cuadra con la caja, su consulta se conserva, pero no se permite marcarlo como pagado ahora. Para conciliar un reparto histórico, usá su comprobante.

La vista presenta el equipo y los resúmenes de cada semana como tarjetas con bordes, fondos y campos coherentes con el tema claro u oscuro. Este ajuste visual no altera el cálculo ni el flujo de guardado.

## Área de prueba

El área de prueba incluye un período con efectivo ficticio y horas importadas de los turnos de prueba. Confirmar o marcar pagado allí no afecta ningún registro real. Ver [Datos de prueba](../datos-prueba/README.md) para el flujo y la separación de datos.

La tabla de horas se monta en
[`CashTipHoursTable.tsx`](../../../frontend/src/CashTipHoursTable.tsx) con un
índice por empleado y fecha. Los totales se muestran en
[`CashTipWeeklySummary.tsx`](../../../frontend/src/CashTipWeeklySummary.tsx);
la pantalla conserva las peticiones y el flujo de confirmación.
