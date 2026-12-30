# Recetas

## Código y datos

[`Recipes.tsx`](../../../frontend/src/Recipes.tsx) muestra `/recipes`. [`MenuRecipeController.java`](../../../src/main/java/com/barstock/api/MenuRecipeController.java) expone `GET/POST /api/recipes` y `PUT /api/recipes/{id}`. [`MenuRecipe.java`](../../../src/main/java/com/barstock/model/MenuRecipe.java) guarda la receta y sus componentes; [`MenuRecipeRepository.java`](../../../src/main/java/com/barstock/repository/MenuRecipeRepository.java) accede a ella. Los productos de los ingredientes provienen del catálogo.

```mermaid
flowchart LR
  A[Recipes: nombre e ingredientes con cantidad] --> B[POST/PUT /api/recipes]
  B --> C[MenuRecipeController: valida productos y cantidades]
  C --> D[(menu_recipes: ingredientsJson)]
  D --> E[GET /api/recipes]
  E --> F[Vista de recetas]
  D --> G[SalesReportController: desglosar ventas vinculadas]
  G --> H[(products.stock al aplicar reporte)]
```

Las cantidades de ingredientes se ingresan en L o ml y se normalizan para calcular el consumo. La lista se serializa en `ingredientsJson` dentro de `menu_recipes`; no hay tabla separada de ingredientes. Guardar o editar una receta **no** descuenta stock. Durante la importación de ventas, el SKU del ítem vendido puede vincularse a una receta; el backend multiplica cada ingrediente por la cantidad vendida y genera líneas normalizadas de consumo. Solo aplicar el reporte cambia el stock. La lectura y escritura de ingredientes se comparte mediante [MenuIngredients](../../../src/main/java/com/barstock/service/sales/MenuIngredients.java); la validación de la capacidad usa las mismas unidades al configurar una receta o importar una venta. El vínculo de SKU de venta a receta se persiste en [`SalesRecipeLink.java`](../../../src/main/java/com/barstock/model/SalesRecipeLink.java).

## Área de prueba

El área de prueba incluye dos recetas ficticias que apuntan únicamente a productos del catálogo de prueba. Ver [Datos de prueba](../datos-prueba/README.md) para el flujo y la separación de datos.

El selector de ingredientes recibe `GET /api/products/summary` cuando se abre Recetas. La proyección escalar del catálogo conserva identificadores, nombre, formato y estado; no hidrata imágenes ni códigos de proveedores. Los productos inactivos previamente vinculados siguen disponibles al editar.

## Referencias del CSV y evidencia de ventas

La importación directa por CSV ya exige una receta existente antes de guardar una asignación. En PostgreSQL, [V3](../../../src/main/resources/db/migration/postgresql/V3__supplier_codes_and_recipe_references.sql) agrega además una clave foránea de `sales_recipe_links.recipe_id` hacia `menu_recipes.id`. Se valida completamente si no hay huérfanos. Si hay huérfanos de versiones anteriores, la clave bloquea nuevas referencias o cambios a IDs inexistentes pero conserva los enlaces anteriores sin reinterpretarlos; una revisión debe confirmar por separado qué asignación corresponde. El archivo, las líneas de cada reporte y el histórico aplicado no se vuelven a generar.

La [auditoría de referencias](../../../database/postgresql/audit_supplier_recipe_references.sql) es de solo lectura y puede ejecutarse por esquema. Si quedan huérfanos, verificá el vínculo esperado con el encargado antes de remapear uno; no borres enlaces en masa ni crees recetas vacías para completar la validación. Cuando la auditoría dé cero huérfanos, una migración posterior puede ejecutar `ALTER TABLE sales_recipe_links VALIDATE CONSTRAINT fk_sales_recipe_links_recipe`. No se normalizan ingredientes JSON en este cambio: hacerlo será útil cuando se necesite consultar la composición activa de las recetas desde la base.


### Aislamiento multiempresa (modo migrado)
Las consultas y escrituras de este módulo pasan por el contexto autenticado y las políticas RLS de PostgreSQL, incluidas las relaciones y los datos de prueba. Los identificadores de otra empresa no dan acceso. Consulte [Multiempresa y migración](../multiempresa/README.md); la activación requiere ensayo y asignación explícita de los datos existentes.
