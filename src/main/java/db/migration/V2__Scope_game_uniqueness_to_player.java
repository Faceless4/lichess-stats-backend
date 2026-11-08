package db.migration;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/** Replaces V1's database-generated constraint without relying on its vendor-specific name. */
public class V2__Scope_game_uniqueness_to_player extends BaseJavaMigration {
    @Override
    public void migrate(Context context) throws SQLException {
        Connection connection = context.getConnection();
        List<String> constraints = findGlobalGameIdConstraints(connection);
        if (constraints.size() != 1) {
            throw new SQLException("Expected one global game ID constraint, found " + constraints.size());
        }
        try (var statement = connection.createStatement()) {
            statement.execute("ALTER TABLE games DROP CONSTRAINT " + quote(constraints.getFirst()));
            statement.execute("ALTER TABLE games ADD CONSTRAINT uq_games_player_lichess "
                    + "UNIQUE (player_id, lichess_game_id)");
        }
    }

    private List<String> findGlobalGameIdConstraints(Connection connection) throws SQLException {
        String sql = """
                SELECT tc.constraint_name
                FROM information_schema.table_constraints tc
                JOIN information_schema.key_column_usage kcu
                  ON tc.constraint_catalog = kcu.constraint_catalog
                 AND tc.constraint_schema = kcu.constraint_schema
                 AND tc.constraint_name = kcu.constraint_name
                WHERE tc.table_schema = ? AND LOWER(tc.table_name) = 'games'
                  AND tc.constraint_type = 'UNIQUE'
                GROUP BY tc.constraint_name
                HAVING COUNT(*) = 1 AND LOWER(MIN(kcu.column_name)) = 'lichess_game_id'
                """;
        List<String> names = new ArrayList<>();
        try (var statement = connection.prepareStatement(sql)) {
            statement.setString(1, connection.getSchema());
            try (var results = statement.executeQuery()) {
                while (results.next()) {
                    names.add(results.getString(1));
                }
            }
        }
        return names;
    }

    private String quote(String identifier) {
        return "\"" + identifier.replace("\"", "\"\"") + "\"";
    }
}
