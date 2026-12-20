# Dashboard de Bar Management

## Código y origen

[`Dashboard.tsx`](../../../frontend/src/Dashboard.tsx) presenta tarjetas y gráficos Recharts en `/`. [`App.tsx`](../../../frontend/src/App.tsx) solicita `api.dashboard()` y pasa el resultado junto al catálogo. [`ApiController.java`](../../../src/main/java/com/barstock/api/ApiController.java) delega `GET /api/dashboard` en [`DashboardQuery`](../../../src/main/java/com/barstock/service/DashboardQuery.java), que lee productos, facturas y reportes de ventas. No hay una tabla propia del dashboard.

```mermaid
flowchart LR
  A[(products)] --> D[DashboardQuery.read]
  B[(supplier_invoices)] --> D
  C[(sales_reports APPLIED)] --> D
  D --> E[GET /api/dashboard: métricas y comparaciones]
  E --> F[App.reload]
  F --> G[Dashboard: tarjetas y gráficos]
```

El backend calcula valor e ingreso potencial del inventario con la cantidad valorizable, costo y precio de los productos; marca stock bajo comparando saldo con mínimo. Para día, semana y mes compara ventas **estimadas** a partir de reportes `APPLIED` con compras de facturas fechadas en cada período. Los períodos usan `Europe/Dublin`; las ventas de reportes de varios días se distribuyen proporcionalmente para la comparación. Un reporte aplicado contribuye solo si todas sus líneas tienen una cantidad válida y cada consumo positivo tiene precio histórico capturado. Un precio explícito de cero y un reporte sin consumo son válidos. El servidor descarta el subtotal completo si hay una línea inválida o un reporte previo sin precio: no usa precios actuales ni sustituye por cero. Registra el identificador descartado y devuelve `excludedSalesReportCount` por rango, separado de `appliedReportCount`. El frontend selecciona el período y dibuja los valores recibidos; cambiar la vista no escribe datos. Cambios en stock, facturas o ventas se reflejan tras `App.reload`. Las métricas mostradas no incluyen gastos operativos ni cierre de caja.

## Presentación

El dashboard muestra los cuatro indicadores de inventario en una banda encima de la comparación de ventas y compras. Los gráficos, sus etiquetas y las advertencias de stock usan los colores del tema activo. No cambian los períodos ni los cálculos.

## Área de prueba

Los indicadores y las comparaciones de ventas y compras se calculan con ejemplos del esquema de prueba cuando esa área está activa. Ver [Datos de prueba](../datos-prueba/README.md) para el flujo y la separación de datos.

En las comparaciones de ventas, la interfaz muestra los reportes excluidos
por separado para ambos períodos y no presenta el cambio porcentual como
completo si falta alguno. La vista de compras no se ve afectada.
