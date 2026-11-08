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
        assertTrue(games.findByLichessGameId("rollback-game").isEmpty());
    }
}
