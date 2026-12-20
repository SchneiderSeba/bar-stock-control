-- Read-only preflight/postflight. Run once per schema (the connection's first
-- search_path entry must be the intended workspace). Results contain counts
-- only; inspect the original records separately if a category needs review.
BEGIN READ ONLY;

SELECT current_schema() AS audited_schema;

WITH legacy_products AS (
    SELECT p.id,
           CASE
               WHEN EXISTS (
                   SELECT 1 FROM product_supplier_skus link
                   WHERE link.product_id = p.id AND link.supplier_id = p.supplier_id AND link.sku = p.sku
               ) THEN 'EXACT_CODE_PRESENT'
               WHEN EXISTS (
                   SELECT 1 FROM product_supplier_skus link WHERE link.product_id = p.id
               ) THEN 'EXPLICIT_CODES_TAKE_PRECEDENCE'
               WHEN NOT EXISTS (SELECT 1 FROM suppliers s WHERE s.id = p.supplier_id)
                   THEN 'MISSING_SUPPLIER'
               WHEN p.sku IS NULL OR char_length(p.sku) NOT BETWEEN 1 AND 50
                    OR p.sku ~ '^[[:space:]]|[[:space:]]$'
                   THEN 'UNSAFE_LEGACY_CODE'
               WHEN EXISTS (
                   SELECT 1 FROM products duplicate
                   WHERE duplicate.id <> p.id AND duplicate.supplier_id = p.supplier_id AND duplicate.sku = p.sku
               ) THEN 'DUPLICATE_LEGACY_CODE'
               WHEN EXISTS (
                   SELECT 1 FROM product_supplier_skus link
                   WHERE link.supplier_id = p.supplier_id AND link.sku = p.sku
               ) THEN 'CODE_OWNED_BY_OTHER_PRODUCT'
               ELSE 'READY_TO_COPY'
           END AS result
    FROM products p
    WHERE p.supplier_id IS NOT NULL
)
SELECT result, count(*) AS products FROM legacy_products GROUP BY result ORDER BY result;

SELECT count(*) FILTER (WHERE r.id IS NOT NULL) AS valid_recipe_links,
       count(*) FILTER (WHERE r.id IS NULL) AS historic_orphan_recipe_links
FROM sales_recipe_links l
LEFT JOIN menu_recipes r ON r.id = l.recipe_id;

SELECT convalidated AS recipe_foreign_key_validated
FROM pg_constraint
WHERE conrelid = 'sales_recipe_links'::regclass
  AND conname = 'fk_sales_recipe_links_recipe';

COMMIT;
