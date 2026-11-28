package com.autotests.lichessbackend.service;

import com.autotests.lichessbackend.dto.LichessGameDto;
import com.autotests.lichessbackend.entity.GameSource;
import com.autotests.lichessbackend.integration.lichess.GameSourceData;
import com.autotests.lichessbackend.repository.GameSourceRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Component
public class GameSourceStore {
    private final JdbcTemplate jdbc;
    private final GameSourceRepository sources;

    public GameSourceStore(JdbcTemplate jdbc, GameSourceRepository sources) {
        this.jdbc = jdbc;
        this.sources = sources;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Map<String, GameSource> store(List<LichessGameDto> games) {
        var inputs = games.stream().map(LichessGameDto::getSource).filter(java.util.Objects::nonNull)
                .collect(Collectors.toMap(GameSourceData::key, source -> source, (first, duplicate) -> first))
                .values().stream().sorted(Comparator.comparing(GameSourceData::key)).toList();
        if (inputs.isEmpty()) return Map.of();
        jdbc.batchUpdate("""
                INSERT INTO game_sources(lichess_game_id,content_hash,white_name,black_name,variant,initial_fen,
                    san_moves,uci_moves,pgn,status,winner,played_at,replayable)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?) ON CONFLICT (lichess_game_id,content_hash) DO NOTHING
                """, inputs, 100, (statement, source) -> {
            statement.setString(1, source.lichessGameId());
            statement.setString(2, source.contentHash());
            statement.setString(3, source.whiteName());
            statement.setString(4, source.blackName());
            statement.setString(5, source.variant());
            statement.setString(6, source.initialFen());
            statement.setString(7, source.sanMoves());
            statement.setString(8, source.uciMoves());
            statement.setString(9, source.pgn());
            statement.setString(10, source.status());
            statement.setString(11, source.winner());
            statement.setObject(12, source.playedAt().atOffset(ZoneOffset.UTC));
            statement.setBoolean(13, source.replayable());
        });
        return sources.findByLichessGameIdIn(inputs.stream().map(GameSourceData::lichessGameId).distinct().toList())
                .stream().collect(Collectors.toMap(GameSource::key, source -> source));
    }
}
