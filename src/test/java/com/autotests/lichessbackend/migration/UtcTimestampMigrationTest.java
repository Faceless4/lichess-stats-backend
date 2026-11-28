package com.autotests.lichessbackend.migration;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class UtcTimestampMigrationTest {
    protected com.autotests.lichessbackend.support.PostgresTestDatabase.Database database() {
        return com.autotests.lichessbackend.support.PostgresTestDatabase.isolatedSchema();
    }

    @Test
    void convertsLithuanianWinterAndSummerDatesAndPreservesNulls() throws Exception {
        var db = legacyDatabase();
        try (var connection = db.connect(); var statement = connection.createStatement()) {
            statement.execute("INSERT INTO players(id,username,canonical_username,created_at,updated_at) "
                    + "VALUES (1,'Alice','alice',TIMESTAMP '2026-01-02 12:30:00.123456',TIMESTAMP '2026-07-02 12:30:00')");
            statement.execute("INSERT INTO players(id,username,canonical_username) VALUES (2,'Bob','bob')");
            statement.execute("INSERT INTO games(id,lichess_game_id,opponent_username,result,player_id,played_at) "
                    + "VALUES (1,'winter','bob','WIN',1,TIMESTAMP '2026-01-02 12:30:00'),"
                    + "(2,'summer','bob','DRAW',1,TIMESTAMP '2026-07-02 12:30:00')");
        }
        flyway(db, Map.of()).migrate();
        try (var connection = db.connect(); var statement = connection.createStatement()) {
            statement.execute("SET TIME ZONE 'Pacific/Honolulu'");
            try (var rows = statement.executeQuery("SELECT created_at,updated_at FROM players WHERE id=1")) {
                assertTrue(rows.next());
                assertEquals(Instant.parse("2026-01-02T10:30:00.123456Z"), rows.getObject(1, OffsetDateTime.class).toInstant());
                assertEquals(Instant.parse("2026-07-02T09:30:00Z"), rows.getObject(2, OffsetDateTime.class).toInstant());
            }
            try (var rows = statement.executeQuery("SELECT played_at FROM games ORDER BY id")) {
                assertTrue(rows.next());
                assertEquals(Instant.parse("2026-01-02T10:30:00Z"), rows.getObject(1, OffsetDateTime.class).toInstant());
                assertTrue(rows.next());
                assertEquals(Instant.parse("2026-07-02T09:30:00Z"), rows.getObject(1, OffsetDateTime.class).toInstant());
            }
            try (var rows = statement.executeQuery("SELECT created_at,updated_at FROM players WHERE id=2")) {
                assertTrue(rows.next());
                assertNull(rows.getObject(1));
                assertNull(rows.getObject(2));
            }
        }
    }

    @Test
    void existingUtcGamesCanBePreservedWithAnExplicitSourceZone() throws Exception {
        var db = legacyDatabase();
        try (var connection = db.connect(); var statement = connection.createStatement()) {
            statement.execute("INSERT INTO players(id,username,canonical_username) VALUES (1,'Alice','alice')");
            statement.execute("INSERT INTO games(lichess_game_id,opponent_username,result,player_id,played_at) "
                    + "VALUES ('already-utc','bob','WIN',1,TIMESTAMP '2026-01-02 12:30:00')");
        }
        flyway(db, Map.of("legacyGameTimeZone", "UTC")).migrate();
        try (var connection = db.connect(); var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT played_at FROM games")) {
            assertTrue(rows.next());
            assertEquals(Instant.parse("2026-01-02T12:30:00Z"), rows.getObject(1, OffsetDateTime.class).toInstant());
        }
    }

    @Test
    void dstOverlapAndGapStopMigrationBeforeChangingAnyColumn() throws Exception {
        for (String date : new String[]{"2026-10-25 03:30:00", "2026-03-29 03:30:00"}) {
            var db = legacyDatabase();
            try (var connection = db.connect(); var statement = connection.createStatement()) {
                statement.execute("INSERT INTO players(id,username,canonical_username,created_at) "
                        + "VALUES (1,'Alice','alice',TIMESTAMP '" + date + "')");
            }
            assertThrows(FlywayException.class, () -> flyway(db, Map.of()).migrate());
            try (var connection = db.connect(); var statement = connection.createStatement();
                 var rows = statement.executeQuery("SELECT created_at FROM players WHERE id=1")) {
                assertTrue(rows.next());
                assertEquals(java.time.LocalDateTime.parse(date.replace(' ', 'T')),
                        rows.getObject(1, java.time.LocalDateTime.class));
            }
            try (var connection = db.connect(); var statement = connection.prepareStatement("""
                    SELECT data_type FROM information_schema.columns
                    WHERE table_schema = ? AND LOWER(table_name)='players' AND LOWER(column_name)='created_at'
                    """)) {
                statement.setString(1, db.schema());
                try (var rows = statement.executeQuery()) {
                    assertTrue(rows.next());
                    assertEquals("timestamp", rows.getString(1).replace(" without time zone", "").toLowerCase());
                }
            }
        }
    }

    @Test
    void conversionBatchesPreserveEveryRow() throws Exception {
        var db = legacyDatabase();
        try (var connection = db.connect(); var insert = connection.prepareStatement(
                "INSERT INTO players(username,canonical_username,created_at) VALUES (?,?,TIMESTAMP '2026-01-02 12:30:00')")) {
            for (int i = 0; i < 501; i++) {
                insert.setString(1, "batch" + i);
                insert.setString(2, "batch" + i);
                insert.addBatch();
            }
            insert.executeBatch();
        }
        flyway(db, Map.of()).migrate();
        try (var connection = db.connect(); var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT created_at FROM players")) {
            int converted = 0;
            while (rows.next()) {
                assertEquals(Instant.parse("2026-01-02T10:30:00Z"), rows.getObject(1, OffsetDateTime.class).toInstant());
                converted++;
            }
            assertEquals(501, converted);
        }
    }

    @Test
    void verifiedOffsetsCanDisambiguateBothSidesOfTheAutumnOverlap() throws Exception {
        var db = legacyDatabase();
        try (var connection = db.connect(); var statement = connection.createStatement()) {
            statement.execute("INSERT INTO players(id,username,canonical_username,created_at) VALUES "
                    + "(1,'Summer','summer',TIMESTAMP '2026-10-25 03:30:00'),"
                    + "(2,'Winter','winter',TIMESTAMP '2026-10-25 03:30:00')");
        }
        flyway(db, Map.of("legacyTimestampOffsets", "players.created_at.1=+03:00;players.created_at.2=+02:00")).migrate();
        try (var connection = db.connect(); var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT created_at FROM players ORDER BY id")) {
            assertTrue(rows.next());
            assertEquals(Instant.parse("2026-10-25T00:30:00Z"), rows.getObject(1, OffsetDateTime.class).toInstant());
            assertTrue(rows.next());
            assertEquals(Instant.parse("2026-10-25T01:30:00Z"), rows.getObject(1, OffsetDateTime.class).toInstant());
        }
    }

    private com.autotests.lichessbackend.support.PostgresTestDatabase.Database legacyDatabase() {
        var db = database();
        Flyway.configure().dataSource(db.url(), db.username(), db.password())
                .schemas(db.schema()).defaultSchema(db.schema()).target("3").load().migrate();
        return db;
    }

    private Flyway flyway(com.autotests.lichessbackend.support.PostgresTestDatabase.Database db, Map<String, String> placeholders) {
        return Flyway.configure().dataSource(db.url(), db.username(), db.password())
                .schemas(db.schema()).defaultSchema(db.schema()).placeholders(placeholders).load();
    }
}
