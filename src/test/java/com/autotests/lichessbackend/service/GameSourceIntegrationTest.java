package com.autotests.lichessbackend.service;

import com.autotests.lichessbackend.dto.LichessGameDto;
import com.autotests.lichessbackend.repository.GameRepository;
import com.autotests.lichessbackend.repository.GameSourceRepository;
import com.autotests.lichessbackend.repository.PlayerRepository;
import com.autotests.lichessbackend.support.PostgresIntegrationSupport;
import com.autotests.lichessbackend.util.GameResult;
import com.autotests.lichessbackend.util.PlayerColor;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
class GameSourceIntegrationTest extends PostgresIntegrationSupport {
    @Autowired PlayerGameImportService importer;
    @Autowired GameSourceRepository sources;
    @Autowired PlayerRepository players;
    @Autowired GameRepository games;
    @Autowired GameReplayService replay;

    private LichessGameDto dto(String id, PlayerColor color) {
        var source = new ChessReplay().source(ChessReplayTest.payload(id, "e4 e5 Nf3", null));
        return new LichessGameDto(id, "opponent", GameResult.DRAW, null, "blitz", true, source.playedAt(), source, color);
    }

    @Test
    void bothPerspectivesShareOneSourceAndCanReplayPositions() {
        importer.storeGames("source-white", List.of(dto("source-shared", PlayerColor.WHITE)));
        importer.storeGames("source-black", List.of(dto("source-shared", PlayerColor.BLACK)));
        assertEquals(1, sources.findByLichessGameIdIn(List.of("source-shared")).size());
        var player = players.findByUsernameIgnoreCase("source-black").orElseThrow();
        var game = games.findByPlayerAndLichessGameIdIn(player, List.of("source-shared")).getFirst();
        var page = replay.positions(game.getId(), 0, 100);
        assertEquals(PlayerColor.BLACK, page.playerColor());
        assertEquals(3, page.totalPlies());
        assertEquals(4, page.positions().size());
        assertEquals("g1f3", page.positions().getLast().precedingMoveUci());
        assertTrue(page.positions().getLast().fen().contains("5N2"));
        assertEquals(1, replay.positions(game.getId(), 3, 1).positions().size());
    }

    @Test
    void repeatedImportBackfillsLegacySourceWithoutDuplicatingTheGame() {
        importer.storeGames("source-backfill", List.of(new LichessGameDto(
                "backfill-game", "opponent", GameResult.DRAW, null, "blitz", true, null)));
        var result = importer.storeGames("source-backfill", List.of(dto("backfill-game", PlayerColor.WHITE)));
        assertEquals(0, result.getImportedGames());
        assertEquals(1, result.getTotalStoredGames());
        var player = players.findByUsernameIgnoreCase("source-backfill").orElseThrow();
        var game = games.findByPlayerAndLichessGameIdIn(player, List.of("backfill-game")).getFirst();
        assertEquals(PlayerColor.WHITE, game.getPlayerColor());
        assertEquals(4, replay.positions(game.getId(), 0, 10).positions().size());
    }
}
