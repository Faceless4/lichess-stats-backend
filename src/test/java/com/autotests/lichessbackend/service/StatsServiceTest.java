package com.autotests.lichessbackend.service;

import com.autotests.lichessbackend.entity.Player;
import com.autotests.lichessbackend.repository.GameRepository;
import com.autotests.lichessbackend.repository.projection.GameResultCount;
import com.autotests.lichessbackend.repository.projection.OpeningCount;
import com.autotests.lichessbackend.util.GameResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class StatsServiceTest {
    @Mock PlayerService players;
    @Mock GameRepository games;
    @InjectMocks StatsService service;

    @Test
    void mapsDatabaseAggregatesWithoutLoadingGameEntities() {
        var player = new Player();
        player.setId(1L);
        player.setUsername("alice");
        when(players.getPlayerEntity("alice")).thenReturn(player);
        when(games.countResults(player)).thenReturn(List.of(new GameResultCount(GameResult.WIN, 2),
                new GameResultCount(GameResult.LOSS, 1), new GameResultCount(GameResult.DRAW, 1)));
        when(games.findTopOpenings(eq(1L), anyString(), any())).thenReturn(List.of(
                new TestOpening("Italian", 2), new TestOpening("Unknown opening", 2)));
        var stats = service.getStats("alice");
        assertAll(() -> assertEquals(4, stats.getTotalGames()),
                () -> assertEquals(2, stats.getWins()), () -> assertEquals(1, stats.getLosses()),
                () -> assertEquals(1, stats.getDraws()),
                () -> assertEquals(List.of("Italian", "Unknown opening"), List.copyOf(stats.getMostPlayedOpenings().keySet())));
        verify(games, never()).findAllByPlayer(any());
    }

    @Test
    void returnsZeroStatisticsForPlayerWithoutGames() {
        var player = new Player();
        when(players.getPlayerEntity("alice")).thenReturn(player);
        var stats = service.getStats("alice");
        assertEquals(0, stats.getTotalGames());
        assertEquals(0, stats.getWins());
        assertEquals(0, stats.getLosses());
        assertEquals(0, stats.getDraws());
        assertTrue(stats.getMostPlayedOpenings().isEmpty());
    }

    private record TestOpening(String name, long total) implements OpeningCount {
        @Override public String getName() { return name; }
        @Override public long getTotal() { return total; }
    }
}
