package com.barstock.demo;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.boot.orm.jpa.hibernate.SpringImplicitNamingStrategy;
import org.springframework.jdbc.datasource.AbstractDataSource;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/** Same entity mappings, separate connection pools and SQL namespace. Demo never falls back to live. */
public final class WorkspaceDataSource extends AbstractDataSource implements AutoCloseable {
    static final String SCHEMA = "barstock_demo";
    private final DataSourceProperties properties;
    private final HikariDataSource live;
    private HikariDataSource demo;
    private volatile boolean liveSchemaChecked;
    private final ThreadLocal<Boolean> demoRequest = new ThreadLocal<>();
    private final ReentrantReadWriteLock demoLock = new ReentrantReadWriteLock(true);

    WorkspaceDataSource(DataSourceProperties properties) {
        this.properties = properties;
        this.live = pool();
    }

    private HikariDataSource pool() {
        return properties.initializeDataSourceBuilder().type(HikariDataSource.class).build();
    }

    private synchronized HikariDataSource demoPool() throws SQLException {
        if (demo != null) return demo;
        try (var conn = getConnection(); var check = conn.prepareStatement(
                "SELECT schema_name FROM information_schema.schemata WHERE schema_name = ?")) {
            check.setString(1, SCHEMA);
            try (var result = check.executeQuery()) {
                if (!result.next()) {
                    try (var sql = conn.createStatement()) { sql.execute("CREATE SCHEMA IF NOT EXISTS " + SCHEMA); }
                }
            }
        }
        var candidate = pool();
        candidate.setSchema(SCHEMA);
        candidate.setMaximumPoolSize(4);
        candidate.setMinimumIdle(0);
        var schemaBuilder = new LocalContainerEntityManagerFactoryBean();
        try {
            try (var connection = checked(candidate.getConnection())) {
                // Check the schema before Hibernate can issue any DDL.
            }
            schemaBuilder.setPersistenceUnitName("barstock-demo-schema-initializer");
            schemaBuilder.setDataSource(candidate);
            schemaBuilder.setPackagesToScan("com.barstock.model");
            schemaBuilder.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            schemaBuilder.setJpaPropertyMap(Map.of(
                "hibernate.hbm2ddl.auto", "update",
                "hibernate.hbm2ddl.halt_on_error", "true",
                "hibernate.default_schema", SCHEMA,
                "hibernate.implicit_naming_strategy", SpringImplicitNamingStrategy.class.getName(),
                "hibernate.physical_naming_strategy", "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"
            ));
            schemaBuilder.afterPropertiesSet();
            schemaBuilder.destroy();
            demo = candidate;
            return demo;
        } catch (RuntimeException | SQLException e) {
            candidate.close();
            throw e;
        }
    }

    Scope enterDemo(boolean exclusive) throws SQLException {
        var lock = exclusive ? demoLock.writeLock() : demoLock.readLock();
        lock.lock();
        try {
            demoPool();
            demoRequest.set(true);
            return () -> { demoRequest.remove(); lock.unlock(); };
        } catch (RuntimeException | SQLException e) {
            lock.unlock();
            throw e;
        }
    }

    void requireDemo() {
        if (!Boolean.TRUE.equals(demoRequest.get())) throw new IllegalStateException("Test workspace required");
    }

    private Connection checked(Connection connection) throws SQLException {
        boolean valid = false;
        try {
            if (!SCHEMA.equals(connection.getSchema())) throw new SQLException("Test schema not selected");
            valid = true;
            return connection;
        } finally {
            if (!valid) connection.close();
        }
    }

    @Override public Connection getConnection() throws SQLException {
        if (Boolean.TRUE.equals(demoRequest.get())) return checked(demoPool().getConnection());
        var connection = live.getConnection();
        if (liveSchemaChecked) return connection;
        boolean valid = false;
        try {
            if (SCHEMA.equals(connection.getSchema())) throw new SQLException("Live connection must not use the test schema");
            liveSchemaChecked = true;
            valid = true;
            return connection;
        } finally {
            if (!valid) connection.close();
        }
    }

    @Override public Connection getConnection(String user, String password) throws SQLException {
        throw new java.sql.SQLFeatureNotSupportedException("Use configured workspace credentials");
    }

    @Override public synchronized void close() {
        if (demo != null) demo.close();
        live.close();
    }

    @FunctionalInterface interface Scope extends AutoCloseable { @Override void close(); }
}
