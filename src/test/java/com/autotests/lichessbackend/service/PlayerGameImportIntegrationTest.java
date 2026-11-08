package com.autotests.lichessbackend.service;

import com.autotests.lichessbackend.dto.LichessGameDto;
import com.autotests.lichessbackend.repository.*;
import com.autotests.lichessbackend.util.GameResult;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
class PlayerGameImportIntegrationTest {
    @Autowired PlayerGameImportService importer;
    @Autowired GameRepository games;
    @Autowired PlayerRepository players;

    @Test
    void repeatedImportDoesNotDuplicateGames() {
        var dto = new LichessGameDto("repeat-game", "bob", GameResult.WIN, "Italian", "blitz", true, null);
        var first = importer.storeGames("import-alice", List.of(dto));
        var second = importer.storeGames("import-alice", List.of(dto));
        assertAll(() -> assertEquals(1, first.getImportedGames()),
                () -> assertEquals(0, second.getImportedGames()),
                () -> assertEquals(1, second.getTotalStoredGames()));
    }

    @Test
    void rollsBackNewPlayerAndGamesWhenOneRecordIsInvalid() {
        var valid = new LichessGameDto("rollback-game", "bob", GameResult.WIN, null, null, null, null);
        var invalid = new LichessGameDto("invalid-game", null, GameResult.WIN, null, null, null, null);
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class, () -> importer.storeGames("rollback-player", List.of(valid, invalid)));
        assertTrue(players.findByUsernameIgnoreCase("rollback-player").isEmpty());
        assertFalse(games.existsByLichessGameId("rollback-game"));
    }

    @Autowired StatsService stats;

    @Test
    void sameGameIsStoredForBothPlayersWithOppositeResults() {
        var aliceGame = new LichessGameDto("shared-game", "shared-bob", GameResult.WIN, "Italian", "blitz", true, null);
        var bobGame = new LichessGameDto("shared-game", "shared-alice", GameResult.LOSS, "Italian", "blitz", true, null);
        importer.storeGames("shared-alice", List.of(aliceGame));
        importer.storeGames("shared-bob", List.of(bobGame));
        var repeated = importer.storeGames("shared-bob", List.of(bobGame));
        assertAll(() -> assertEquals(1, stats.getStats("shared-alice").getWins()),
                () -> assertEquals(1, stats.getStats("shared-bob").getLosses()),
                () -> assertEquals(1, repeated.getTotalStoredGames()),
                () -> assertEquals(0, repeated.getImportedGames()));
    }
}
