package com.autotests.lichessbackend.migration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import java.sql.DriverManager;
import java.sql.SQLException;
import static org.junit.jupiter.api.Assertions.*;

class GameUniquenessMigrationTest {
    @Test
    void upgradePreservesDataAndScopesUniquenessToPlayer() throws Exception {
        String url = "jdbc:h2:mem:migration_upgrade;DB_CLOSE_DELAY=-1";
        Flyway.configure().dataSource(url, "sa", "").target("1").load().migrate();
        try (var connection = DriverManager.getConnection(url, "sa", "");
             var statement = connection.createStatement()) {
            statement.execute("INSERT INTO players (id, username) VALUES (1, 'alice'), (2, 'bob')");
            statement.execute("INSERT INTO games (id, lichess_game_id, opponent_username, result, player_id) "
                    + "VALUES (10, 'shared', 'bob', 'WIN', 1)");
        }
        Flyway.configure().dataSource(url, "sa", "").target("2").load().migrate();
        try (var connection = DriverManager.getConnection(url, "sa", "");
             var statement = connection.createStatement()) {
            try (var rows = statement.executeQuery("SELECT id, result FROM games WHERE player_id = 1")) {
                assertTrue(rows.next());
                assertEquals(10, rows.getLong("id"));
                assertEquals("WIN", rows.getString("result"));
            }
            statement.execute("INSERT INTO games (id, lichess_game_id, opponent_username, result, player_id) "
                    + "VALUES (11, 'shared', 'alice', 'LOSS', 2)");
            assertThrows(SQLException.class, () -> statement.execute(
                    "INSERT INTO games (id, lichess_game_id, opponent_username, result, player_id) "
                            + "VALUES (12, 'shared', 'alice', 'LOSS', 2)"));
        }
    }
}
