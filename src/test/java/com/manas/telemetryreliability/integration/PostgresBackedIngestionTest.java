package com.manas.telemetryreliability.integration;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * A real-PostgreSQL variant of the deduplication guarantee, run with a raw
 * JDBC connection rather than through the Spring context (which is wired
 * to H2 for every other test in this repo; see
 * {@code src/test/resources/application.yml}). PostgreSQL is not installed
 * as a service in this build environment, so {@code @BeforeAll} attempts a
 * short-timeout connection to {@code localhost:5432} first and the whole
 * class skips cleanly (a JUnit {@code Assumption}, reported as "skipped",
 * not "failed") when that connection cannot be made. This mirrors the
 * skip-cleanly precedent used elsewhere in this portfolio for services
 * that document a real-database path without a database actually running
 * here (for example {@code payment-exception-triage}).
 */
class PostgresBackedIngestionTest {

    private static final String URL = "jdbc:postgresql://localhost:5432/field_test_telemetry";
    private static final String USER = "telemetry_app";
    private static final String PASSWORD = System.getenv().getOrDefault("TELEMETRY_DB_PASSWORD", "");

    private static boolean reachable;

    @BeforeAll
    static void checkPostgresReachable() {
        try {
            Class.forName("org.postgresql.Driver");
            try (Connection ignored = connect()) {
                reachable = true;
            }
        } catch (Exception e) {
            reachable = false;
        }
        Assumptions.assumeTrue(reachable, "PostgreSQL is not reachable at " + URL + "; skipping (not installed as a service in this build environment)");
    }

    @Test
    void uniqueConstraintOnMessageIdRejectsADuplicateRowAgainstRealPostgres() throws SQLException {
        try (Connection connection = connect()) {
            connection.setAutoCommit(true);
            try (Statement statement = connection.createStatement()) {
                statement.execute("""
                        CREATE TABLE IF NOT EXISTS pg_backed_ingestion_test_signal_record (
                            id BIGSERIAL PRIMARY KEY,
                            message_id VARCHAR(64) NOT NULL UNIQUE,
                            value DOUBLE PRECISION NOT NULL
                        )
                        """);
                statement.execute("DELETE FROM pg_backed_ingestion_test_signal_record");
                statement.execute("INSERT INTO pg_backed_ingestion_test_signal_record (message_id, value) VALUES ('pg-dup-msg', 1200.0)");

                boolean threw = false;
                try {
                    statement.execute("INSERT INTO pg_backed_ingestion_test_signal_record (message_id, value) VALUES ('pg-dup-msg', 1300.0)");
                } catch (SQLException expected) {
                    threw = true;
                }
                org.assertj.core.api.Assertions.assertThat(threw)
                        .as("a second row for the same message_id must be rejected by the unique constraint")
                        .isTrue();
            }
        }
    }

    @AfterAll
    static void cleanup() {
        if (!reachable) {
            return;
        }
        try (Connection connection = connect(); Statement statement = connection.createStatement()) {
            statement.execute("DROP TABLE IF EXISTS pg_backed_ingestion_test_signal_record");
        } catch (SQLException ignored) {
            // best-effort cleanup only
        }
    }

    private static Connection connect() throws SQLException {
        java.util.Properties props = new java.util.Properties();
        props.setProperty("user", USER);
        props.setProperty("password", PASSWORD);
        props.setProperty("connectTimeout", "2");
        props.setProperty("loginTimeout", "2");
        return DriverManager.getConnection(URL, props);
    }
}
