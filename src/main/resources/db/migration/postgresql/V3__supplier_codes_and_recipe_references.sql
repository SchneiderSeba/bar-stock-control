-- Copy only the previously visible legacy fallback. Existing explicit supplier
-- codes take precedence and are never overwritten by a historic supplier_id.
-- Keep products.supplier_id intact for compatibility and manual reconciliation.
LOCK TABLE products IN SHARE MODE;
LOCK TABLE product_supplier_skus IN SHARE ROW EXCLUSIVE MODE;

DO $$
DECLARE
    linked bigint;
    blocked bigint;
BEGIN
    INSERT INTO product_supplier_skus (product_id, supplier_id, sku)
    SELECT p.id, p.supplier_id, p.sku
    FROM products p
    JOIN suppliers s ON s.id = p.supplier_id
    WHERE char_length(p.sku) BETWEEN 1 AND 50
      AND p.sku !~ '^[[:space:]]|[[:space:]]$'
      AND NOT EXISTS (
          SELECT 1 FROM products duplicate
          WHERE duplicate.id <> p.id AND duplicate.supplier_id = p.supplier_id AND duplicate.sku = p.sku
      )
      AND NOT EXISTS (SELECT 1 FROM product_supplier_skus own WHERE own.product_id = p.id)
      AND NOT EXISTS (
          SELECT 1 FROM product_supplier_skus owner
          WHERE owner.supplier_id = p.supplier_id AND owner.sku = p.sku
      )
    ON CONFLICT (supplier_id, sku) DO NOTHING;
    GET DIAGNOSTICS linked = ROW_COUNT;

    SELECT count(*) INTO blocked FROM products p
    WHERE p.supplier_id IS NOT NULL
      AND NOT EXISTS (SELECT 1 FROM product_supplier_skus own WHERE own.product_id = p.id);
    RAISE NOTICE 'Legacy supplier codes copied: %; fallback rows still to review: %', linked, blocked;
END
$$;

-- NOT VALID still checks new inserts and changed recipe IDs. If old data
-- includes missing references, retain it verbatim instead of blocking startup
-- or attempting to infer which recipe was intended.
ALTER TABLE sales_recipe_links
    ADD CONSTRAINT fk_sales_recipe_links_recipe
        FOREIGN KEY (recipe_id) REFERENCES menu_recipes (id) NOT VALID;

DO $$
DECLARE
    missing bigint;
BEGIN
    SELECT count(*) INTO missing
    FROM sales_recipe_links l
    LEFT JOIN menu_recipes r ON r.id = l.recipe_id
    WHERE r.id IS NULL;
    IF missing = 0 THEN
        ALTER TABLE sales_recipe_links VALIDATE CONSTRAINT fk_sales_recipe_links_recipe;
    ELSE
        RAISE NOTICE 'Historic recipe references to resolve before validation: %', missing;
    END IF;
END
$$;
