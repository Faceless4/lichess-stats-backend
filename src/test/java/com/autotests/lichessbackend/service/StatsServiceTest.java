package com.autotests.lichessbackend.service;

import com.autotests.lichessbackend.entity.Game;
import com.autotests.lichessbackend.entity.Player;
import com.autotests.lichessbackend.repository.GameRepository;
import com.autotests.lichessbackend.util.GameResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StatsServiceTest {
    @Mock PlayerService players;
    @Mock GameRepository games;
    @InjectMocks StatsService service;

    @Test
    void aggregatesResultsAndNormalizesMissingOpenings() {
        Player player = new Player();
        player.setUsername("alice");
        when(players.getPlayerEntity("alice")).thenReturn(player);
        when(games.findAllByPlayer(player)).thenReturn(List.of(
                game(GameResult.WIN, "Italian"), game(GameResult.WIN, "Italian"),
                game(GameResult.LOSS, null), game(GameResult.DRAW, " ")));
        var stats = service.getStats("alice");
        assertAll(() -> assertEquals(4, stats.getTotalGames()),
                () -> assertEquals(2, stats.getWins()),
                () -> assertEquals(1, stats.getLosses()),
                () -> assertEquals(1, stats.getDraws()),
                () -> assertEquals(2L, stats.getMostPlayedOpenings().get("Unknown opening")),
                () -> assertEquals(2L, stats.getMostPlayedOpenings().get("Italian")));
    }

    @Test
    void returnsZeroStatisticsForPlayerWithoutGames() {
        Player player = new Player();
        when(players.getPlayerEntity("alice")).thenReturn(player);
        when(games.findAllByPlayer(player)).thenReturn(List.of());
        var stats = service.getStats("alice");
        assertEquals(0, stats.getTotalGames());
        assertTrue(stats.getMostPlayedOpenings().isEmpty());
    }

    @Test
    void topFiveOpeningsUseAlphabeticalTieBreakRegardlessOfInputOrder() {
        Player player = new Player();
        when(players.getPlayerEntity("alice")).thenReturn(player);
        when(games.findAllByPlayer(player)).thenReturn(List.of(
                game(GameResult.WIN, "Z"), game(GameResult.DRAW, "B"),
                game(GameResult.WIN, "A"), game(GameResult.LOSS, "E"),
                game(GameResult.WIN, "D"), game(GameResult.WIN, "C")));
        var stats = service.getStats("alice");
        assertEquals(List.of("A", "B", "C", "D", "E"),
                new java.util.ArrayList<>(stats.getMostPlayedOpenings().keySet()));
        assertEquals(6, stats.getTotalGames());
    }

    private Game game(GameResult result, String opening) {
        Game game = new Game();
        game.setResult(result);
        game.setOpeningName(opening);
        return game;
    }
}
