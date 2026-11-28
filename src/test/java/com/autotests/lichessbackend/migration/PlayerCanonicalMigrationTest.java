package com.autotests.lichessbackend.migration;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;
import java.sql.DriverManager;
import static org.junit.jupiter.api.Assertions.*;

class PlayerCanonicalMigrationTest {
    @Test
    void collisionStopsMigrationBeforeChangingPlayerData() throws Exception {
        var db = com.autotests.lichessbackend.support.PostgresTestDatabase.isolatedSchema();
        db.flyway().target("2").load().migrate();
        try (var c = db.connect(); var s = c.createStatement()) {
            s.execute("INSERT INTO players(username) VALUES ('Alice'), ('alice')");
        }
        assertThrows(FlywayException.class, () -> db.flyway().load().migrate());
        try (var c = db.connect(); var s = c.createStatement();
             var rows = s.executeQuery("SELECT COUNT(*) FROM players")) {
            assertTrue(rows.next());
            assertEquals(2, rows.getInt(1));
        }
    }

    @Test
    void existingDisplayNameIsPreservedAndCanonicalNameIsBackfilled() throws Exception {
        var db = com.autotests.lichessbackend.support.PostgresTestDatabase.isolatedSchema();
        db.flyway().target("2").load().migrate();
        try (var c = db.connect(); var s = c.createStatement()) {
            s.execute("INSERT INTO players(username) VALUES ('Alice')");
        }
        db.flyway().load().migrate();
        try (var c = db.connect(); var s = c.createStatement();
             var rows = s.executeQuery("SELECT username, canonical_username FROM players")) {
            assertTrue(rows.next());
            assertEquals("Alice", rows.getString(1));
            assertEquals("alice", rows.getString(2));
        }
    }
}
