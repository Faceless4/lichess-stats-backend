package db.migration;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;
import java.sql.SQLException;

public class V3__Canonical_players_and_write_locks extends BaseJavaMigration {
    @Override
    public void migrate(Context context) throws SQLException {
        try (var statement = context.getConnection().createStatement()) {
            try (var rows = statement.executeQuery("SELECT LOWER(username) FROM players GROUP BY LOWER(username) HAVING COUNT(*) > 1")) {
                if (rows.next()) throw new SQLException("Resolve case-insensitive player duplicates before applying V3");
            }
            statement.execute("ALTER TABLE players ADD COLUMN canonical_username VARCHAR(255)");
            statement.execute("UPDATE players SET canonical_username = LOWER(username)");
            statement.execute("ALTER TABLE players ALTER COLUMN canonical_username SET NOT NULL");
            statement.execute("ALTER TABLE players ADD CONSTRAINT uq_player_canonical UNIQUE (canonical_username)");
            statement.execute("CREATE TABLE player_write_locks (id INTEGER PRIMARY KEY)");
            for (int id = 0; id < 64; id++) statement.execute("INSERT INTO player_write_locks (id) VALUES (" + id + ")");
        }
    }
}
