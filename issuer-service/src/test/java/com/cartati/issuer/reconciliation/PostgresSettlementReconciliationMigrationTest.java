package com.cartati.issuer.reconciliation;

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
class PostgresSettlementReconciliationMigrationTest {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16");

    @Test
    void appliesV9ReconciliationSchema() throws Exception {
        Flyway.configure()
                .dataSource(
                        POSTGRES.getJdbcUrl(),
                        POSTGRES.getUsername(),
                        POSTGRES.getPassword())
                .baselineOnMigrate(true)
                .baselineVersion("8")
                .locations("classpath:db/migration")
                .target("9")
                .load()
                .migrate();

        try (Connection connection = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(),
                POSTGRES.getPassword());
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("""
                     SELECT table_name
                     FROM information_schema.tables
                     WHERE table_schema = 'public'
                       AND table_name IN ('reconciliation_files', 'reconciliation_discrepancies')
                     ORDER BY table_name
                     """)) {
            assertThat(result.next()).isTrue();
            assertThat(result.getString("table_name")).isEqualTo("reconciliation_discrepancies");
            assertThat(result.next()).isTrue();
            assertThat(result.getString("table_name")).isEqualTo("reconciliation_files");
        }
    }
}
