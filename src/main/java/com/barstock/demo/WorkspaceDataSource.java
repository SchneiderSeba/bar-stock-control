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
    private final boolean versioned;
    private final boolean multi;
    private HikariDataSource demoCoordination;
    private HikariDataSource demo;
    private volatile boolean liveSchemaChecked;
    private final ThreadLocal<Boolean> demoRequest = new ThreadLocal<>();
    private final ReentrantReadWriteLock demoLock = new ReentrantReadWriteLock(true);

    WorkspaceDataSource(DataSourceProperties properties, boolean versioned) {
        this(properties,versioned,false);
    }

    WorkspaceDataSource(DataSourceProperties properties, boolean versioned, boolean multi) {
        this.multi=multi;
        this.properties = properties;
        this.versioned = versioned;
        this.live = pool();
    }

    void initialize() throws SQLException {
        try (var conn = getConnection()) {
            if ("PostgreSQL".equals(conn.getMetaData().getDatabaseProductName())) {
                // Waiting for demo maintenance must not exhaust the live request pool.
                demoCoordination = pool();
                demoCoordination.setPoolName("barstock-demo-coordination");
                demoCoordination.setMaximumPoolSize(4);
                demoCoordination.setMinimumIdle(0);
                demoCoordination.setConnectionTimeout(3500);
            }
        }
        if(multi){
            if(versioned)throw new SQLException("Multiempresa requiere migración administrativa separada");
            try(var conn=live.getConnection()){com.barstock.tenant.TenantDatabase.validate(conn,"public");}
            try(var conn=live.getConnection()){com.barstock.tenant.TenantDatabase.validate(conn,SCHEMA);}
        }else {try(var conn=live.getConnection()){if("PostgreSQL".equals(conn.getMetaData().getDatabaseProductName())){try(var q=conn.prepareStatement("SELECT to_regclass('public.companies') IS NOT NULL");var r=q.executeQuery()){r.next();if(r.getBoolean(1))throw new SQLException("Multiempresa migrada; no iniciar en modo legado");}}}
            if(versioned)WorkspaceSchemaMigrations.migrate(live,"public");
        }
    }

    private HikariDataSource pool() {
        return properties.initializeDataSourceBuilder().type(HikariDataSource.class).build();
    }

    private synchronized HikariDataSource demoPool() throws SQLException {
        if (demo != null) return demo;
        try (var lease = databaseDemoLock(true)) {
            return initializeDemoPool();
        }
    }

    private HikariDataSource initializeDemoPool() throws SQLException {
        if (demo != null) return demo;
        if(multi){var candidate=pool();candidate.setSchema(SCHEMA);candidate.setMaximumPoolSize(4);candidate.setMinimumIdle(0);try(var c=checked(candidate.getConnection())){com.barstock.tenant.TenantDatabase.validate(c,SCHEMA);}catch(SQLException e){candidate.close();throw e;}demo=candidate;return demo;}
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
            if (versioned) WorkspaceSchemaMigrations.migrate(candidate, SCHEMA);
            schemaBuilder.setPersistenceUnitName("barstock-demo-schema-initializer");
            schemaBuilder.setDataSource(candidate);
            schemaBuilder.setPackagesToScan("com.barstock.model");
            schemaBuilder.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            schemaBuilder.setJpaPropertyMap(Map.of(
                "hibernate.hbm2ddl.auto", versioned ? "validate" : "update",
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
            var lease = databaseDemoLock(exclusive);
            demoRequest.set(true);
            return () -> {
                demoRequest.remove();
                try { lease.close(); } finally { lock.unlock(); }
            };
        } catch (RuntimeException | SQLException e) {
            lock.unlock();
            throw e;
        }
    }

    // Transaction-scoped PostgreSQL advisory lock coordinates replicas without holding a demo data
    // transaction open. Both pools share one PostgreSQL database; the lock connection is separate.
    private Scope databaseDemoLock(boolean exclusive) throws SQLException {
        if (demoCoordination == null) return () -> {};
        var connection = demoCoordination.getConnection();
        try {
            connection.setAutoCommit(false);
            String function = exclusive ? "pg_advisory_xact_lock" : "pg_advisory_xact_lock_shared";
            try (var statement = connection.prepareStatement("SELECT " + function + "(?, ?)")) {
                statement.setInt(1, 0x4253544B); // BarStock namespace, shared across processes.
                statement.setInt(2, 1);          // Demo workspace; never taken by live requests.
                statement.setQueryTimeout(15);
                statement.execute();
            }
            return () -> {
                try (connection) { connection.rollback(); }
                catch (SQLException e) { throw new IllegalStateException("Could not release the demo workspace lock", e); }
            };
        } catch (SQLException | RuntimeException e) {
            try { connection.close(); } catch (SQLException close) { e.addSuppressed(close); }
            throw e;
        }
    }

    /** Pool gauges only: no JDBC checkout, query, tenant selection or readiness claim. */
    public Map<String,Number> livePoolMetrics() {
        var pool=live.getHikariPoolMXBean();
        if(pool==null||live.isClosed())return Map.of();
        int max=live.getMaximumPoolSize(), active=pool.getActiveConnections();
        if(max<=0||active<0)return Map.of();
        return Map.of("db_connections_active",active,"db_connections_max",max);
    }

    public boolean isDemo() { return Boolean.TRUE.equals(demoRequest.get()); }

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
        if (Boolean.TRUE.equals(demoRequest.get())) return scoped(checked(demoPool().getConnection()));
        var connection = live.getConnection();
        if (liveSchemaChecked) return scoped(connection);
        boolean valid = false;
        try {
            if (SCHEMA.equals(connection.getSchema())) throw new SQLException("Live connection must not use the test schema");
            liveSchemaChecked = true;
            valid = true;
            return scoped(connection);
        } finally {
            if (!valid) connection.close();
        }
    }

    private Connection scoped(Connection c)throws SQLException{return multi?com.barstock.tenant.TenantDatabase.scope(c):c;}

    @Override public Connection getConnection(String user, String password) throws SQLException {
        throw new java.sql.SQLFeatureNotSupportedException("Use configured workspace credentials");
    }

    @Override public synchronized void close() {
        if (demo != null) demo.close();
        if (demoCoordination != null) demoCoordination.close();
        live.close();
    }

    @FunctionalInterface interface Scope extends AutoCloseable { @Override void close(); }
}
