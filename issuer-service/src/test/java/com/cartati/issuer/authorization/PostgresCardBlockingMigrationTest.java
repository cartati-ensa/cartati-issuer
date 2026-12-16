
package com.cartati.issuer.authorization;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers(disabledWithoutDocker = true)
class PostgresCardBlockingMigrationTest {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16");

    @Test
    void shouldApplyCardBlockingMigrations()
            throws Exception {

        // 1. Simuler une ancienne base de donnees
        try (Connection connection = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(),
                POSTGRES.getPassword());
             Statement statement = connection.createStatement()) {

            statement.execute("""
                CREATE TABLE accounts (
                    id BIGINT PRIMARY KEY,
                    account_number VARCHAR(64) NOT NULL
                )
                """);

            statement.execute("""
                INSERT INTO accounts
                VALUES (1, 'ACC-MIGRATION-TEST')
                """);

            statement.execute("""
                CREATE TABLE cards (
                    id BIGINT PRIMARY KEY,
                    cvv_hash VARCHAR(64)
                )
                """);

            statement.execute("""
                CREATE TABLE authorization_records (
                    id BIGINT PRIMARY KEY,
                    request_fingerprint VARCHAR(64) NOT NULL
                )
                """);
        }

        // 2. Appliquer uniquement la migration V1
        Flyway.configure()
                .dataSource(
                        POSTGRES.getJdbcUrl(),
                        POSTGRES.getUsername(),
                        POSTGRES.getPassword())
                .baselineOnMigrate(true)
                .baselineVersion("0")
                .locations("classpath:db/migration")
                .target("1")
                .load()
                .migrate();

        // 3. Appliquer les nouvelles migrations
        Flyway.configure()
                .dataSource(
                        POSTGRES.getJdbcUrl(),
                        POSTGRES.getUsername(),
                        POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .load()
                .migrate();

        try (Connection connection = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(),
                POSTGRES.getPassword());
             Statement statement = connection.createStatement()) {

            // 4. Verifier la conservation du compte
            try (ResultSet result = statement.executeQuery("""
                    SELECT account_number, owner_user_id
                    FROM accounts WHERE id = 1
                    """)) {

                assertThat(result.next()).isTrue();

                assertThat(result.getString("account_number"))
                        .isEqualTo("ACC-MIGRATION-TEST");

                assertThat(result.getObject("owner_user_id"))
                        .isNull();
            }

            // 5. Verifier le nouveau champ UUID
            UUID ownerId = UUID.randomUUID();

            try (var update = connection.prepareStatement("""
                    UPDATE accounts
                    SET owner_user_id = ?
                    WHERE id = 1
                    """)) {

                update.setObject(1, ownerId);
                assertThat(update.executeUpdate()).isEqualTo(1);
            }

            try (ResultSet result = statement.executeQuery("""
                    SELECT owner_user_id
                    FROM accounts WHERE id = 1
                    """)) {

                assertThat(result.next()).isTrue();

                assertThat(result.getObject(
                        "owner_user_id", UUID.class))
                        .isEqualTo(ownerId);
            }

            // 6. Verifier la table d'audit
            try (var insert = connection.prepareStatement("""
                    INSERT INTO card_blocking_events (
                        card_id,
                        actor_id,
                        previous_status,
                        new_status,
                        reason,
                        blocked_at
                    )
                    VALUES (?, ?, 'ACTIVE', 'BLOCKED',
                            'LOSS', CURRENT_TIMESTAMP)
                    """)) {

                insert.setLong(1, 1L);
                insert.setObject(2, ownerId);

                assertThat(insert.executeUpdate()).isEqualTo(1);
            }

            try (ResultSet result = statement.executeQuery("""
                    SELECT COUNT(*) FROM card_blocking_events
                    """)) {

                assertThat(result.next()).isTrue();
                assertThat(result.getInt(1)).isEqualTo(1);
            }
        }
    }
}
