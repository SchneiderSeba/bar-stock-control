# BarStock · Revisión técnica y de negocio del MVP

20 de diciembre de 2026 · [Versión revisada, fcab9b7](https://github.com/SchneiderSeba/bar-stock-control/tree/fcab9b7) · [Mapa de módulos](modules/README.md)

**Decisión recomendada.** Mantener una aplicación y una base PostgreSQL por instalación durante el piloto de un bar. El valor diferencial está en conciliar compras, consumo y horas con un cierre que el encargado pueda explicar. Antes de ampliar el piloto daría prioridad a la exactitud del dinero, la estabilidad del histórico y la recuperación de datos.

Supongo un local, una caja en euros, calendario de Dublín y personal de confianza con responsabilidades distintas. Si la próxima venta es a un segundo negocio independiente, separar sus datos y accesos pasa al primer puesto. El espacio de demostración es un entorno de ejemplos compartido entre administradores.

**Cómo leer el informe.** P0 bloquea el uso señalado con dinero o datos reales. P1 corresponde al siguiente ciclo del piloto. P2 depende de una medición o necesidad comercial. «Observado» indica evidencia en el código. Las estimaciones de impacto y los objetivos de aceptación son propuestas. Las referencias de línea corresponden al commit indicado.

## 1. Hallazgos que afectan al cierre del bar

| Prioridad | Hallazgo | Evidencia | Decisión |
| --- | --- | --- | --- |
| P0 | El reparto puede confirmar más efectivo del disponible | Reproducido en H2 | Corregir antes de pagar con la cifra propuesta |
| P1 | La suma de líneas puede diferir del total de factura | Reproducido en H2 | Definir un solo criterio de redondeo antes de conciliar compras |
| P1 | Los importes de un reparto ya pagado se recalculan | Lectura del modelo y del controlador | Preservar el histórico antes de cambiar el algoritmo |
| P1 | El coste pasado varía al modificar tarifas y se puede ocultar un coste desconocido | Lectura del frontend y entidades | Identificar estimaciones y guardar la tarifa aplicada |
| P1 | Cambiar el formato de un producto puede reinterpretar existencias | Lectura de las rutas de edición y valoración | Restringir el cambio o crear una presentación nueva |

### Propinas · el sistema aceptó un remanente negativo

**Caso reproducido.** En una semana con 99,99 € asigné 5, 6 y 6 horas a tres empleados de sala y 8 horas a uno de cocina. El resultado al confirmar fue `CONFIRMED`, sala 84,99 €, cocina 15,00 €, pago 100,00 € y remanente −0,01 €. Con billetes de 5 €, el máximo repartible son **95 €** y deben quedar **4,99 €**.

[TipController:89–111](../src/main/java/com/barstock/api/TipController.java#L89) redondea las cuotas de sala a céntimos antes de calcular los billetes. Salen 25, 30 y 30 €, que ya suman 85 €. El límite de efectivo se comprueba al añadir billetes extra, cuando las bases ya excedieron el presupuesto. [La confirmación](../src/main/java/com/barstock/api/TipController.java#L71) acepta el cálculo si no hay errores de reparto.

**Corrección propuesta.** Para borradores, calcular las bases de billetes directamente sobre la proporción sin redondear a céntimos antes de truncar. Repartir los billetes restantes por resto, horas e ID como hoy. Separar el importe mostrado de la cuota usada para ordenar. Antes de confirmar, exigir pagos no negativos, múltiplos de cinco, suma de pagos más remanente igual a caja y remanente entre 0 inclusive y 5 exclusivo para semanas válidas. Probar también 0 €, 4,99 €, 5 €, empates y equipos sin horas.

**Orden de despliegue.** [TipPeriod](../src/main/java/com/barstock/model/TipPeriod.java#L7) guarda fecha y estado. [TipController:71–85](../src/main/java/com/barstock/api/TipController.java#L71) vuelve a calcular el reparto al consultarlo. Primero conservar el desglose de períodos cerrados, con empleado, equipo, semana, importe, remanente y versión de regla. Si ya hay pagos, contrastarlos con el comprobante real. Una reconstrucción calculada debe identificarse como tal. Después cambiar el cálculo de borradores. Reabrir un período pagado tras el despliegue debe mostrar los mismos importes históricos.

### Facturas · dos líneas suman 3,02 € y la cabecera dice 3,01 €

**Caso reproducido.** Registré dos líneas del mismo producto, cada una de 0,5 unidades a 3,01 €. Cada producto aritmético es 1,505 €. Tras volver a consultar la factura en H2, cada línea valía 1,51 €, pero el total guardado era 3,01 €.

[ApiController:162–175](../src/main/java/com/barstock/api/ApiController.java#L162) suma antes de ajustar la escala. [SupplierInvoiceItem:17–19](../src/main/java/com/barstock/model/SupplierInvoiceItem.java#L17) y [SupplierInvoice:20](../src/main/java/com/barstock/model/SupplierInvoice.java#L20) persisten importes a dos decimales. [Invoices:25–26](../frontend/src/Invoices.tsx#L25) calcula su propia vista previa.

Acordar con el encargado si manda el total del proveedor o el redondeo por línea. Para el MVP propongo redondear cada línea explícitamente, sumar las líneas persistidas y mostrar como ajuste cualquier diferencia aceptada frente al comprobante. En ese criterio el ejemplo da 3,02 € antes de ajustes. Validar escalas de cantidad y coste, usar el mismo criterio en la vista previa y probar alta, relectura y dashboard en PostgreSQL. Evitar reescribir facturas antiguas sin conciliarlas.

### Coste de personal y unidades · proteger el significado histórico

- [GeneralDashboard:19–20](../frontend/src/GeneralDashboard.tsx#L19) y [GeneralShifts:23](../frontend/src/GeneralShifts.tsx#L23) multiplican horas por la tarifa vigente y usan cero si falta. El dashboard advierte sobre tarifas incompletas en la semana actual. Una subida de 15 a 17 €/h cambia una semana anterior de 10 h de 150 a 170 €. Hoy es una estimación a tarifa actual. Mostrar «parcial» en cada período afectado, distinguir cero de desconocido y capturar la tarifa al cerrar la semana si se necesita comparar costes históricos. No inventar tarifas para el pasado.
- [ApiController:236–243](../src/main/java/com/barstock/api/ApiController.java#L236) permite editar unidad y capacidad. [Product:74–75](../src/main/java/com/barstock/model/Product.java#L74) divide litros por capacidad para valorar barriles. Con 30 L en stock, pasar de 30 a 50 L cambia de 1 a 0,6 barriles equivalentes aunque no haya movimiento. Bloquear cambios incompatibles con saldo o historial y ofrecer otra presentación con SKU propio. Probar que una edición descriptiva mantiene saldo y valoración.

## 2. Seguridad defensiva y continuidad

**Condición crítica para usar datos reales.** La [documentación de plataforma](modules/plataforma/README.md) define cuentas que comparten los datos de un bar. El dueño debería aprobar por escrito quién puede incorporarse, leer tarifas y contactos, corregir existencias, confirmar y marcar pagos. La base para el piloto sería alta por invitación o aprobación, permisos por operación comprobados en servidor y una vista de empleados limitada a los campos que necesita cada tarea. Si se ofrece una demo pública, usar solo información ficticia y mantenerla separada del negocio. La configuración efectiva del despliegue no se verificó.

| Control que conservar | Evidencia en el repositorio | Prueba de aceptación propuesta |
| --- | --- | --- |
| Sesión, protección CSRF, contraseñas y administración | [SecurityConfig.java](../src/main/java/com/barstock/config/SecurityConfig.java#L19), [AuthProductIntegrationTests](../src/test/java/com/barstock/AuthProductIntegrationTests.java#L24) y [application.yml](../src/main/resources/application.yml#L15) incluyen BCrypt, sesión, controles de rol, cookie HttpOnly/SameSite y límites de carga | Matriz en CI por rol y operación con resultados permitidos y denegados. Verificar expiración, revocación y cookie segura en el entorno HTTPS de pruebas. |
| Separación entre demo y operación | [TestWorkspaceIntegrationTests](../src/test/java/com/barstock/TestWorkspaceIntegrationTests.java#L29) cubre acceso administrativo, generación repetida, limpieza y conservación de registros habituales | Repetir en PostgreSQL con dos sesiones simultáneas y comprobar saldos antes y después de limpiar la demo. |
| Trazabilidad y recuperación | [StockMovement](../src/main/java/com/barstock/model/StockMovement.java#L11) registra motivo, referencia y fecha. [TipPeriod](../src/main/java/com/barstock/model/TipPeriod.java#L10) conserva inicio y estado | Registrar actor, instante y referencia de ajuste, confirmación y pago. Restaurar una copia en una base aislada y conciliar una factura, un saldo y un reparto cerrado. Acordar cuántas horas de datos se pueden perder y cuánto puede durar la recuperación. |

El alcance de seguridad es una revisión de controles y pruebas existentes. No incluye búsqueda de vulnerabilidades explotables, pruebas contra el servicio publicado, inspección de secretos ni auditoría de dependencias. **La ausencia de vulnerabilidades críticas no queda certificada.** Para el mantenimiento incorporaría revisión automática de avisos de dependencias, actualización ensayada y un responsable de seguimiento.

## 3. Rendimiento y eficiencia

La mejor primera optimización es dejar de pedir datos que la pantalla no usa. Los recuentos siguientes son llamadas visibles en código. La cantidad real de SQL y la latencia dependen de Hibernate, del volumen y del entorno.

| Prioridad y recorrido | Evidencia e impacto | Cambio mínimo y cómo medirlo |
| --- | --- | --- |
| P1 · Abrir Turnos | [App.tsx:45–48](../frontend/src/App.tsx#L45) carga productos, proveedores, facturas y dashboard al montar el contenedor incluso para General. [GeneralShifts:19–20](../frontend/src/GeneralShifts.tsx#L19) pide sus tres recursos. | Separar carga de Bar y General. Al entrar directamente al calendario comprobar en red que desaparecen las cuatro peticiones de Bar y que cambiar de sección carga el catálogo cuando toca. |
| P1 · Dashboard de Bar | [ApiController:188–231](../src/main/java/com/barstock/api/ApiController.java#L188) evalúa seis ventanas. Cada una pide los reportes aplicados y todas las facturas. Además lee facturas para el total global. Son seis búsquedas de reportes y siete de facturas. Se vuelven a analizar líneas JSON. | Consultar una vez los reportes que se solapan con el intervalo total, leer cada JSON una vez y acumular las seis ventanas. Sumar compras por fecha en SQL y mantener aparte el total histórico. Comparar ambos resultados al cambiar de mes, año y semana. |
| P1 · Editar propinas | [TipController:48,84](../src/main/java/com/barstock/api/TipController.java#L48) construye cada detalle con dos lecturas adicionales por período. Con 26 períodos son 53 llamadas a repositorios como mínimo. [CashTipPayout:15–19](../frontend/src/CashTipPayout.tsx#L15) recarga equipo e historial tras guardar una celda aunque recibe la vista actualizada. | Usar la respuesta del guardado para reemplazar el período por ID. Después separar lista breve y detalle seleccionado. Medir llamadas y bytes por edición con 1 y 26 períodos. |
| P2 · Catálogo y facturación | [ApiController:120–123](../src/main/java/com/barstock/api/ApiController.java#L120) recorre todas las líneas y fuerza la carga de códigos. [Product:11–32](../src/main/java/com/barstock/model/Product.java#L11) tiene códigos EAGER e imagen binaria. Excluir un campo del JSON no evita necesariamente leerlo de la base. | Proyección de cabeceras paginadas y detalle bajo demanda. Medir SQL, bytes y memoria antes de mover imágenes a otro almacenamiento. |
| P2 · Aplicar ventas | [SalesReportController:347–368](../src/main/java/com/barstock/api/SalesReportController.java#L347) ordena, bloquea y refresca todo el catálogo. Busca dos veces la primera línea de cada producto. El bloqueo también protege la comprobación global de solapamiento. | Primero indexar líneas por producto en memoria. Si hay esperas medidas, serializar la validación del período por local y bloquear en orden solo los productos afectados. Probar dos reportes solapados con productos distintos y dos operaciones sobre el mismo producto antes de reducir bloqueos. |

Medir en una réplica de pruebas con datos ficticios representativos del piloto y con diez veces ese volumen. Registrar SQL por acción, bytes, mediana, percentil 95 y esperas de bloqueo. Mantener el mismo conjunto de datos antes y después. Si las consultas ya cumplen los tiempos acordados, posponer cachés y colas.

### Estado de implementación

- ✅ **Turnos y navegación:** cada ruta carga los recursos que necesita. El calendario ya no solicita catálogo, proveedores, facturas ni métricas de Bar.
- ✅ **Dashboard de Bar:** una consulta proyecta solo los reportes aplicados que pueden entrar en las seis ventanas; se interpreta cada JSON una vez. PostgreSQL suma compras por fecha y conserva el total histórico separado. La valoración del catálogo lee campos escalares, sin fotos ni asociaciones. Las ventanas y su prorrateo no cambian.
- ✅ **Propinas:** la lista devuelve cabeceras; se consulta el detalle de la semana seleccionada. Confirmar, pagar, importar o editar reemplaza el resultado visible con la respuesta de escritura. El Dashboard General conserva su API previa.
- ✅ **Catálogo y facturación:** las listas de productos y facturas cargan páginas de 25 cabeceras. Los SKU asociados y el historial de un producto se consultan en su ficha; las líneas de factura solo al expandirla. La factura nueva pide las opciones del proveedor al seleccionarlo.
- ✅ **Ventas:** las deducciones se indexan por producto y se reusa la lectura del JSON para responder. El bloqueo global se obtiene en orden y en una sola consulta antes de leer versiones vigentes, evitando que una espera termine en un error de versión. Las dos carreras (períodos solapados con productos distintos y períodos distintos con stock compartido) tienen pruebas. No se restringe el alcance del bloqueo sin medir las esperas representativas del piloto.

**Mediciones locales, no de producción.** Las comparaciones mantienen los mismos datos sintéticos antes y después. Los tiempos dependen del entorno y no incluyen una red real. El benchmark del dashboard aisló reportes y compras antes de conectar la proyección del catálogo.

| Acción | Datos de prueba | Antes → después |
| --- | --- | --- |
| Propinas, abrir una semana | 1 período, 5 empleados × 14 días | 4 → 5 consultas SQL; 5.752 → 5.802 bytes JSON |
| Propinas, abrir una semana | 26 períodos, 5 empleados × 14 días por período | 54 → 5 consultas SQL; 132.844 → 7.094 bytes JSON |
| Propinas, recarga adicional por edición | 1 / 26 períodos | 4 / 54 consultas SQL → 0; la escritura y su respuesta se conservan |
| Dashboard, GET | 62 reportes y 248 facturas | Mediana 11,15 → 17,97 ms; p95 32,40 → 29,21 ms |
| Dashboard, GET | 620 reportes y 2.480 facturas | Mediana 72,31 → 36,25 ms; p95 97,49 → 70,80 ms; mismo JSON |
| Dashboard, GET integrado con catálogo | 40 productos, 30 facturas y 21 reportes | 44 → 7 sentencias en PostgreSQL; mediana 19,5 → 10,0 ms; p95 32,1 → 18,5 ms |
| Dashboard, GET integrado con catálogo | 400 productos, 300 facturas y 210 reportes | 404 → 7 sentencias en PostgreSQL; mediana 81,9 → 7,6 ms; p95 104,7 → 20,6 ms; JSON idéntico |
| Catálogo / facturas, primera página | 20 productos y 20 facturas | 26 → 1 / 21 → 1 consultas SQL; 12.029 → 5.601 / 29.333 → 3.248 bytes JSON |
| Catálogo / facturas, primera página | 200 productos y 200 facturas | 206 → 1 / 201 → 1 consultas SQL; 105.239 → 5.905 / 296.195 → 4.126 bytes JSON; p95 149,20 → 3,43 / 107,90 → 2,10 ms |
| Ventas, aplicar | 100 productos, 5 afectados | 318 → 20 sentencias SQL; mediana 56,47 → 16,35 ms; p95 167,23 → 27,40 ms |
| Ventas, aplicar | 1.000 productos, 5 afectados | 3.018 → 20 sentencias SQL; mediana 350,97 → 23,52 ms; p95 538,05 → 35,09 ms |

El ensayo integrado del dashboard usó HTTP local, PostgreSQL 17.6, 5 calentamientos y 30 mediciones por versión; las sentencias se cuentan con `pg_stat_statements`. En el dashboard aislado se cambiaron 7 consultas por 8; la mejora es que deja de cargar todas las entidades de reportes y facturas, no reducir el número de consultas de ese experimento. En el caso de 200 registros, la asignación mediana de memoria en el hilo de la petición (no el consumo total del servidor) bajó de 9,45 a 0,22 MB para catálogo y de 17,00 a 0,18 MB para facturas. Las páginas devuelven menos filas por diseño. No se cambiaron cachés, colas, almacenamiento de imágenes ni el aislamiento de datos; quedan sin medir las esperas de bloqueo del piloto.

## 4. Legibilidad, duplicación y responsabilidades

Mantendría el monolito y separaría por casos de uso dentro del mismo proyecto. [ShiftController](../src/main/java/com/barstock/api/ShiftController.java#L15) ya ofrece un ejemplo pequeño de contrato de entrada y salida explícito. Para operaciones CRUD sencillas es suficiente.

| Prioridad | Dónde se complica el cambio | Refactorización acotada |
| --- | --- | --- |
| P0 junto al arreglo de propinas | [TipController:83–114](../src/main/java/com/barstock/api/TipController.java#L83) mezcla consultas, dos semanas, mapas de arrays, elegibilidad, redondeo y respuesta web. | Extraer una función pura de reparto semanal con entradas y resultado con nombres. Mantener la transacción y la transición de estado en el servicio de cierre. Probar céntimos y reparto sin arrancar Spring. |
| P1 | [TipController:38–46](../src/main/java/com/barstock/api/TipController.java#L38) y [GeneralLaborController:19–28](../src/main/java/com/barstock/api/GeneralLaborController.java#L19) repiten la protección de nombre y equipo de empleados con repartos cerrados. Recorren períodos y sus horas. | Un servicio de empleados con una consulta de existencia por empleado y estado. Conservar los dos contratos mientras haya clientes. Probar que una edición parcial conserve teléfono, sector y tarifa. |
| P1 | [ApiController:125–231](../src/main/java/com/barstock/api/ApiController.java#L125) combina recepción, catálogo, movimientos y comparaciones. La conversión de barriles se repite al actualizar saldo y movimiento. | Extraer recepción en una transacción. Calcular una sola cantidad recibida y reutilizarla en saldo y movimiento. Separar consulta del dashboard. Comprobar que una línea inválida revierte toda la factura. |
| P1 | [SalesReportController:61–165](../src/main/java/com/barstock/api/SalesReportController.java#L61) y [207–304](../src/main/java/com/barstock/api/SalesReportController.java#L207) mezclan lectura CSV, correspondencias, recetas, conversión y persistencia. [MenuRecipeController:25](../src/main/java/com/barstock/api/MenuRecipeController.java#L25) también interpreta ingredientes. | Mantener lectores distintos para CSV y Product Mix. Hacer que ambos produzcan consumos normalizados. Compartir la conversión y la captura de precios. Separar previsualización y aplicación transaccional. Probar una venta directa y una receta que consuman el mismo producto. |
| P1 | [GeneralShifts:21–25](../frontend/src/GeneralShifts.tsx#L21) captura el error al guardar y después cierra el editor igualmente. También trata igual un fallo de escritura y uno de recarga. | Conservar el formulario si se rechaza el guardado. Si se guardó pero falló la consulta, reintentar solo la lectura. Mostrar el resultado en el modal y probar ambos casos. |
| P1 | [CashTipPayout:19](../frontend/src/CashTipPayout.tsx#L19) contiene 3.966 caracteres en una línea. [Invoices](../frontend/src/Invoices.tsx) alcanza 5.735. Se mezclan JSX, reglas, peticiones y recorridos por celda. | Formatear los archivos que se vayan a tocar en un cambio separado. Extraer tabla de horas, resumen semanal y editor de línea de factura. Preparar un mapa de horas por empleado y día en vez de buscar en el array por celda. |
| P2 | [GeneralShifts:7–11](../frontend/src/GeneralShifts.tsx#L7) y [GeneralDashboard:9–11](../frontend/src/GeneralDashboard.tsx#L9) repiten fechas. El primero duplica carga inicial y recarga. [ApiController:131,194](../src/main/java/com/barstock/api/ApiController.java#L131) combina fecha del servidor y Dublín. | Un único calendario comercial por capa. Inyectar un reloj en Java y compartir utilidades de fecha y coste en el frontend. Probar medianoche de verano, domingo/lunes, cambio de año y objetivo cero frente a objetivo ausente. |

**Simplificación adicional.** [ApiController:218–228](../src/main/java/com/barstock/api/ApiController.java#L218) omite excepciones al interpretar reportes antiguos. Una cifra parcial puede parecer completa. Calcular el subtotal por reporte antes de acumularlo, registrar su identificador si falla y mostrar cuántos reportes quedaron fuera. Aplicar una política explícita para los registros antiguos sin precio capturado.

### Estado del apartado 4

- ✅ **Propinas:** cálculo semanal puro y cierre transaccional con desglose versionado. Los repartos antiguos sin desglose se indican como reconstruidos.
- ✅ **Empleados:** un servicio protege nombre/equipo de repartos cerrados, conservando el contrato reducido de Propinas y los datos de la ficha.
- ✅ **Facturas y dashboard:** recepción transaccional, una cantidad de stock por línea y consulta del dashboard separada.
- ✅ **Ventas y recetas:** lectores separados, consumo y precio capturado comunes, y aplicación independiente de la vista previa.
- ✅ **Turnos:** se diferencia un guardado rechazado de una recarga fallida; tras un guardado confirmado, solo se reintenta la lectura.
- ✅ **Interfaz:** formateo separado; tabla de horas indexada, resumen semanal y editor de líneas de factura como componentes independientes.
- ✅ **Calendario y coste:** calendario comercial de Dublín por capa, reloj inyectable y objetivos de 0 h diferenciados de objetivos ausentes.
- ✅ **Reportes históricos:** se descarta el subtotal completo si hay datos inválidos o falta el precio histórico; el dashboard muestra los reportes excluidos.

Los demás apartados contienen propuestas y pruebas de aceptación independientes.

## 5. Base de datos e infraestructura

### Estado de implementación

- ✅ Catálogo, facturas e inventario: se conservan unicidad, versión y snapshots; la migración prepara los códigos de proveedor inequívocos sin quitar el campo legado. El costo registrado por última recepción y el promedio de compras se muestran por separado. Los movimientos nuevos guardan su unidad y se concilian cuando existe un saldo inicial verificable; un dato histórico desconocido no se sustituye por cero.
- ✅ Ventas: se conserva la evidencia CSV/JSON y la receta histórica. La migración audita referencias y protege las nuevas con una FK; no corrige huérfanos inventando vínculos. La normalización de ingredientes queda fuera hasta que haya una consulta que la justifique.
- ✅ Jornadas y propinas: se mantiene empleado + fecha y la separación entre objetivos, turnos y reparto. La creación concurrente de quincenas se coordina en la base; edición y confirmación usan el bloqueo del período.
- ✅ Infraestructura: Flyway, índices candidatos, inventario del esquema y coordinación PostgreSQL de la demo preparados. El [procedimiento de activación](../database/postgresql/README.md) mantiene una réplica y exige validar una copia anonimizada de producción antes de activar las migraciones versionadas. Activación pendiente; no se modifica la configuración de Railway.

### Modelo de datos (evaluación original)

| Entidades y relaciones | Evaluación y propuesta |
| --- | --- |
| [Product](../src/main/java/com/barstock/model/Product.java#L11), [ProductSupplierSku](../src/main/java/com/barstock/model/ProductSupplierSku.java#L7), Supplier | Conservar la unicidad proveedor + SKU y el control de versión del producto. Coexisten proveedor directo y lista de códigos. [toProduct](../src/main/java/com/barstock/api/ApiController.java#L245) limpia el directo al recibir la lista. Medir registros antiguos y migrarlos antes de retirarlo. Si representa al proveedor preferido, nombrarlo así y exigir que pertenezca a la lista. |
| SupplierInvoice → líneas → Product y StockMovement | Conservar número único por proveedor, coste y SKU históricos. Separar el coste de la última compra de la valoración promedio. [ApiController:171](../src/main/java/com/barstock/api/ApiController.java#L171) sustituye el coste al recibir, incluso al cargar una compra atrasada. Decidir si se quiere última recepción, última fecha de factura o promedio. Añadir unidad histórica al movimiento y conciliar saldo inicial + movimientos con saldo actual. |
| [SalesReport](../src/main/java/com/barstock/model/SalesReport.java#L7), [MenuRecipe](../src/main/java/com/barstock/model/MenuRecipe.java#L8), [SalesRecipeLink](../src/main/java/com/barstock/model/SalesRecipeLink.java#L8) | Conservar CSV y JSON como evidencia de la importación. El vínculo de receta es un ID escalar. Validar referencias históricas y añadir FK si todas corresponden al catálogo. Si se necesita consultar qué consume cada receta, normalizar primero ingredientes activos con receta, producto, ml positivos y unicidad del par. No reconstruir ventas anteriores con la receta actual. |
| [ShiftEntry](../src/main/java/com/barstock/model/ShiftEntry.java#L7), [LaborTarget](../src/main/java/com/barstock/model/LaborTarget.java#L7), TipEmployee | Una entrada por empleado y día funciona para totales. No representa dos franjas ni distingue planificación y horas trabajadas. Conservar la clave actual hasta que se necesite registrar entradas y salidas. Separar objetivos por período de las horas reales. Mantener equipo de propinas y sector laboral como conceptos distintos. |
| TipPeriod → TipDay y TipHours → TipEmployee | Mantener separada la copia de horas del reparto para respetar correcciones. [TipController:49–52](../src/main/java/com/barstock/api/TipController.java#L49) busca solapes en memoria. Una fecha inicial única no excluye dos quincenas con una semana común. Serializar creación y cierre por local o usar restricción de rangos en PostgreSQL. Probar creación concurrente y edición simultánea con confirmación. Riesgo inferido, sin prueba concurrente. |

### Evolución segura del esquema (plan original)

**P1.** [application.yml](../src/main/resources/application.yml#L10) usa actualización automática de esquema en H2 y PostgreSQL. [bar_stock.sql](../database/bar_stock.sql#L1) contiene sintaxis MySQL y [los scripts históricos](../database/migrations) llegan a 006. El esquema efectivo de producción requiere verificación. Evitar ejecutar esos scripts directamente en PostgreSQL.

1. Obtener la estructura de una copia de PostgreSQL, compararla con JPA y documentar diferencias de claves, escalas, nulos e índices. Ensayar restauración antes del primer cambio.
2. Adoptar una sola herramienta de migraciones versionadas. Probar desde base vacía y desde una copia anonimizada. Después pasar la aplicación a validación de esquema. Incluir el inicializador independiente de [barstock_demo](../src/main/java/com/barstock/demo/WorkspaceDataSource.java#L51) y su limpieza en cada cambio.
3. Evaluar índices con planes reales. Candidatos por consulta: movimientos por producto, fecha e ID descendentes, turnos por fecha y empleado, facturas por fecha, reportes por estado y rango. La clave actual de turnos empieza por empleado. Evitar índices redundantes y medir también el coste de escribir.
4. Mantener un proceso de aplicación durante el piloto. [WorkspaceDataSource:22–24,76–86](../src/main/java/com/barstock/demo/WorkspaceDataSource.java#L22) coordina la demo con un bloqueo local al proceso. Antes de añadir réplicas, coordinar generación y borrado en la base y comprobar el comportamiento de las sesiones entre instancias.

## 6. IA con utilidad medible

El primer experimento sería **reducir las correcciones manuales de facturas**. [Invoices:41–57](../frontend/src/Invoices.tsx#L41) ya ejecuta OCR bajo demanda en el navegador, interpreta texto y marca baja confianza. Aprovechar esa base y medir el tiempo actual antes de incorporar otro proveedor.

| Orden | Flujo y datos mínimos | Control y métrica para continuar |
| --- | --- | --- |
| 1 · Asistente de facturas | Resolver primero proveedor + SKU exactos. Para líneas inciertas, comparar descripción, formato y capacidad con candidatos activos del proveedor. Mostrar hasta tres sugerencias con texto original, coincidencias y diferencias. | El encargado confirma cantidades, precios y producto. El servidor valida el borrador por la ruta existente. Comparar tiempo por factura, correcciones por 100 líneas y coste por documento en un lote revisado a mano. |
| 2 · Correspondencias de ventas | En Product Mix, sugerir recetas para nombres nuevos del TPV a partir de alias confirmados. Empezar por normalización de texto y similitud simple. Probar un modelo solo si quedan muchos casos ambiguos. | Permitir «sin coincidencia». Guardar solo la elección confirmada. Medir aceptación, errores y minutos por importación. Nunca descontar stock por una sugerencia. |
| 3 · Reposición | Una vez conciliados consumos y recuentos, estimar demanda por día de semana con historial, plazo de entrega y stock mínimo. Comparar con una media móvil sencilla. | Revisar el pedido antes de enviarlo. Medir días sin stock, exceso y error de previsión. Descartar el modelo si no mejora la regla básica. |

Para el piloto, conservar OCR local como alternativa. Si se evalúa un servicio externo, enviar únicamente los fragmentos necesarios sin contactos, datos bancarios, salarios ni propinas individuales. Tratar el documento como entrada de datos, validar la salida estructurada y ofrecer el flujo manual si el servicio falla. Las reglas de reparto, el cálculo de dinero y los movimientos siguen siendo deterministas.

## 7. Producto y plan de entrega

**Pregunta de negocio prioritaria.** ¿Puede el encargado explicar al cierre cuánto entró, cuánto se consumió y qué diferencia debe investigar? [ApiController:209–231](../src/main/java/com/barstock/api/ApiController.java#L209) estima ventas por consumo y precio y reparte períodos proporcionalmente. El campo `profit` resta compras del período. Si se compran 500 € de bebidas que se venderán el mes siguiente, esas compras reducen el indicador actual aunque sigan en almacén. Evitar presentarlo como margen real. [Dashboard.tsx:50–53](../frontend/src/Dashboard.tsx#L50) ya diferencia ventas estimadas y compras.

| Etapa | Entrega concreta | Criterio de salida |
| --- | --- | --- |
| Antes del próximo reparto real | Conciliar los cierres existentes, corregir billetes y facturas, acordar permisos y comprobar restauración. Añadir los casos de la sección 1 a la suite. | Ningún remanente negativo, cabeceras conciliadas y pagos históricos estables. |
| Próximo ciclo | Cierre diario por fecha comercial con ventas netas reales del TPV, fuente, responsable y diferencia frente a la estimación. Empezar con carga manual o CSV de un único formato. | Un encargado puede cerrar y explicar diferencias. Calcular coste laboral sobre ventas solo con ingresos reales positivos y costes completos del mismo período. |
| Piloto de cuatro semanas | Recuento de los productos de mayor rotación, mermas por motivo y comparación entre stock teórico y físico. Probar sugerencias de factura en paralelo. | Medir minutos de cierre, diferencias en euros, roturas de stock y correcciones. Comparar con la primera semana antes de ampliar alcance. |
| Segundo cliente independiente | Decidir entre instalaciones separadas para pocos clientes o un modelo de organización, local y membresía. En este último, incluir ámbito en consultas, claves únicas, informes y auditoría. | Comprobar separación de datos, exportación y restauración por cliente antes de compartir infraestructura. |

Postergaría microservicios, colas, un almacén analítico y un chatbot generalista. Un trabajo en segundo plano para importaciones se justifica si archivos reales agotan el tiempo de respuesta. Una tabla de consumos normalizada se justifica si el dashboard sigue siendo lento después de filtrar y agregar en origen.

## 8. Verificación y límites

- **Backend.** Maven con H2 en memoria, perfil temporal de revisión. Pasaron 21 pruebas del proyecto y se ejecutaron dos casos de observación adicionales, 23 en total sin errores ni omisiones. Los dos casos temporales comprobaron que las operaciones se completaban y registraron los resultados de la sección 1. No afirmaban que los importes fueran correctos. Se retiraron tras la revisión. Para convertirlos en regresiones, añadir aserciones de negocio a [TipPayoutIntegrationTests](../src/test/java/com/barstock/TipPayoutIntegrationTests.java#L24) e [InvoiceIntegrationTests](../src/test/java/com/barstock/InvoiceIntegrationTests.java#L25).
- **Frontend.** Pasaron seis pruebas de OCR y cuatro de tema con `npm test`. La compilación de producción con `npm run build` terminó con aviso de tamaño. El JavaScript principal midió 774,88 kB antes de comprimir y 223,77 kB con gzip. El archivo WASM de OCR generado ocupa 28,31 MB sin comprimir. Verificar la descarga real en navegador antes de atribuir ese coste a la carga inicial.
- **Entrega.** [Dockerfile](../Dockerfile#L14) empaqueta con pruebas omitidas. En el árbol revisado no se encontró un flujo de GitHub Actions que las ejecute. Incorporar en integración continua las pruebas Java, las de frontend, la compilación y una prueba sobre PostgreSQL desechable. El lockfile y `npm ci` ayudan a reproducir el frontend. Revisar los rangos `latest` y el parche posterior a la instalación de [package.json](../frontend/package.json#L6) al actualizar dependencias.
- **Pendiente de contrastar.** Sin acceso al despliegue, a datos reales ni a planes de consulta de producción. H2 permite observar las rutas de negocio, pero no demuestra la misma escala decimal, concurrencia o rendimiento en PostgreSQL. Las propuestas comerciales requieren validación con el encargado. El entregable es documental y no modifica la aplicación.
