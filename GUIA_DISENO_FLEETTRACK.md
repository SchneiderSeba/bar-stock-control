# Guía de diseño reutilizable · FleetTrack

**Objetivo:** replicar la estética y los patrones de interacción de FleetTrack en otro producto web, sin trasladar su lógica, marca, datos, permisos ni dependencias. La guía funciona con HTML/CSS, React, Next.js, Vue o un sistema de componentes existente.

**Referencia:** interfaz de `main` en [49addc3](https://github.com/SchneiderSeba/fleet-track/commit/49addc3f67cbc59231d6c89d47a65acccbbb13b3). Los colores y medidas que se identifican como originales vienen de esa versión. Las reglas de adaptación y la lista de verificación son recomendaciones para el proyecto receptor.

## 1. Qué hace reconocible el diseño

FleetTrack se ve como un **centro de operaciones compacto**: fondo grafito, paneles planos con bordes finos, navegación lateral y un acento lavanda. En claro mantiene exactamente la misma jerarquía, pero usa superficies blancas y violetas más profundos. No es un tema oscuro aplicado encima de un dashboard genérico.

- **La información manda.** Indicadores arriba, vista de trabajo en el centro y lista asociada al costado. Si tu app no usa mapas, reemplazá el mapa por una tabla, un tablero o la herramienta principal; conservá la relación entre el área de trabajo y la lista de selección.
- **Jerarquía con superficie, borde y tipografía.** No uses sombras en cada tarjeta. La separación sale del fondo, los divisores de 1 px y el peso del texto. Reservá sombras para elementos flotantes como diálogos y marcadores.
- **Violeta significa interacción o selección**, no “todo está bien”. Verde indica un estado positivo, ámbar una condición de atención, rosa/rojo un problema o peligro y azul una categoría informativa diferenciada.
- **Densidad sin ruido.** Agrupá bloques del mismo tipo, alineá valores y reducí el espacio vacío. No copies una estética de landing page: evitá títulos gigantes en el área de operaciones, vidrio, brillos, sombras grandes y degradados decorativos. La excepción en FleetTrack es la cabecera de una tarjeta de Administración sin foto.

## 2. Tokens CSS originales

Copiá este bloque como punto de partida. Si ya tenés un sistema de diseño, mapeá estos roles a sus tokens en vez de introducir otro conjunto en paralelo. No uses hexadecimales en cada componente.

```css
:root {
  color-scheme: dark;
  font-family: Inter, ui-sans-serif, system-ui, sans-serif;
  font-synthesis: none;
  --bg:#111114; --surface:#17171b; --raised:#202026; --field:#141418; --hover:#24242b;
  --nav:#141418; --nav-muted:#b1b1bf; --border:#34343e; --text:#f3f2f7; --muted:#aaaab8;
  --accent:#c0aaff; --accent-hover:#d7c8ff; --on-accent:#21123e; --accent-tint:#2a2140;
  --neutral-tint:#292931; --online:#7fe0b0; --online-tint:#193328;
  --warn:#f9cd7d; --warn-tint:#382d1e; --danger:#ffa3b2; --danger-tint:#3a232c;
  --danger-fill:#aa2443; --danger-hover:#8f1c36; --blue:#a8cdff; --blue-tint:#1f3047;
  --map-bg:#1e2128; --shadow:none; --radius:7px;
}
:root[data-theme="light"] {
  color-scheme: light;
  --bg:#f8f8fb; --surface:#ffffff; --raised:#f0eff5; --field:#faf9fd; --hover:#ebe9f2;
  --nav:#f5f4f9; --nav-muted:#4f4d61; --border:#d9d7e3; --text:#23212d; --muted:#57566a;
  --accent:#6032a8; --accent-hover:#4d248e; --on-accent:#ffffff; --accent-tint:#ece4fc;
  --neutral-tint:#eae8f0; --online:#186247; --online-tint:#e1f3eb;
  --warn:#784800; --warn-tint:#fff0d6; --danger:#9b2844; --danger-tint:#fae7ec;
  --danger-fill:#a6203d; --danger-hover:#89182f; --blue:#244f90; --blue-tint:#e3edff;
  --map-bg:#e9e9ef;
}
```

| Rol | Aplicación |
| --- | --- |
| `bg`, `nav`, `surface` | Lienzo general, navegación y paneles respectivamente. |
| `field`, `raised`, `hover` | Campo o sección interna, control secundario y respuesta al puntero. |
| `border`, `text`, `muted` | Divisores finos, títulos/valores y metadatos/ayuda. |
| `accent`, `on-accent`, `accent-tint` | Acción primaria, texto sobre esa acción y fondo de un elemento seleccionado. |
| `online`, `warn`, `danger`, `blue` y sus tintes | Texto o icono encima del tinte correspondiente. Agregá una etiqueta; no dependas del color. |
| `danger-fill`, `danger-hover` | Acción destructiva explícita con texto blanco. Distintos del rojo de solo lectura. |

**Tema global.** Iniciá con `<html data-theme="dark">`. Antes del primer render, leé la preferencia del usuario y aplicá `light` si fue guardada; usá oscuro si no existe o falla el almacenamiento. El selector usa un nombre accesible que dice a qué tema cambia. Actualizá el atributo de la raíz, `meta[name="theme-color"]` (`#111114` o `#f8f8fb`) y una clave de `localStorage` propia del nuevo producto. Sincronizá pestañas con el evento `storage` si corresponde. Compartí el tema entre acceso, escritorio y vistas móviles; no crees paletas por pantalla. Si los gráficos usan canvas, pasales valores resueltos, no literales `var(--…)`. El tema no debería modificar los datos ni el estado de navegación.

## 3. Tipografía, ritmo e iconos

| Elemento | Medida / tratamiento de referencia |
| --- | --- |
| Familia | `Inter, ui-sans-serif, system-ui, sans-serif`. FleetTrack declara Inter como preferida; el HTML de referencia no la carga externamente. La pila de sistema es válida. |
| Texto general | `.875rem` (14 px con raíz de 16 px), párrafos con interlineado 1.5. |
| Título de cabecera interna | `.93rem`, peso 650, ruta o contexto en `.78rem` y color apagado. |
| Título de panel / tarjeta | Panel `.9rem`; tarjeta de entidad alrededor de `1rem`. |
| Sección pequeña / metadato | `.75rem` aprox.; rótulo de navegación `.67rem`, mayúsculas y espaciado `.13em`. |
| KPI | `1.65rem`, peso 620, interlineado 1.05, espaciado `-.035em` y dígitos tabulares. Usá tabulares también en horas, duraciones y lecturas. |
| Título móvil de tarea | `clamp(1.45rem, 6vw, 1.9rem)` en la tarjeta de trabajo del conductor. |
| Iconos | SVG lineal de 16 × 16 px, `viewBox="0 0 24 24"`, trazo `currentColor` de 1.7 con extremos y uniones redondos. Marca: contenedor de 28 px con tinte violeta. Iconos de estado móvil: 20 px. |

El ritmo no es una grilla rígida de 8 px. Usá **6–9 px** entre elementos pequeños, **10–14 px** en filas/paneles, **14–18 px** entre grupos y **22–27 px** en el perímetro del contenido de escritorio. Radio base **7 px**; controles usualmente **8 px**; tarjetas con foto/alertas **12 px**; insignias en píldora **999 px**. No redondees todos los paneles como píldoras.

## 4. Estructura y responsive

```text
Escritorio
┌──────────────┬──────────────────────── contexto / título · acciones ┐
│ Marca        │ [Indicador] [Indicador] [Indicador] [Indicador]       │
│ Navegación   │ [Vista de trabajo principal]  [Filtros + lista]       │
│              │ [                           ]  [Detalle seleccionado]│
│ Cuenta       │ [Actividad reciente / sección secundaria]           │
└──────────────┴─────────────────────────────────────────────────────┘
Móvil: cabecera fija arriba → indicadores → vista principal → lista/detalle.
```

- **Shell:** sidebar fija al desplazarse, con scroll propio, de **198 px**, columna de contenido con `minmax(0,1fr)`. Identidad arriba, navegación de filas de **36 px**, cuenta abajo. Sección activa con texto violeta, fondo teñido, peso 700 y `aria-current="page"`.
- **Cabecera:** aproximadamente **49 px** de alto, borde inferior; contexto y título a la izquierda; estado y tema a la derecha. Centro hasta **1500 px**, con laterales `clamp(14px, 2.4vw, 27px)` y padding vertical de 22 px arriba y 36 px abajo en escritorio.
- **Dashboards:** KPIs en una sola banda con un borde exterior y divisores de **1 px**; no cuatro cajas flotantes. Cada celda combina etiqueta apagada, número grande y chip de icono de **26 px**. Debajo: rejilla **2.1fr : 1fr**, panel auxiliar mínimo **260 px**, separación **14 px**.
- **≤1050 px:** sidebar de 172 px, rejilla principal `minmax(0,1fr) minmax(224px,.7fr)`. **≤880 px:** mapa/herramienta y lista apilados.
- **≤768 px:** reemplazá la sidebar por una barra superior adhesiva de **48 px** y un cajón modal lateral de `min(254px,87vw)`. Escape, cerrar o seleccionar sección cierra el cajón. Devolvé el foco al disparador al cerrarlo. Cabecera interior de 44 px y 14 px arriba del contenido.
- **≤550 px:** KPIs en 2 × 2, celdas mínimas de 70 px, contexto opcional oculto, encabezados de panel con salto de línea, mapa principal de 310 px. Las tablas anchas llevan scroll horizontal **dentro de su contenedor**, no en toda la página.
- **≤375 px:** la tarjeta de tarea baja a 12 px de padding; sus indicadores de dos columnas pasan a una. En botones que quedan solo con icono, conservá el nombre accesible. Probá nombres largos y zoom: usá `min-width:0`, `overflow-wrap:anywhere` y acciones que puedan envolver.

### CSS estructural de arranque

Pegalo debajo de los tokens y adaptá los nombres al proyecto. Es un extracto portable, no un reemplazo del CSS completo ni una implementación del cajón.

```css
* { box-sizing: border-box; }
body { margin: 0; background: var(--bg); color: var(--text); font-size: .875rem; }
button, input, select, textarea { font: inherit; }
:where(button, a, input, select, textarea, summary):focus-visible {
  outline: 2px solid var(--accent); outline-offset: 3px;
}
.shell { display: grid; grid-template-columns: 198px minmax(0, 1fr); min-height: 100dvh; }
.sidebar { position: sticky; top: 0; height: 100dvh; overflow: auto;
  background: var(--nav); border-inline-end: 1px solid var(--border); }
.mobile-topbar { display: none; }
.workspace { min-width: 0; }
.workspace-content { width: min(100%, 1500px); margin-inline: auto;
  padding: 22px clamp(14px, 2.4vw, 27px) 36px; }
.panel { min-width: 0; background: var(--surface);
  border: 1px solid var(--border); border-radius: var(--radius); }
.panel-head { min-height: 44px; padding: 9px 14px; display: flex; flex-wrap: wrap;
  justify-content: space-between; align-items: center; gap: 10px;
  border-block-end: 1px solid var(--border); }
.dashboard { display: grid; gap: 14px; grid-template-columns: minmax(0, 2.1fr) minmax(260px, 1fr); }
.metrics { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 1px;
  background: var(--border); border: 1px solid var(--border);
  border-radius: var(--radius); overflow: hidden; }
.metric { background: var(--surface); min-height: 82px; padding: 12px 14px; min-width: 0; }
@media (max-width: 1050px) {
  .shell { grid-template-columns: 172px minmax(0, 1fr); }
  .dashboard { grid-template-columns: minmax(0, 1fr) minmax(224px, .7fr); }
}
@media (max-width: 880px) { .dashboard { grid-template-columns: minmax(0, 1fr); } }
@media (max-width: 768px) {
  .shell { display: block; }
  .sidebar { display: none; }
  .mobile-topbar { display: flex; position: sticky; top: 0; z-index: 20;
    min-height: 48px; background: var(--bg); border-block-end: 1px solid var(--border); }
  .workspace-content { padding-top: 14px; }
}
@media (max-width: 550px) {
  .metrics { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .metric { min-height: 70px; padding: 10px; }
}
```

## 5. Componentes y estados de interacción

| Componente | Receta |
| --- | --- |
| **Botones** | Primario violeta sólido con texto `on-accent`; secundario con `raised`, texto y borde; discreto transparente hasta hover. Peligro sólido solo en la confirmación o acción crítica identificada. Fondo de hover visible; deshabilitado con opacidad .58, pero no ocultes el motivo. Altura general 40 px, CTA móvil de tarea 48 px. |
| **Campos y filtros** | Etiqueta visible fuera del campo, borde de 1 px, superficie `field`, 10 × 12 px de padding y 40 px de alto. En listas densas hay filtros de 34 px; no los tomes como tamaño táctil general. Formularios grandes: celdas con divisores y ancho objetivo 220 px, acciones al final, error asociado al campo. |
| **Fila seleccionable** | Icono en bloque de 29 px, nombre fuerte y metadato debajo, estado a la derecha. Fila de al menos 48 px. Selección con fondo `accent-tint`, barra interior de 2 px y también un estado semántico (por ejemplo `aria-pressed` si es un botón). Detalle debajo de la lista con borde superior y fondo `field`. |
| **Píldora de estado** | Texto legible de `.72rem`, punto de 7 px del mismo color, fondo tintado, padding 4 × 8 px. Verbos y estados precisos: “Conectado”, “Sin datos recientes”, “En revisión”, “Error”. No uses el mismo indicador para conexión del navegador y confirmación de datos del servidor. |
| **Administración con imagen** | Rejilla auto-fill, ancho objetivo mínimo 255 px, separación de 16 px; tarjeta de 12 px de radio. Imagen de 126 px de alto, `object-fit:cover`. Sin imagen: gradiente discreto `accent-tint → raised` a 130° e icono de 32 px. Título, datos y estado; acciones en el pie, con `margin-top:auto`. Usá el nombre humano como título; IDs técnicos en metadatos o detalles, no duplicados como nombre. |
| **Alertas e inventario** | Alertas: tarjetas de 330 px objetivo, 12 px entre tarjetas, título con icono y estado, pares etiqueta/valor y una acción concreta. Inventario: tarjetas más simples, objetivo 240 px, borde base y un historial de filas separadas. Ambos reutilizan panel, botones, campos y estados. |
| **Tablas, historial y auditoría** | Encabezado en superficie elevada, divisores horizontales y números alineados. Para detalle no esencial, `details/summary` o acordeón accesible; no abras todas las filas por defecto. Mantené vacío, carga y error dentro del mismo panel; reservá “0” para un conteo confirmado. |
| **Confirmación** | Preferí `dialog` modal con título, consecuencia y objeto afectado, botones Cancelar y Confirmar. FleetTrack usa máximo 420 px, padding de 18 px y fondo superpuesto `#08081299`. Evitá que Enter ejecute una acción destructiva accidentalmente; Escape cancela y el cierre restaura el foco. |
| **Acceso y tarea móvil** | Una tarjeta simple, centrada en el acceso y alineada arriba en la tarea, de hasta 485 px; margen interior habitual 18 px y separación de 12 px. Encabezado con marca y tema, título, estados en dos celdas, aviso de sincronización, contadores y un CTA ancho. Acciones secundarias y perfiles colapsables quedan debajo. |

## 6. Mapas, gráficos y representación de incertidumbre

No necesitás Leaflet ni Recharts para reproducir el estilo. Si tu producto no dibuja rutas, transferí la misma regla a sus gráficos: **dato observado, dato inferido y dato desconocido no tienen la misma presentación**.

| Capa | Oscuro | Claro | Regla visual |
| --- | --- | --- | --- |
| Medida / confirmada | `#22ecd7` | `#007d72` | Trazo continuo, etiqueta “Medido”. |
| Recuperada | `#83bdff` | `#2360b2` | Azul, etiqueta propia. |
| Estimada | `#ffcb61` | `#a85705` | Línea discontinua, no confundir con medición. |
| Planificada | `#a8bbce` | `#535f72` | Tratamiento neutro distinto del historial. |
| Desconocida | Sin línea de ruta | Sin línea de ruta | Interrupción explícita en la línea de tiempo o en la ficha; no dibujar un atajo. |

- Mapa de fondo apagado. Si adaptás teselas al modo oscuro, aplicá el filtro **solo a las teselas**; nunca a rutas, leyenda, controles ni marcadores. Conservá atribuciones del proveedor. Controles, tooltip y leyenda reutilizan los tokens del panel. Leyenda pequeña próxima a la esquina inferior izquierda, sin tapar controles.
- Marcadores circulares de ~31 px con icono lineal, borde contrastado y estado explícito. Selección violeta; inactivo apagado. En replay, el cursor se dibuja encima del trazado y puede mostrar la última ubicación conocida, distinguiendo que ya no es actual. Los rangos estimados y desconocidos también tienen tratamiento en la línea de tiempo.
- Gráficos: fondo del panel, rejilla horizontal fina y discontinua, ejes apagados, tooltip con borde, y leyenda textual con totales. Patrón de referencia: barras a 45°, trama cada 5 px, contorno semántico, máximo 62 px, sin animación. Usá patrón o línea como refuerzo del color.

## 7. Cómo integrarlo en un proyecto nuevo o existente

1. **Inventariá las pantallas.** Identificá una vista de escritorio con datos, una lista/formulario y una tarea móvil. Nombrá sus equivalentes en el nuevo dominio. No copies pantallas de GPS si no aplican.
2. **Instalá tokens y tema.** Mapéalos al proveedor de tema o a CSS variables globales. En Tailwind, exponé utilidades semánticas que consuman esas variables; en componentes de terceros, configurá antes colores, bordes y foco para evitar mezclar dos estilos.
3. **Construí primitivas.** `Shell`, `PageHeader`, `Panel`, `Button`, `Field`, `StatusBadge`, `Metric`, `EntityCard`, `ConfirmDialog` y estados vacíos. Luego componé pantallas con esas piezas. Usá iconos del proyecto con la misma escala y grosor.
4. **Aplicá primero a una pantalla vertical completa**: shell, banda de métricas, herramienta principal, lista y detalle. Validá ambos temas antes de extender a formularios, administración, tablas, acceso y móvil.
5. **Adaptá sin arrastrar lógica.** Cambiá marca, etiquetas, iconos de dominio y datos. No cambies rutas, API, autenticación, permisos, flujos ni dependencias de negocio para lograr una semejanza visual.
6. **Documentá excepciones.** Registrá qué tokens consumen tus componentes, qué puntos de quiebre cambiaste y por qué. Si un producto requiere prototipos más cómodos o tipografía mayor, conservá la jerarquía y aumentá medidas antes que comprimir contenido.

### Criterios de aceptación antes de entregar

- [ ] Capturas de la misma vista en oscuro y claro; las superficies, textos, iconos, gráficos y controles cambian de manera coherente. Recargá para probar persistencia.
- [ ] Probá 1440, 1024, 880, 768, 550, 390 y 320 px, más zoom al 200 %. Sin desplazamiento horizontal global, texto cortado ni contenido bajo la cabecera flotante.
- [ ] Revisá hover, foco visible, teclado y Escape; el cajón y los diálogos devuelven el foco. Los botones de solo icono tienen nombres accesibles.
- [ ] Probá texto largo, estados de carga/vacío/error, errores de formulario y confirmaciones. Distinguí “sin datos” de cero y no comuniques un estado solo con color.
- [ ] Como objetivos de implementación, comprobá contraste de 4.5:1 para texto normal y 3:1 para texto grande o indicadores esenciales. Priorizá objetivos táctiles de al menos 44 × 44 px en móvil. Adaptá los controles compactos de la referencia cuando haga falta; no des por aprobada la accesibilidad solo por copiar colores.
- [ ] Verificá que no cambiaron flujos, permisos ni respuestas del producto receptor. Entregá capturas de escritorio y móvil e indicá qué no probaste.

## 8. Instrucción para pegar en otro proyecto

> Usá este Markdown como especificación visual: reproducí el centro de operaciones compacto de FleetTrack, no su dominio ni su código de negocio. Primero identificá los tokens y componentes existentes del proyecto; después implementá una pantalla de referencia con la paleta semántica, los dos temas persistentes, la banda de KPIs y la navegación adaptable. Reutilizá las mismas piezas en listas, formularios, tarjetas y vistas móviles. No agregues dependencias, mapas ni servicios solo para imitar la referencia. Mantené los flujos existentes, probá ambos temas con teclado y en móvil, y entregá una comparación visual y una lista de cambios.

## Fuentes de referencia

- [CSS: tokens, componentes y responsive](https://github.com/SchneiderSeba/fleet-track/blob/49addc3/frontend/src/style.css)
- [Tema y paletas de mapa](https://github.com/SchneiderSeba/fleet-track/blob/49addc3/frontend/src/Theme.tsx) · [inicio sin destello de tema](https://github.com/SchneiderSeba/fleet-track/blob/49addc3/frontend/index.html) · [iconografía](https://github.com/SchneiderSeba/fleet-track/blob/49addc3/frontend/src/Icon.tsx)
- [Navegación](https://github.com/SchneiderSeba/fleet-track/blob/49addc3/frontend/src/workspace/WorkspaceNavigation.tsx) · [dashboard](https://github.com/SchneiderSeba/fleet-track/blob/49addc3/frontend/src/workspace/Dashboard.tsx) · [Administración](https://github.com/SchneiderSeba/fleet-track/blob/49addc3/frontend/src/Administration.tsx)
- [Vista móvil](https://github.com/SchneiderSeba/fleet-track/blob/49addc3/frontend/src/Phone.tsx) · [replay](https://github.com/SchneiderSeba/fleet-track/blob/49addc3/frontend/src/RouteReplay.tsx) · [gráfico](https://github.com/SchneiderSeba/fleet-track/blob/49addc3/frontend/src/workspace/Reconstruction.tsx)
