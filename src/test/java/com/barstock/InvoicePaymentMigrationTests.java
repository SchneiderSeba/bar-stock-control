package com.barstock;

import java.sql.DriverManager;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "BARSTOCK_REFERENCE_TEST_JDBC_URL",
        matches = "jdbc:postgresql://(127\\.0\\.0\\.1|localhost):[0-9]+/[A-Za-z0-9_-]+")
class InvoicePaymentMigrationTests {
    @Test void migrationCreatesAnEmptyAuditTableAndDoesNotInventHistoricalPayments() throws Exception {
        try(var db = DriverManager.getConnection(System.getenv("BARSTOCK_REFERENCE_TEST_JDBC_URL"),
                System.getenv().getOrDefault("BARSTOCK_REFERENCE_TEST_PGUSER","postgres"),
                System.getenv().getOrDefault("BARSTOCK_REFERENCE_TEST_PGPASSWORD",""));
            var file = getClass().getResourceAsStream("/db/migration/postgresql/V4__invoice_payment_audit.sql")) {
            db.setAutoCommit(false);
            try(var sql = db.createStatement()) {
                String schema = "paytest_" + UUID.randomUUID().toString().replace("-","");
                sql.execute("CREATE SCHEMA " + schema);
                sql.execute("SET LOCAL search_path TO " + schema);
                sql.execute("CREATE TABLE supplier_invoices(id bigint PRIMARY KEY, status varchar(255) NOT NULL)");
                sql.execute("INSERT INTO supplier_invoices VALUES (1,'PAID'),(2,'PENDING')");
                String migration = new String(file.readAllBytes(), StandardCharsets.UTF_8);
                sql.execute(migration);
                sql.execute(migration);
                try(var rs = sql.executeQuery("SELECT count(*) FROM invoice_payments")) {
                    assertTrue(rs.next()); assertEquals(0, rs.getInt(1));
                }
                try(var rs = sql.executeQuery("SELECT status FROM supplier_invoices WHERE id=1")) {
                    assertTrue(rs.next()); assertEquals("PAID", rs.getString(1));
                }
                String settle = "INSERT INTO invoice_payments(invoice_id,payment_date,recorded_at,recorded_by,previous_status,amount) VALUES (2,current_date,current_timestamp,'fixture','PENDING',12)";
                sql.execute(settle);
                var savepoint = db.setSavepoint();
                assertThrows(java.sql.SQLException.class, () -> sql.execute(settle));
                db.rollback(savepoint);
                var foreignKey = db.setSavepoint();
                assertThrows(java.sql.SQLException.class, () -> sql.execute(settle.replace("VALUES (2,","VALUES (3,")));
                db.rollback(foreignKey);
            } finally { db.rollback(); }
        }
    }
}
