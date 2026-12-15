package com.cartati.issuer.authorization;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers(disabledWithoutDocker = true)
class PostgresSensitiveDataMigrationTest {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16");

    @Test
    void removesPreviouslyPersistedCvvHashAndCvvContainingFingerprint() throws Exception {
        try (Connection connection = DriverManager.getConnection(
                        POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
                Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE cards (id BIGINT PRIMARY KEY, cvv_hash VARCHAR(64))");
            statement.execute(
                    "CREATE TABLE authorization_records (id BIGINT PRIMARY KEY, request_fingerprint VARCHAR(64) NOT NULL)");
            statement.execute("INSERT INTO cards VALUES (1, 'legacy-cvv-hash')");
            statement.execute("INSERT INTO authorization_records VALUES (1, 'legacy-cvv-fingerprint')");
        }

        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .baselineOnMigrate(true)
                .baselineVersion("0")
                .locations("classpath:db/migration")
                .load()
                .migrate();

        try (Connection connection = DriverManager.getConnection(
                        POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
                Statement statement = connection.createStatement()) {
            assertThat(columnCount(statement, "cards", "cvv_hash")).isZero();
            assertThat(columnCount(statement, "authorization_records", "request_fingerprint")).isZero();
            assertThat(rowCount(statement, "cards")).isEqualTo(1);
            assertThat(rowCount(statement, "authorization_records")).isEqualTo(1);
        }
    }

    private static int columnCount(Statement statement, String table, String column) throws Exception {
        try (ResultSet result = statement.executeQuery("""
                SELECT COUNT(*)
                FROM information_schema.columns
                WHERE table_schema = 'public' AND table_name = '%s' AND column_name = '%s'
                """.formatted(table, column))) {
            result.next();
            return result.getInt(1);
        }
    }

    private static int rowCount(Statement statement, String table) throws Exception {
        try (ResultSet result = statement.executeQuery("SELECT COUNT(*) FROM " + table)) {
            result.next();
            return result.getInt(1);
        }
    }
}
