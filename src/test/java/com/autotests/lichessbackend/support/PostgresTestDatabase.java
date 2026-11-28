package com.autotests.lichessbackend.support;

import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.flywaydb.core.Flyway;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.UUID;

/** Only explicit test credentials or an isolated Testcontainers database are used. */
public final class PostgresTestDatabase {
    public record Database(String url, String username, String password, String schema) {
        public Connection connect() throws SQLException {
            var connection = DriverManager.getConnection(url, username, password);
            connection.setSchema(schema);
            return connection;
        }

        public FluentConfiguration flyway() {
            return Flyway.configure().dataSource(url, username, password).schemas(schema).defaultSchema(schema);
        }
    }

    private static class Shared {
        private static final Database DATABASE = initialize();
    }

    private PostgresTestDatabase() {}

    public static Database shared() { return Shared.DATABASE; }

    public static Database isolatedSchema() {
        var shared = shared();
        return new Database(shared.url(), shared.username(), shared.password(),
                "test_" + UUID.randomUUID().toString().replace("-", ""));
    }

    private static Database initialize() {
        String url = System.getenv("TEST_DATABASE_URL");
        if (url != null && !url.isBlank()) {
            if (!url.startsWith("jdbc:postgresql:") || !url.matches(".*[/]lichess_test(?:_[a-z0-9]+)?(?:[?].*)?")) {
                throw new IllegalArgumentException("TEST_DATABASE_URL must identify an isolated PostgreSQL lichess_test database");
            }
            String user = System.getenv("TEST_DATABASE_USERNAME");
            String password = System.getenv("TEST_DATABASE_PASSWORD");
            if (user == null || password == null) {
                throw new IllegalArgumentException("TEST_DATABASE_USERNAME and TEST_DATABASE_PASSWORD are required");
            }
            return new Database(url, user, password, "public");
        }
        var container = new PostgreSQLContainer<>("postgres:18-alpine").withDatabaseName("lichess_test");
        container.start();
        return new Database(container.getJdbcUrl(), container.getUsername(), container.getPassword(), "public");
    }
}
