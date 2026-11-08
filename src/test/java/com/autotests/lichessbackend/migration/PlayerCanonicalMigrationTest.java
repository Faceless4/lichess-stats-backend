package com.autotests.lichessbackend.migration;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;
import java.sql.DriverManager;
import static org.junit.jupiter.api.Assertions.*;

class PlayerCanonicalMigrationTest {
    @Test
    void collisionStopsMigrationBeforeChangingPlayerData() throws Exception {
        String url = "jdbc:h2:mem:canonical_collision;DB_CLOSE_DELAY=-1";
        Flyway.configure().dataSource(url, "sa", "").target("2").load().migrate();
        try (var c = DriverManager.getConnection(url, "sa", ""); var s = c.createStatement()) {
            s.execute("INSERT INTO players(username) VALUES ('Alice'), ('alice')");
        }
        assertThrows(FlywayException.class, () -> Flyway.configure().dataSource(url, "sa", "").load().migrate());
        try (var c = DriverManager.getConnection(url, "sa", ""); var s = c.createStatement();
             var rows = s.executeQuery("SELECT COUNT(*) FROM players")) {
            assertTrue(rows.next());
            assertEquals(2, rows.getInt(1));
        }
    }

    @Test
    void existingDisplayNameIsPreservedAndCanonicalNameIsBackfilled() throws Exception {
        String url = "jdbc:h2:mem:canonical_upgrade;DB_CLOSE_DELAY=-1";
        Flyway.configure().dataSource(url, "sa", "").target("2").load().migrate();
        try (var c = DriverManager.getConnection(url, "sa", ""); var s = c.createStatement()) {
            s.execute("INSERT INTO players(username) VALUES ('Alice')");
        }
        Flyway.configure().dataSource(url, "sa", "").load().migrate();
        try (var c = DriverManager.getConnection(url, "sa", ""); var s = c.createStatement();
             var rows = s.executeQuery("SELECT username, canonical_username FROM players")) {
            assertTrue(rows.next());
            assertEquals("Alice", rows.getString(1));
            assertEquals("alice", rows.getString(2));
        }
    }
}
