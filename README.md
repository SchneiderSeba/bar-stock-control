# BarStock

La documentación técnica de cada módulo, con flujos de datos de frontend a backend y base de datos, está en [docs/modules/README.md](docs/modules/README.md).

## Interfaz

BarStock adapta la [guía visual de FleetTrack](GUIA_DISENO_FLEETTRACK.md) con una navegación compacta, indicadores integrados y modos oscuro y claro. Cambia el tema desde la cabecera incluso antes de iniciar sesión. En móvil usa el menú superior para moverte entre módulos. Consulta la [documentación de plataforma](docs/modules/plataforma/README.md#diseño-compartido) para mantener los estilos.

## Cash Tip Payout

Después de iniciar sesión, la navegación separa **Bar Management** (inventario, facturas, ventas y usuarios) de **General Management**. Esta última contiene **Cash Tip Payout** en `/general/cash-tips`.

El reparto se organiza en períodos de 14 días que comienzan un lunes. Crea empleados de sala, cocina o manager; registra las propinas en efectivo y las horas de cada día. Cada semana reserva 15 % para cocina y 85 % para sala. Dentro de cada equipo, las horas determinan la proporción. El manager registra horas pero no recibe propinas; su parte se redistribuye entre sala. Los pagos en efectivo se asignan en múltiplos de €5, priorizando los mayores restos, y se muestra el remanente que queda sin asignar. Si hay propinas sin horas elegibles, el período no puede confirmarse.

Un período comienza como `DRAFT`, puede pasar a `CONFIRMED` tras revisar el reparto y luego a `PAID`. Las entradas no se editan tras la confirmación. Los empleados, días, horas y estados se guardan en la base configurada para la aplicación: PostgreSQL con el perfil `postgres`, o H2 temporal en el inicio rápido. La hoja `Costs` y la hoja `Hourly Spread` del Excel de referencia no forman parte de esta sección.

## Dashboard general y turnos

En **General Management → Turnos y horas** se registran las horas reales de cada empleado y día, con una nota opcional. La vista muestra un rango de 14 días y permite corregir un registro existente. Los empleados se administran en Cash Tip Payout. Las horas se guardan en la tabla `shift_entries` y no modifican automáticamente un reparto confirmado.

En un período de Cash Tip Payout que esté en `DRAFT`, **Copiar horas de turnos** lleva al reparto las horas registradas dentro de sus 14 días. Solo rellena celdas que aún no tienen horas en el reparto; conserva las correcciones manuales y puede ejecutarse de nuevo sin duplicar registros. Después se revisa el reparto y se confirma como antes.

**General Management → Dashboard** resume los repartos en borrador, los confirmados pendientes de pago, el efectivo asignado, las horas reales de los últimos 14 días y los empleados con horas. Los enlaces a pendientes abren su período concreto. El cierre de caja no aparece todavía porque ese módulo no está implementado.

API autenticada adicional: `GET /api/general/shifts?startDate=YYYY-MM-DD&endDate=YYYY-MM-DD` (máximo 91 días), `PUT /api/general/shifts` (`employeeId`, `day`, `hours` de 0 a 24 y `note` opcional), y `POST /api/tips/periods/{id}/import-shifts`. Con `ddl-auto: update`, JPA crea la tabla nueva al iniciar la app.

Aplicación para administrar el stock de un bar, los precios de sus productos y las facturas de proveedores. Backend en Java 17 con Spring Boot y frontend en React + TypeScript.

## Comparaciones del dashboard

El dashboard usa Recharts para mostrar dos gráficos comparativos y permite cambiar entre tres períodos, siempre en la zona horaria `Europe/Dublin`:

- **Día:** hoy frente a ayer.
- **Semana:** semana actual, de lunes a domingo, frente a la semana anterior.
- **Mes:** mes calendario actual frente al anterior.

- **Ventas estimadas:** suma el stock descontado por reportes de ventas `APPLIED` multiplicado por el precio de venta que tenía cada producto cuando se cargó el CSV. En los kegs convierte primero los litros vendidos a kegs equivalentes.
- **Compras de stock:** suma el total de todas las facturas recibidas cuya fecha pertenece al período, independientemente de su estado de pago.

Cada gráfico muestra el período anterior, el actual y el cambio porcentual. Solo cuentan reportes aplicados; los reportes listos o rechazados no afectan estadísticas ni stock. Cuando un reporte abarca varios días, su venta se distribuye proporcionalmente para calcular las vistas diaria, semanal y mensual.

Desde esta versión, el precio se guarda dentro de las líneas normalizadas al cargar el reporte, por lo que editar después el precio del catálogo no modifica estadísticas anteriores. Para reportes aplicados antes de esta actualización que no tengan esa captura, se usa el precio actual del producto. Las métricas anteriores de valor, ingreso y beneficio potencial del stock siguen debajo de los gráficos.

[Probar la demo](https://bar-stock-control-production.up.railway.app) · [Repositorio](https://github.com/SchneiderSeba/bar-stock-control)

## Cómo funciona

Las cuentas registradas comparten el inventario del mismo bar. Después de iniciar sesión, puedes:

1. **Dashboard:** consultar el valor del inventario, ingresos potenciales, ganancias potenciales y productos con stock bajo.
2. **Productos:** crear y editar ítems con SKU, nombre, categoría, formato, proveedores y sus SKU, stock mínimo, precio de venta e imagen. Cada ítem nuevo empieza con stock y costo en cero; no se carga cantidad en el catálogo.
3. **Stock:** consultar cantidades, buscar productos y registrar salidas o consumos. Las entradas se registran mediante facturas. Editar el catálogo no modifica el stock ni el costo de compra.
4. **Imágenes:** subir, reemplazar o quitar una imagen desde el formulario de Productos. Se aceptan PNG, JPEG y WebP de hasta 2 MB. Las imágenes se guardan en la base de datos y requieren sesión para consultarlas.
5. **Ajustes:** descontar cantidades con un motivo. El backend registra un movimiento y rechaza ajustes que dejarían stock negativo.
6. **Proveedores:** registrar el nombre comercial, contacto, email, teléfono e identificación fiscal.
7. **Facturas:** registrar una compra con proveedor, número, fecha, estado e importes, manualmente o fotografiando la factura para proponer los datos con OCR. El stock aumenta, el costo de cada producto se actualiza al costo de la compra y se registra un movimiento `PURCHASE`. La operación se ejecuta en una transacción.
8. **Mi cuenta:** cambiar la contraseña o cerrar sesión.
9. **Usuarios** (administrador): consultar las cuentas y sus roles.

Cada producto conserva un **SKU interno**, obligatorio y único en el inventario. Además tiene una lista de **proveedores y SKU del proveedor**: por ejemplo, Guinness puede tener `50055` con un proveedor y `9878` con otro; ambos ingresan al mismo stock. Un mismo proveedor puede tener varios códigos para el mismo ítem, pero cada combinación proveedor + SKU solo puede identificar un producto. Los códigos se guardan como texto y conservan ceros iniciales. En Productos → Editar ítem → Proveedores y sus SKU puedes agregar o quitar esas asignaciones. En Proveedores → Editar proveedor puedes actualizar nombre, contacto, email, teléfono y Tax ID sin cambiar su identidad ni sus relaciones.

### Fotografiar facturas con OCR

En **Facturas → Cargar factura**, selecciona primero el proveedor y pulsa **Tomar foto o elegir imagen**. En móviles, el campo solicita preferentemente la cámara trasera; en escritorio permite elegir una imagen. Se aceptan imágenes de hasta 12 MB.

El frontend usa `runonweb/ocr` con PP-OCRv6 `small`. Los archivos del modelo se sirven desde `/ocr-models` en la misma aplicación para que el navegador no dependa del CORS de Hugging Face. Se descargan en la primera lectura (aproximadamente 31 MB), quedan en la caché del navegador y el reconocimiento se ejecuta localmente mediante WebGPU o WASM. La fotografía no se envía a la API Java ni se guarda en la base de datos. El script `frontend/scripts/patch-runonweb.mjs`, ejecutado por `postinstall`, configura la versión `0.0.1` del paquete para usar esas rutas locales y falla de forma explícita si su fuente cambia.

El parser agrupa los fragmentos OCR por su posición visual, busca el número y la fecha de la factura y relaciona las líneas mediante los SKU configurados para el proveedor o el SKU interno. Cantidad y costo son sugerencias: la foto, el texto reconocido, la fila original y la confianza se muestran para revisión. El usuario puede editar, agregar o quitar líneas. **Nada modifica el stock hasta pulsar “Registrar factura e ingresar stock”**; en ese momento se utiliza el mismo endpoint transaccional de facturas manuales.

La precisión depende de iluminación, enfoque, orientación y estructura de la factura. Si no hay una coincidencia exacta de SKU, la interfaz conserva el texto detectado y permite completar la línea manualmente. Para obtener mejores resultados, fotografía el documento completo, de frente y con los SKU, cantidades y precios legibles.

### Kegs de 50 L, 30 L o 20 L

En **Productos**, al crear o editar un ítem, selecciona **Formato → Keg (stock en litros)** y el tamaño: **50 L keg**, **30 L keg** o **20 L keg**.

- El stock comienza en cero y se recibe al cargar facturas. Stock disponible, stock mínimo y salidas se expresan en **litros**, incluidos saldos parciales (por ejemplo 42.5 L).
- La tabla muestra litros disponibles y su equivalente en kegs: 75 L en un producto de 30 L equivalen a 2.5 kegs.
- Costo y precio de venta se expresan **por keg** del tamaño seleccionado.
- El dashboard calcula el valor como `(litros / tamaño del keg) × precio por keg`; el margen porcentual sigue utilizando los precios por keg.
- En las facturas se ingresan **cantidad de kegs y costo por keg**. Una compra de 2 kegs de 30 L suma 60 L al inventario. Los movimientos de esos productos se guardan en litros.
- Los productos de ejemplo de 50 L pasan de 8 y 5 kegs a 400 y 250 L, respectivamente. Sus mínimos pasan de 3 kegs a 150 L y sus precios se mantienen.

Para una base MySQL anterior, ejecutar una sola vez `database/migrations/004_keg_litres.sql` después de las migraciones que correspondan. Convierte stock, mínimos y movimientos existentes de unidades de keg a litros; conserva precios y líneas de factura. El script infiere 20/30 L del nombre y usa 50 L cuando no encuentra un tamaño: revisa esa asignación antes de ejecutar la conversión. Para instalación nueva, el SQL principal ya incluye tamaños y cantidades en litros.

### Flujo de una entrega

1. Crea el producto en **Productos**. Si es un keg, selecciona 50, 30 o 20 L. El ítem empieza en cero.
2. Ve a **Facturas → Cargar factura**, elige proveedor, número y fecha.
3. Fotografía la factura para proponer sus líneas o selecciona cada ítem manualmente por el SKU del proveedor. Confirma cantidad y costo por unidad/keg y usa **Agregar ítem** cuando sea necesario.
4. Revisa los subtotales, el total y los litros/unidades que se recibirán. Registra la factura.
5. Consulta el stock actualizado y el dashboard. Por ejemplo, 2 kegs de 30 L y 5 botellas ingresan como 60 L y 5 botellas en sus respectivos ítems.

### Qué significan los indicadores

| Indicador | Cálculo |
| --- | --- |
| Valor del stock | Suma de cantidad valorizada × costo actual |
| Ingresos potenciales | Suma de cantidad valorizada × precio de venta |
| Ganancia potencial | Ingresos potenciales − valor del stock |
| Margen de producto | (Precio de venta − costo) / precio de venta × 100 |
| Stock bajo | Cantidad menor o igual al stock mínimo |

Son estimaciones del inventario disponible: no representan ventas realizadas ni beneficio neto. No se incluyen impuestos, gastos operativos ni un módulo de ventas.

### Alcance actual

La interfaz de facturas permite agregar y quitar varias líneas, seleccionando los ítems ya creados, sus cantidades y costos, o partir de sugerencias OCR revisables. Muestra el subtotal, el total y el stock que se recibirá. Se rechazan facturas vacías, cantidades no positivas y números duplicados para el mismo proveedor. Los estados son `PENDING`, `PAID` y `OVERDUE`; todos incrementan el stock al registrar la compra. Los movimientos se almacenan, pero todavía no hay una pantalla de historial. El administrador puede consultar usuarios; no hay gestión de roles desde la interfaz.

## Arquitectura y estructura

En desarrollo, Vite sirve React en el puerto 5173 y reenvía `/api` al backend del puerto 8080. React utiliza rutas relativas y la misma cookie de sesión; no hace falta configurar una URL de API en el frontend.

En Docker y Railway, el frontend compilado se incluye dentro del JAR. Spring Boot sirve tanto las páginas como la API desde un único servicio. Las rutas `/stock`, `/products`, `/suppliers` y `/invoices` se reenvían a `index.html` para que React Router las gestione.

```text
bar-stock-control/
├── frontend/                    # React, TypeScript, Vite y React Router
│   └── src/
│       ├── App.tsx              # Navegación, dashboard, proveedores y facturas
│       ├── Auth.tsx             # Login, registro, cuenta y usuarios
│       ├── Stock.tsx            # Consulta de cantidades y salidas
│       ├── Products.tsx         # Catálogo e imágenes, sin stock inicial
│       ├── Invoices.tsx         # Facturas manuales o fotografiadas con OCR
│       ├── invoiceOcr.ts        # Parser local de metadatos, filas y SKU
│       └── api.ts               # HTTP, cookies de sesión y token CSRF
├── src/main/java/com/barstock/
│   ├── api/                     # Endpoints de negocio y autenticación
│   ├── config/                  # Seguridad, datos de ejemplo y administrador
│   ├── model/                   # Entidades JPA
│   └── repository/              # Acceso a datos con Spring Data JPA
├── src/main/resources/application.yml
├── src/test/                    # Pruebas de integración del backend
├── database/bar_stock.sql       # Instalación nueva en MySQL
├── database/migrations/         # Actualizaciones de una base existente
├── pom.xml                      # Dependencias y compilación Java
└── Dockerfile                   # Compila y empaqueta frontend + backend
```

Las tablas principales son `app_users`, `suppliers`, `products`, `supplier_invoices`, `supplier_invoice_items` y `stock_movements`.

## Requisitos para ejecutarlo en local

- JDK 17 o superior; el contenedor usa Java 17.
- Maven 3.9.x disponible en `PATH` (el repositorio no incluye Maven Wrapper).
- Node.js 22.12 o superior y npm para el frontend.
- Git para clonar el proyecto.
- MySQL 8 y MySQL Workbench solo si quieres datos persistentes.
- Docker con su motor iniciado solo para la opción Docker.

Comprueba las herramientas:

```text
java -version
mvn -version
node --version
npm --version
```

Clona y entra en el proyecto:

```text
git clone https://github.com/SchneiderSeba/bar-stock-control.git
cd bar-stock-control
```

Si ya tienes esta carpeta, empieza directamente dentro de `bar-stock-control`, donde está `pom.xml`.

## Opción 1: inicio rápido con H2 (sin instalar MySQL)

Es la forma más rápida de probar la app. Spring Boot crea las tablas y carga cuatro productos y dos proveedores de ejemplo. H2 funciona en memoria: cuentas, imágenes y cambios se pierden al detener o reiniciar el backend.

### Terminal 1: backend

Desde la raíz del proyecto, en **PowerShell**:

```powershell
$env:ADMIN_EMAIL = "admin@barstock.app"
$env:ADMIN_PASSWORD = Read-Host "Contraseña inicial del admin (12 a 72 caracteres)"
mvn spring-boot:run
```

En **Bash** (Linux/macOS):

```bash
export ADMIN_EMAIL='admin@barstock.app'
read -rsp 'Contraseña inicial del admin: ' ADMIN_PASSWORD; echo
export ADMIN_PASSWORD
mvn spring-boot:run
```

Usa una contraseña de 12 a 72 caracteres; BCrypt también limita a 72 bytes en UTF-8. El administrador se crea al iniciar si su email aún no existe. Si no configuras `ADMIN_PASSWORD`, no se crea un administrador, pero puedes registrar una cuenta normal desde la app. La variable no reemplaza la contraseña de una cuenta existente.

Si reutilizas una terminal configurada para PostgreSQL, elimina `SPRING_PROFILES_ACTIVE` antes de usar H2 (`Remove-Item Env:SPRING_PROFILES_ACTIVE` en PowerShell, `unset SPRING_PROFILES_ACTIVE` en Bash).

### Terminal 2: frontend

Desde otra terminal, entra en la carpeta del proyecto:

```text
cd frontend
npm ci
npm run dev
```

Abre **http://localhost:5173**, inicia sesión con el administrador configurado o pulsa **Crear una cuenta**. La API estará en **http://localhost:8080/api**. El login se mantiene al recargar mientras la sesión siga vigente.

Detén ambos procesos con `Ctrl+C`. Para ejecutar comandos adicionales utiliza otra terminal.

## Opción 2: ejecutar con PostgreSQL persistente

### 1. Crear una base nueva

Inicia PostgreSQL y crea una base vacía llamada `bar_stock`. Por defecto, al iniciar con el perfil `postgres`, Hibernate crea o actualiza las tablas requeridas. Para el modo Flyway y el ensayo de restauración, consultá el [procedimiento PostgreSQL](database/postgresql/README.md).

### 2. Configurar el backend

En **PowerShell**, desde la raíz del proyecto:

```powershell
$env:SPRING_PROFILES_ACTIVE = "postgres"
$env:DATABASE_URL = "jdbc:postgresql://localhost:5432/bar_stock"
$env:PGUSER = "postgres"
$env:PGPASSWORD = Read-Host "Contraseña de PostgreSQL"
$env:ADMIN_EMAIL = "admin@barstock.app"
$env:ADMIN_PASSWORD = Read-Host "Contraseña inicial del admin"
mvn spring-boot:run
```

En **Bash**:

```bash
export SPRING_PROFILES_ACTIVE=postgres
export DATABASE_URL='jdbc:postgresql://localhost:5432/bar_stock'
export PGUSER=postgres
read -rsp 'Contraseña de PostgreSQL: ' PGPASSWORD; echo
export PGPASSWORD
export ADMIN_EMAIL='admin@barstock.app'
read -rsp 'Contraseña inicial del admin: ' ADMIN_PASSWORD; echo
export ADMIN_PASSWORD
mvn spring-boot:run
```

En Railway, el servicio PostgreSQL expone estas variables mediante referencias privadas. La aplicación usa `SPRING_PROFILES_ACTIVE=postgres` y una `DATABASE_URL` JDBC. Los datos permanecen en el volumen administrado de PostgreSQL durante reinicios y despliegues.

### 3. Iniciar React

En otra terminal, ejecuta `npm ci` y `npm run dev` dentro de `frontend`. Abre http://localhost:5173. Los datos de PostgreSQL se conservan al reiniciar; las sesiones requieren volver a iniciar sesión al reiniciar el backend.

### Actualizar una base existente

Haz un respaldo de la base antes de actualizar. Ejecuta los scripts una sola vez según tu versión:

| Estado de la base | Scripts necesarios |
| --- | --- |
| Instalación nueva | Solo `database/bar_stock.sql` |
| Versión original sin usuarios ni imágenes | `002_users_product_images_pul.sql`, después `003_sku_only.sql` y `004_keg_litres.sql` |
| Versión anterior que ya tiene usuarios, imágenes y código PUL | `003_sku_only.sql` y `004_keg_litres.sql` |
| Versión anterior con solo SKU, sin tamaño de keg | `004_keg_litres.sql` |
| Versión actual con SKU y tamaño de keg | Ninguno |

La migración 002 se conserva como parte del historial. La 003 elimina la antigua columna PUL y conserva el SKU y el resto de los datos. No ejecutes estas migraciones después del script de instalación nuevo.

## Opción 3: frontend y backend juntos con Docker

Desde la raíz, con Docker iniciado:

```text
docker build -t barstock .
```

Para iniciar con H2, primero configura `ADMIN_EMAIL` y `ADMIN_PASSWORD` en tu terminal como en la opción 1. Luego:

```text
docker run --rm --name barstock -p 8080:8080 -e ADMIN_EMAIL -e ADMIN_PASSWORD barstock
```

Abre **http://localhost:8080**. No necesitas iniciar Vite por separado. Este contenedor usa H2 en memoria por defecto y pierde sus datos al reiniciar. Se detiene con `Ctrl+C`.

Para usar MySQL desde Docker, configura las seis variables de la opción 2 y pásalas al contenedor:

```text
docker run --rm --name barstock -p 8080:8080 -e SPRING_PROFILES_ACTIVE -e DATABASE_URL -e PGUSER -e PGPASSWORD -e ADMIN_EMAIL -e ADMIN_PASSWORD barstock
```

La base debe estar creada antes de iniciar. Dentro del contenedor, `localhost` apunta al propio contenedor. En Docker Desktop, usa `host.docker.internal` en `DATABASE_URL` si PostgreSQL está en tu computadora; si está en otro contenedor, usa su nombre en una red Docker compartida.

## Variables de entorno

| Variable | Función / valor predeterminado |
| --- | --- |
| `SPRING_PROFILES_ACTIVE` | `postgres` para PostgreSQL; sin definir utiliza H2 |
| `BARSTOCK_VERSIONED_SCHEMA` | Opcional; `true` activa Flyway y la validación del esquema PostgreSQL tras un ensayo de restauración. Por defecto, `false`. |
| `DATABASE_URL` | URL JDBC de PostgreSQL, por ejemplo `jdbc:postgresql://host:5432/bar_stock` |
| `PGUSER` | Usuario de PostgreSQL |
| `PGPASSWORD` | Contraseña de PostgreSQL |
| `ADMIN_EMAIL` | Email del administrador inicial; predeterminado `admin@barstock.app` |
| `ADMIN_PASSWORD` | Contraseña para crear el administrador inicial; sin valor no se crea |
| `SERVER_PORT` | Puerto del backend local; predeterminado 8080 |
| `PORT` | Puerto utilizado por el comando de inicio del contenedor; predeterminado 8080 |
| `SERVER_SERVLET_SESSION_COOKIE_SECURE` | `true` en HTTPS; no activarlo en desarrollo HTTP |

Las variables de PowerShell y Bash solo afectan a esa terminal y a sus procesos hijos. Spring Boot no lee automáticamente un archivo `.env` en este proyecto. No subas contraseñas al repositorio.

## Autenticación y API

La autenticación utiliza Spring Security, contraseñas BCrypt y sesión HTTP con cookie HttpOnly y SameSite=Lax. La sesión vence tras 8 horas de inactividad. Los registros públicos obtienen siempre rol `USER`; la lista de usuarios exige rol `ADMIN`.

La API de negocio y las imágenes requieren login. `/api/health`, registro, login y obtención del token CSRF son públicos. Las operaciones de escritura, incluidos login y registro, requieren un token CSRF. El cliente en `frontend/src/api.ts` obtiene ese token y adjunta su cabecera automáticamente.

Para usar Postman u otro cliente: llama a `GET /api/auth/csrf`, conserva la cookie y envía el valor `token` en la cabecera indicada por `headerName` al hacer la siguiente operación de escritura. Conserva también la cookie que devuelve el login.

| Método y ruta | Uso |
| --- | --- |
| `GET /api/health` | Estado del backend |
| `GET /api/auth/csrf` | Token para formularios |
| `POST /api/auth/register` | Registro: nombre, email y contraseña |
| `POST /api/auth/login` | Login: email y contraseña |
| `GET /api/auth/me` | Usuario de la sesión |
| `POST /api/auth/logout` | Cerrar sesión |
| `POST /api/auth/password` | Cambiar contraseña actual |
| `GET /api/admin/users` | Lista de usuarios, solo administrador |
| `GET /api/dashboard` | Indicadores del inventario |
| `GET, POST /api/products` | Listar o crear productos |
| `POST /api/products/bulk` | Crear hasta 100 productos para un mismo proveedor en una operación atómica |
| `PUT /api/products/{id}` | Editar producto |
| `POST /api/products/{id}/adjust` | Registrar salida (cantidad negativa) |
| `GET, POST, DELETE /api/products/{id}/image` | Leer, subir o quitar imagen; subida multipart con campo `file` |
| `GET, POST /api/suppliers` | Listar o crear proveedores |
| `PUT /api/suppliers/{id}` | Editar datos del proveedor |
| `GET, POST /api/invoices` | Listar o registrar facturas |

## Ficha del producto

Los nombres de productos en Dashboard, Stock, Productos, detalles de facturas y reportes de ventas enlazan a `/products/{id}`. Al seleccionar un producto en una factura, aparece también el enlace a su ficha junto a la línea. Los campos de nombre editables y las opciones del selector mantienen su función de edición/selección.

La ficha muestra imagen, SKU interno, categoría, formato, estado, stock actual y mínimo, capacidad en ml, costo de compra, precio de venta, margen, valor del stock, ingresos y beneficio potenciales. Incluye todos los proveedores/SKU y sus datos de contacto, las compras en facturas y el historial de movimientos (compras, ventas, ajustes y mermas) ordenado del más reciente al más antiguo. Desde allí puedes editar el producto o ir a cargar una factura. Un ítem inexistente muestra un aviso con enlace al catálogo. La URL admite acceso directo y recarga.

La ficha usa `GET /api/products/{id}/movements/page`, que devuelve páginas de hasta 25 movimientos del producto con `items` y `nextCursor`, y requiere sesión autenticada. Para avanzar, enviá `?after=<nextCursor>`; un cursor nulo indica el final. El endpoint original `/movements` conserva la lista por compatibilidad. El stock precargado de la demo puede no tener movimientos históricos; el historial comienza con operaciones registradas en la app.

## Reportes de ventas en CSV

### Recetas

En **Bar Management → Recetas** crea o edita una preparación con su nombre y uno o más productos. Indica el consumo de **una venta** de cada ingrediente en ml o L. La app guarda internamente mililitros. Para usar una botella en una receta, configura primero `Mililitros por unidad (capacidad)` del producto. Por ejemplo, 35 ml de una botella de 700 ml descuentan 0,05 botellas; 500 ml de cerveza en keg descuentan 0,5 L. Una receta no mueve stock hasta que se aplica un reporte de ventas.

Al seleccionar un CSV en **Reportes de ventas**, la app muestra los SKU vendidos y sus vínculos guardados. Los SKU que ya corresponden a productos pueden seguir descontando stock directamente. Para un SKU de cóctel o preparación, selecciona una receta. La primera asociación pide confirmación y se guarda para los siguientes reportes. Un SKU desconocido necesita una receta antes de subir el reporte. Las líneas vinculadas calculan el consumo como `cantidad vendida × ingredientes de la receta`; el campo `mililitros vendidos` del CSV no se suma de nuevo. La vista previa del reporte muestra el descuento por producto y **Aplicar ventas al stock** mantiene la confirmación final.

ProductMix también permite vincular nombres de menú a estas recetas y pide confirmación la primera vez. Los mapeos directos de productos creados antes de esta función siguen funcionando. Si editas una receta después de subir un reporte, las cantidades ya calculadas en ese reporte conservan su valor; las nuevas cargas usan la receta editada.

API autenticada: `GET /api/recipes`, `POST /api/recipes`, `PUT /api/recipes/{id}`. Los ingredientes llevan `productId` y `amountMl`. La columna y las tablas nuevas se crean con el `ddl-auto: update` actual.

En **Reportes de ventas**, selecciona día, semana (7 días desde la fecha elegida) o mes calendario, y carga un CSV UTF-8 de hasta 2 MB / 10.000 filas. La tarjeta **Último reporte subido** y el historial muestran el archivo, fechas, productos y estado. Puedes consultar el detalle y descargar el CSV original.

```csv
SKU,nombre del ítem,cantidad vendida,mililitros vendidos
BEER-001,Guinness,10,5000
SPIR-001,Jameson ingrediente de cóctel,3,150
```

Se aceptan comas, punto y coma o tabulaciones como separador, campos entre comillas y encabezados con espacios/acentos o guiones bajos. Las cantidades aceptan punto decimal, o coma decimal en CSV con punto y coma/campos entre comillas; no deben usar separadores de miles.

**Mililitros vendidos es el total de la fila**, no el volumen de una porción. No se multiplica por la cantidad vendida. Si el sistema de ventas desglosa un cóctel en ingredientes, cada ingrediente debe llevar su propio SKU. El nombre es informativo: la identificación usa el SKU interno o los SKU de proveedores del catálogo. Si un código de proveedor coincide con varios productos, el reporte se rechaza y debes utilizar el SKU interno inequívoco.

Se agrupan todas las filas/SKU del mismo producto y se calcula el descuento una sola vez: para kegs, 5.000 ml descuentan 5 L; para botellas, **cantidad vendida** se descuenta directamente como número de botellas. Para cajas configura **Mililitros por unidad (capacidad)** en Productos e indica el volumen completo de la caja. Las fracciones de stock se guardan con seis decimales y se muestran con hasta tres. No se infiere la capacidad a partir del nombre.

- **Listo para aplicar:** todos los ítems y cantidades son válidos. Revisa el detalle y pulsa **Aplicar ventas al stock**.
- **Rechazado:** muestra errores por fila, capacidad faltante, stock insuficiente o período superpuesto. No cambia stock. Corrige el CSV/catálogo y vuelve a cargarlo; un archivo rechazado se puede revalidar.
- **Aplicado:** registra movimientos `SALE`, con referencia al reporte, y descuenta todos los productos en una transacción. Se vuelve a comprobar stock y capacidad al aplicar. Un reporte aplicado no puede aplicarse de nuevo.

No se permite cargar de nuevo el mismo archivo para un período listo/aplicado, ni aplicar períodos que se superpongan con otro reporte aplicado, para evitar descontar dos veces las mismas ventas. Por ejemplo, si ya aplicaste un día, no puedes aplicar luego una semana que incluya ese día. Usa una misma granularidad para cada tramo de fechas.

API autenticada: `GET /api/sales-reports`, `POST /api/sales-reports` (multipart: `file`, `period=DAILY|WEEKLY|MONTHLY`, `startDate=YYYY-MM-DD`), `POST /api/sales-reports/{id}/apply` y `GET /api/sales-reports/{id}/file`. Escrituras requieren CSRF. Para MySQL existente aplica una sola vez `database/migrations/006_sales_reports.sql` después de 005; la instalación nueva ya incluye esta estructura. La demo H2 también pierde reportes al reiniciar.

### Importar ProductMix

La misma sección admite los ZIP ProductMix exportados por el sistema de ventas (hasta 2 MB). El ZIP debe contener `All levels.csv` con las columnas `Type`, `Menu`, `Item, open item` y `Qty sold`; `Items.csv` y los demás CSV del ZIP no se usan para calcular consumo. Solo se toman filas `menuItem` con ventas positivas. Se excluyen las filas cuyo `Menu` comienza por `FOOD` o `LUNCH` (por ejemplo, `FOOD (C&C)`); otros menús como `BAR SNACKS` o `KNEAD (TO-GO)` permanecen y pueden marcarse `Sin stock` si corresponde. Si un ítem aparece en varios menús admitidos, sus cantidades se suman por nombre antes de aplicar su vínculo a productos o recetas. Selecciona el período y revisa la fecha de inicio; si el nombre sigue el patrón `ProductMix_YYYY-MM-DD_YYYY-MM-DD.zip`, la interfaz propone la primera fecha. Para un mes se usa el mes calendario de esa fecha.

ProductMix **no contiene SKU ni mililitros por venta**. Después de elegir el ZIP, vincula cada nombre de menú con uno o más productos del catálogo e indica cuántas unidades de stock consume **una** venta. Para cerveza en keg, la unidad de stock es litro (por ejemplo, una pinta de 500 ml consume `0.5` L); para botella es botella (un cóctel que usa 1/4 de botella consume `0.25`). Un cóctel puede tener varios ingredientes. Marca explícitamente `Sin stock` los ítems que no deban descontar inventario, como comida o servicios. La carga se bloquea mientras quede algún ítem sin decidir. Revisa los mapeos guardados antes de reutilizarlos en meses posteriores; se guardan en la base de datos cuando el reporte queda listo.

Al subir, el servidor valida productos activos, cantidades, stock disponible y solapamientos, guarda el ZIP original y crea un reporte `READY` o `REJECTED`. **Subir no descuenta stock**: abre el detalle y pulsa **Aplicar ventas al stock** para hacerlo en una transacción. Los reportes ProductMix se muestran en el mismo historial que los CSV y permiten descargar su ZIP original. Un mismo archivo/período no se aplica dos veces. El valor de ventas del dashboard sigue siendo una estimación a partir del precio configurado en los productos, no la columna `Net item amt` de ProductMix.

API autenticada adicional: `POST /api/sales-reports/product-mix/preview` (multipart: `file` ZIP) devuelve los ítems y mapeos guardados; `POST /api/sales-reports/product-mix` recibe `file`, `period`, `startDate` y `mappings` (JSON con una decisión por ítem: `itemName`, `ignored`, `components` con `productId` y `stockUnitsPerSale`).
Con la configuración actual de JPA (`ddl-auto: update`), la columna de formato del reporte y la tabla `sales_item_recipes` se crean al iniciar la aplicación.

## Compilación y pruebas

Desde la raíz:

```text
mvn test
mvn package
```

Las pruebas cubren registro, permisos, login, cambio de contraseña, SKU internos y por proveedor, edición de proveedores, códigos históricos de facturas, imágenes, catálogo sin stock inicial, facturas con múltiples ítems, conversión de kegs a litros, rechazo de duplicados y rollback si falla una línea. El JAR generado en `target/bar-stock-0.1.0.jar` incluye el backend; para un paquete con la interfaz integrada, usa Docker, que copia la compilación de React dentro del JAR.

Dentro de `frontend`:

```text
npm ci
npm run build
```

Genera los archivos estáticos en `frontend/dist`. `npm run preview` solo previsualiza esa compilación: no reemplaza al backend ni configura el proxy de desarrollo. Para probar toda la app utiliza `npm run dev` con Spring Boot o el contenedor Docker.

### Integración continua (GitHub Actions)

El workflow [BarStock CI](.github/workflows/ci.yml) ejecuta tres comprobaciones independientes en cada PR hacia `main` y push a `main`: **Frontend** (Node 22, `npm ci`, pruebas y compilación), **Java / H2** (Java 17, `mvn verify`) y **Java / PostgreSQL** (Java 17, PostgreSQL 17 desechable, suite completa y pruebas de migraciones/bloqueos específicas de PostgreSQL, verificando que no se omitan). No usa bases, datos, credenciales ni secretos de Railway. Los jobs tienen límites de tiempo y permisos de solo lectura.

Para exigir estos resultados antes de fusionar, una vez que haya una ejecución exitosa, configurar manualmente las reglas de protección de `main` en GitHub: exigir las comprobaciones **Frontend**, **Java / H2** y **Java / PostgreSQL** del workflow BarStock CI. El workflow por sí solo no activa la protección de rama ni cambia el Dockerfile o la configuración de producción.

## Railway y demo publicada

Railway despliega la rama `main` usando el `Dockerfile`. El contenedor escucha en `PORT` y sirve frontend y backend juntos. Las variables del administrador se configuran en el servicio, con cookies Secure porque la URL usa HTTPS.

La aplicación publicada usa PostgreSQL persistente en Railway. Usuarios, productos, proveedores, facturas, movimientos y reportes permanecen durante reinicios y despliegues. Las fotografías usadas por el OCR de facturas se procesan en el navegador y no se almacenan.

## Problemas comunes

| Problema | Qué revisar |
| --- | --- |
| `mvn` o `java` no reconocido | Instalación, `PATH` y `JAVA_HOME`; reiniciar la terminal |
| Error de versión de Node | Usar Node 22.12 o superior y volver a ejecutar `npm ci` |
| Puerto 8080 ocupado | Detener el proceso anterior; si cambias `SERVER_PORT`, actualizar el destino en `frontend/vite.config.ts` |
| Puerto 5173 ocupado | Vite puede elegir otro puerto; abrir la URL que muestra la terminal |
| MySQL rechaza la conexión | Servicio iniciado, host, puerto, usuario, contraseña y permisos sobre `bar_stock` |
| Hibernate indica tablas o columnas faltantes | Ejecutar el SQL de instalación o las migraciones correspondientes |
| Login no mantiene la sesión en local | No usar cookie Secure sobre HTTP; abrir la app desde el servidor de Vite o Docker |
| Respuesta 401 | Iniciar sesión otra vez; comprobar cookies y si el backend se reinició |
| Respuesta 403 | Comprobar rol para rutas admin y token CSRF para escrituras |
| Imagen rechazada | PNG, JPEG o WebP real, máximo 2 MB |
| Cambios desaparecen | Se está usando H2; configurar MySQL para persistencia |

Para bases MySQL existentes, aplica una sola vez `database/migrations/005_supplier_skus.sql` después de 004. Crea la relación de múltiples SKU, conserva las asignaciones proveedor/SKU actuales y agrega el código histórico a las líneas de factura. La instalación nueva ya incluye esta estructura en `database/bar_stock.sql`. Al editar un código luego de una compra, la factura conserva el SKU que se usó al registrarla.

## Datos de prueba

Con una cuenta administradora, abrí **Datos de prueba**, generá un juego ficticio y elegí **Entrar al área de prueba**. Cubre Bar Management y General Management; ambos dashboards usan los ejemplos. **Borrar todos los datos de prueba** limpia ese espacio, sin tocar los registros reales. Consultá la [documentación del módulo](docs/modules/datos-prueba/README.md).

## Multiempresa (rama de integración)
Consulte [arquitectura y procedimiento de migración](docs/modules/multiempresa/README.md). No habilitar en producción sin ensayar la restauración y verificar titularidad de registros.

## Managers Notes

General Management → **Managers Notes** organiza informes diarios por local y quincena. Permite registrar Opening, Closing, Kitchen, checklist con atribución y editar y eliminar notas de borrador antes de finalizarlos. Los reportes finalizados son inmutables. El módulo incluye ventas Toast optativas, provisionales o confirmadas según la hora de cierre, y actualización manual. La integración PDF/correo sigue separada. No se consultan APIs sin configuración/activación explícita. [Guía del módulo](docs/modules/managers-notes/README.md).

- **Empleados y acceso personal:** cada ficha nueva sin email tiene una cuenta individual inactiva. La administración puede configurar un nombre de usuario, activar acceso, vincular una cuenta existente verificada y otorgar administración explícita solo a Management. El rol `EMPLOYEE` tiene únicamente su perfil personal y gestión de contraseña; no permite acceder a las herramientas de gestión. [Documentación del módulo](docs/modules/empleados/README.md).
- **Catálogo de puestos de empleados:** selección de 11 puestos autorizados y conservación explícita de etiquetas históricas. [Detalles del módulo](docs/modules/empleados/README.md#catálogo-cerrado-de-puestos-v17).

- **Alta con email:** un administrador de una empresa activa puede crear la ficha y su cuenta de acceso en una sola operación, con rol por sector, credencial temporal de una sola visualización y cambio obligatorio en el primer login. [Flujo y seguridad](docs/modules/empleados/README.md#alta-con-email-y-credencial-temporal).
