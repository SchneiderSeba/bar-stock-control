package com.barstock.demo;

import org.flywaydb.core.Flyway;

import javax.sql.DataSource;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.Set;

final class WorkspaceSchemaMigrations {
    private static final String HISTORY = "flyway_schema_history";
    private static final Set<String> BASELINE_TABLES = Set.of(
            "app_users", "labor_targets", "menu_recipes", "product_supplier_skus", "products",
            "sales_item_recipes", "sales_recipe_links", "sales_reports", "shift_entries", "stock_movements",
            "supplier_invoice_items", "supplier_invoices", "suppliers", "tip_day", "tip_employee", "tip_hours", "tip_period");

    private WorkspaceSchemaMigrations() {}

    static void migrate(DataSource pool, String schema) throws SQLException {
        if (!Set.of("public", WorkspaceDataSource.SCHEMA).contains(schema)) {
            throw new SQLException("Unsupported BarStock migration schema: " + schema);
        }
        // Never baseline an unrelated or partially initialized schema.
        try (var conn = pool.getConnection()) {
            if (!"PostgreSQL".equals(conn.getMetaData().getDatabaseProductName()) || !schema.equals(conn.getSchema())) {
                throw new SQLException("Versioned schema requires PostgreSQL and the expected workspace");
            }
            Set<String> existing = new HashSet<>();
            try (var query = conn.prepareStatement("""
                    SELECT table_name FROM information_schema.tables
                    WHERE table_schema = ? AND table_type = 'BASE TABLE'
                    """)) {
                query.setString(1, schema);
                try (var tables = query.executeQuery()) {
                    while (tables.next()) existing.add(tables.getString(1));
                }
            }
            if (!existing.isEmpty() && !existing.contains(HISTORY) && !existing.containsAll(BASELINE_TABLES)) {
                throw new SQLException("Legacy " + schema + " schema does not match the BarStock baseline; review the migration runbook");
            }
        }
        Flyway.configure()
                .dataSource(pool)
                .defaultSchema(schema)
                .schemas(schema)
                .createSchemas(false)
                .locations("classpath:db/migration/postgresql")
                .baselineVersion("1")
                .baselineOnMigrate(true)
                .cleanDisabled(true)
                .load().migrate();
    }
}
