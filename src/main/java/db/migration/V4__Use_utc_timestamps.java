package db.migration;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.HashMap;

/** Converts legacy wall-clock values using the installation's explicitly configured source zones. */
public class V4__Use_utc_timestamps extends BaseJavaMigration {
    private static final int BATCH_SIZE = 500;

    @Override
    public void migrate(Context context) throws SQLException {
        var placeholders = context.getConfiguration().getPlaceholders();
        var overrides = parseOffsets(placeholders.getOrDefault("legacyTimestampOffsets", ""));
        var playerSource = new Source(ZoneId.of(placeholders.getOrDefault("legacyPlayerTimeZone", "Europe/Vilnius")), overrides);
        var gameSource = new Source(ZoneId.of(placeholders.getOrDefault("legacyGameTimeZone", "Europe/Vilnius")), overrides);
        Connection connection = context.getConnection();

        // H2 DDL is not transactional: reject ambiguous data before changing any column.
        validate(connection, "players", List.of("created_at", "updated_at"), playerSource);
        validate(connection, "games", List.of("played_at"), gameSource);
        convert(connection, "players", List.of("created_at", "updated_at"), playerSource);
        convert(connection, "games", List.of("played_at"), gameSource);
    }

    private void validate(Connection connection, String table, List<String> columns, Source source) throws SQLException {
        try (var statement = connection.createStatement()) {
            statement.setFetchSize(BATCH_SIZE);
            try (var rows = statement.executeQuery("SELECT id, " + String.join(", ", columns) + " FROM " + table)) {
                while (rows.next()) {
                    for (String column : columns) {
                        source.toInstant(rows.getObject(column, LocalDateTime.class), table, column, rows.getLong("id"));
                    }
                }
            }
        }
    }

    private void convert(Connection connection, String table, List<String> columns, Source source) throws SQLException {
        try (var statement = connection.createStatement()) {
            for (String column : columns) {
                statement.execute("ALTER TABLE " + table + " ADD COLUMN " + column + "_utc TIMESTAMP(6) WITH TIME ZONE");
            }
        }
        String assignments = String.join(", ", columns.stream().map(column -> column + "_utc = ?").toList());
        try (var select = connection.createStatement();
             var update = connection.prepareStatement("UPDATE " + table + " SET " + assignments + " WHERE id = ?")) {
            select.setFetchSize(BATCH_SIZE);
            try (var rows = select.executeQuery("SELECT id, " + String.join(", ", columns) + " FROM " + table)) {
                int pending = 0;
                while (rows.next()) {
                    long id = rows.getLong("id");
                    for (int index = 0; index < columns.size(); index++) {
                        String column = columns.get(index);
                        Instant instant = source.toInstant(rows.getObject(column, LocalDateTime.class), table, column, id);
                        if (instant == null) {
                            update.setNull(index + 1, Types.TIMESTAMP_WITH_TIMEZONE);
                        } else {
                            update.setObject(index + 1, instant.atOffset(ZoneOffset.UTC));
                        }
                    }
                    update.setLong(columns.size() + 1, id);
                    update.addBatch();
                    if (++pending == BATCH_SIZE) {
                        update.executeBatch();
                        pending = 0;
                    }
                }
                if (pending > 0) {
                    update.executeBatch();
                }
            }
        }
        try (var statement = connection.createStatement()) {
            for (String column : columns) {
                statement.execute("ALTER TABLE " + table + " DROP COLUMN " + column);
                statement.execute("ALTER TABLE " + table + " RENAME COLUMN " + column + "_utc TO " + column);
            }
        }
    }

    private Map<String, ZoneOffset> parseOffsets(String settings) {
        var offsets = new HashMap<String, ZoneOffset>();
        if (!settings.isBlank()) {
            for (String entry : settings.split(";")) {
                String[] parts = entry.trim().split("=", 2);
                if (parts.length != 2 || !parts[0].matches("(players\\.(created_at|updated_at)|games\\.played_at)\\.[0-9]+")) {
                    throw new IllegalArgumentException("Invalid legacy timestamp offset key; expected table.column.id=offset");
                }
                if (offsets.putIfAbsent(parts[0], ZoneOffset.of(parts[1].trim())) != null) {
                    throw new IllegalArgumentException("Duplicate legacy timestamp offset: " + parts[0]);
                }
            }
        }
        return Map.copyOf(offsets);
    }

    private record Source(ZoneId zone, Map<String, ZoneOffset> overrides) {
        private Instant toInstant(LocalDateTime value, String table, String column, long id) throws SQLException {
            if (value == null) {
                return null;
            }
            String key = table + "." + column + "." + id;
            var validOffsets = zone.getRules().getValidOffsets(value);
            ZoneOffset explicit = overrides.get(key);
            if (explicit != null && validOffsets.contains(explicit)) {
                return value.toInstant(explicit);
            }
            if (explicit == null && validOffsets.size() == 1) {
                return value.toInstant(validOffsets.getFirst());
            }
            throw new SQLException("Cannot unambiguously convert " + key + " at " + value + " in " + zone
                    + "; resolve DST gaps or supply a verified offset for this row in legacyTimestampOffsets before applying V4");
        }
    }
}
