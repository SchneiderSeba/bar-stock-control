package com.barstock.demo;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Opt-in: use only a disposable PostgreSQL instance; both pools target the same database. */
@EnabledIfEnvironmentVariable(named = "BARSTOCK_REFERENCE_TEST_JDBC_URL", matches = "jdbc:postgresql://(localhost|127\\.0\\.0\\.1)(:[0-9]+)?/.*")
class WorkspaceLockPostgresTests {
    @Test
    void cleanupWaitsForAnotherPoolWithoutBlockingLiveReads() throws Exception {
        var settings = new DataSourceProperties();
        settings.setUrl(System.getenv("BARSTOCK_REFERENCE_TEST_JDBC_URL"));
        settings.setDriverClassName("org.postgresql.Driver");
        settings.setUsername(System.getenv().getOrDefault("PGUSER", "postgres"));
        settings.setPassword(System.getenv().getOrDefault("PGPASSWORD", ""));
        var tasks = Executors.newSingleThreadExecutor();
        try (var first = new WorkspaceDataSource(settings, versioned()); var second = new WorkspaceDataSource(settings, versioned())) {
            first.initialize();
            second.initialize();
            try (var ready = first.enterDemo(false)) {}
            try (var ready = second.enterDemo(false)) {}
            var trying = new CountDownLatch(1);
            java.util.concurrent.Future<String> exclusive;
            try (var reading = first.enterDemo(false)) {
                exclusive = tasks.submit(() -> {
                    trying.countDown();
                    try (var lock = second.enterDemo(true); var connection = second.getConnection()) {
                        return connection.getSchema();
                    }
                });
                assertTrue(trying.await(3, TimeUnit.SECONDS));
                assertThrows(TimeoutException.class, () -> exclusive.get(300, TimeUnit.MILLISECONDS));
                try (var connection = second.getConnection()) {
                    assertEquals("public", connection.getSchema(), "the demo lock must not redirect or delay the live workspace");
                }
            }
            assertEquals(WorkspaceDataSource.SCHEMA, exclusive.get(5, TimeUnit.SECONDS));
        } finally {
            tasks.shutdownNow();
        }
    }
    private static boolean versioned() {
        return Boolean.parseBoolean(System.getenv("BARSTOCK_VERSIONED_SCHEMA"));
    }
}
