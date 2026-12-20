package com.barstock.tips;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.hibernate.Session;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Connection;
import java.sql.SQLException;

@Component
class TipPeriodCreationGuard {
    @PersistenceContext
    private EntityManager entities;

    @Transactional(propagation = Propagation.MANDATORY)
    public void acquire() {
        // Use the current transaction connection. The unqualified name intentionally
        // selects the workspace's own row (real or demo), without crossing schemas.
        entities.unwrap(Session.class).doWork(connection -> {
            if (lockExisting(connection)) return;
            String insert = switch (connection.getMetaData().getDatabaseProductName()) {
                case "PostgreSQL" -> "insert into tip_period_creation_lock (id) values (1) on conflict (id) do nothing";
                case "H2" -> "merge into tip_period_creation_lock (id) key (id) values (1)";
                default -> throw new SQLException("Unsupported database for tip-period locking");
            };
            try (var statement = connection.prepareStatement(insert)) {
                statement.executeUpdate();
            }
            if (!lockExisting(connection)) throw new SQLException("Tip-period creation lock is unavailable");
        });
    }

    private static boolean lockExisting(Connection connection) throws SQLException {
        try (var query = connection.prepareStatement("select id from tip_period_creation_lock where id = 1 for update");
             var row = query.executeQuery()) {
            return row.next();
        }
    }
}
