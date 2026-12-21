package com.cartati.issuer.authorization;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Serializes authorization and reversal decisions for a transaction, including unknown reversals. */
@Component
public class TransactionIdLock {

    private static final ReentrantLock H2_FALLBACK_LOCK = new ReentrantLock(true);

    private final JdbcTemplate jdbcTemplate;

    public TransactionIdLock(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void lock(UUID transactionId) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("Transaction ID lock requires an active transaction");
        }

        String database = jdbcTemplate.execute((ConnectionCallback<String>) connection ->
                connection.getMetaData().getDatabaseProductName());
        if ("PostgreSQL".equals(database)) {
            jdbcTemplate.execute((ConnectionCallback<Void>) connection -> {
                try (PreparedStatement statement = connection.prepareStatement(
                        "select pg_advisory_xact_lock(hashtextextended(?, 0))")) {
                    statement.setString(1, transactionId.toString());
                    try (ResultSet ignored = statement.executeQuery()) {
                        ignored.next();
                    }
                }
                return null;
            });
            return;
        }
        if (!"H2".equals(database)) {
            throw new IllegalStateException("Transaction ID locking is unsupported for database: " + database);
        }

        H2_FALLBACK_LOCK.lock();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                H2_FALLBACK_LOCK.unlock();
            }
        });
    }
}
