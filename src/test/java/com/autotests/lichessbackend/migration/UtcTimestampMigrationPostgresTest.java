package com.autotests.lichessbackend.migration;

import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.UUID;

@Testcontainers
class UtcTimestampMigrationPostgresTest extends UtcTimestampMigrationTest {
    @Container
    static final PostgreSQLContainer<?> DATABASE = new PostgreSQLContainer<>("postgres:17-alpine");

    @Override
    protected Database database() {
        return new Database(DATABASE.getJdbcUrl(), DATABASE.getUsername(), DATABASE.getPassword(),
                "utc_" + UUID.randomUUID().toString().replace("-", ""));
    }
}
