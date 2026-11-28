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
class PlayerGameImportIntegrationTest extends com.autotests.lichessbackend.support.PostgresIntegrationSupport {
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

    @Test
    void concurrentImportsCreateOnePlayerAndOneGame() throws Exception {
        var dto = new LichessGameDto("concurrent-game", "opponent", GameResult.WIN, null, null, null, null);
        var ready = new java.util.concurrent.CountDownLatch(2);
        var start = new java.util.concurrent.CountDownLatch(1);
        try (var executor = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<Integer> task = () -> {
                ready.countDown();
                if (!start.await(10, java.util.concurrent.TimeUnit.SECONDS)) throw new AssertionError("Start timed out");
                return importer.storeGames("concurrent-player", List.of(dto)).getImportedGames();
            };
            var first = executor.submit(task);
            var second = executor.submit(task);
            assertTrue(ready.await(10, java.util.concurrent.TimeUnit.SECONDS));
            start.countDown();
            assertEquals(1, first.get(20, java.util.concurrent.TimeUnit.SECONDS)
                    + second.get(20, java.util.concurrent.TimeUnit.SECONDS));
        }
        assertEquals(1, games.countByPlayer(players.findByUsernameIgnoreCase("concurrent-player").orElseThrow()));
    }

    @Autowired PlayerService playerService;

    @Test
    void caseVariantsAreRejectedWithoutCreatingAnotherPlayer() {
        var dto = new com.autotests.lichessbackend.dto.AddPlayerDto();
        dto.setUsername("CasePlayer");
        playerService.addPlayer(dto);
        dto.setUsername("caseplayer");
        assertThrows(com.autotests.lichessbackend.exception.ConflictException.class,
                () -> playerService.addPlayer(dto));
        assertEquals("CasePlayer", players.findByUsernameIgnoreCase("CASEPLAYER").orElseThrow().getUsername());
    }

    @Test
    void duplicatesWithinOneBatchAreImportedAndCountedOnce() {
        var first = new LichessGameDto("batch-duplicate", "bob", GameResult.WIN, "Italian", "blitz", true, null);
        var result = importer.storeGames("batch-duplicate-user", List.of(first, first));
        assertEquals(1, result.getImportedGames());
        assertEquals(1, result.getTotalStoredGames());
        assertEquals(0, importer.storeGames("BATCH-DUPLICATE-USER", List.of(first)).getImportedGames());
    }

    @Test
    void databaseAggregatesNormalizeBlankOpeningsBeforeSelectingTopFive() {
        var openings = java.util.Arrays.asList(null, "", " \t\n", "\u2003", "A", "A", "B", "C", "D", "E");
        var fixture = java.util.stream.IntStream.range(0, openings.size()).mapToObj(i ->
                new LichessGameDto("aggregate-" + i, "bob", GameResult.values()[i % 3], openings.get(i), null, null, null)).toList();
        importer.storeGames("aggregate-player", fixture);
        importer.storeGames("unrelated-aggregate", List.of(new LichessGameDto(
                "aggregate-other", "bob", GameResult.WIN, "Other opening", null, null, null)));
        var result = stats.getStats("AGGREGATE-PLAYER");
        assertEquals(10, result.getTotalGames());
        assertEquals(4, result.getWins());
        assertEquals(3, result.getLosses());
        assertEquals(3, result.getDraws());
        assertEquals(List.of("Unknown opening", "A", "B", "C", "D"),
                List.copyOf(result.getMostPlayedOpenings().keySet()));
        assertEquals(4L, result.getMostPlayedOpenings().get("Unknown opening"));
    }

    @Autowired jakarta.persistence.EntityManagerFactory entityManagerFactory;

    @Test
    void queryCountsStayBoundedWhenHistoryAndImportBatchGrow() {
        var statistics = entityManagerFactory.unwrap(org.hibernate.SessionFactory.class).getStatistics();
        boolean enabled = statistics.isStatisticsEnabled();
        statistics.setStatisticsEnabled(true);
        try {
            importer.storeGames("bounded-queries", List.of());
            statistics.clear();
            importer.storeGames("bounded-queries", batch("small", 2));
            long smallImportQueries = statistics.getQueryExecutionCount();
            statistics.clear();
            importer.storeGames("bounded-queries", batch("large", 300));
            long largeImportQueries = statistics.getQueryExecutionCount();
            assertEquals(smallImportQueries, largeImportQueries);
            assertTrue(largeImportQueries <= 4, "Import lookups must be independent of batch size");

            statistics.clear();
            var result = stats.getStats("bounded-queries");
            assertEquals(302, result.getTotalGames());
            assertTrue(statistics.getPrepareStatementCount() <= 3, "Stats must use a bounded number of aggregate queries");
            assertEquals(0, statistics.getEntityStatistics(com.autotests.lichessbackend.entity.Game.class.getName()).getLoadCount(),
                    "Statistics must not materialize Game entities");
        } finally {
            statistics.setStatisticsEnabled(enabled);
        }
    }

    private List<LichessGameDto> batch(String prefix, int count) {
        return java.util.stream.IntStream.range(0, count).mapToObj(i ->
                new LichessGameDto(prefix + i, "bob", GameResult.WIN, "Italian", null, null, null)).toList();
    }
}
