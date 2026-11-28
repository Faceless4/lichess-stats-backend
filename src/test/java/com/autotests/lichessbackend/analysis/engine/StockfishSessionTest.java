package com.autotests.lichessbackend.analysis.engine;

import com.autotests.lichessbackend.service.ChessReplay;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class StockfishSessionTest {
    private final EnginePosition start = new EnginePosition(ChessReplay.START_FEN, List.of());

    private StockfishSession fixture(String mode, Duration timeout) {
        String java = Path.of(System.getProperty("java.home"), "bin", System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java").toString();
        return new StockfishSession(List.of(java, "-cp", System.getProperty("java.class.path"), FakeUciEngine.class.getName(), mode),
                new EngineLimits(50, 1, 16), timeout);
    }

    @Test
    void acceptsExactScoresAndRestrictsThePlayedMove() {
        try (var engine = fixture("NORMAL", Duration.ofSeconds(3))) {
            var best = engine.evaluate(start, null);
            assertEquals(new EngineScore(EngineScore.Type.CP, 42), best.score());
            assertEquals(7, best.depth());
            assertEquals(List.of("e2e4", "e7e5"), best.pv());
            assertEquals("d2d4", engine.evaluate(start, "d2d4").bestMove());
        }
    }

    @Test
    void keepsMateScoresSeparateFromCentipawns() {
        try (var engine = fixture("MATE", Duration.ofSeconds(3))) {
            assertEquals(new EngineScore(EngineScore.Type.MATE, -3), engine.evaluate(start, null).score());
        }
    }

    @Test
    void rejectsBoundsIncompleteOutputIllegalVariationsAndOversizedLines() {
        for (String mode : List.of("BOUND_ONLY", "EXIT", "ILLEGAL_PV", "FLOOD")) {
            try (var engine = fixture(mode, Duration.ofSeconds(3))) {
                assertThrows(EngineException.class, () -> engine.evaluate(start, null), mode);
            }
        }
    }

    @Test
    void boundsStartupAndSearchWhenAChildStopsResponding() {
        assertTimeoutPreemptively(Duration.ofSeconds(8), () -> {
            assertThrows(EngineException.class, () -> fixture("HANG_START", Duration.ofMillis(500)));
            try (var engine = fixture("HANG_SEARCH", Duration.ofMillis(500))) {
                assertThrows(EngineException.class, () -> engine.evaluate(start, null));
            }
        });
    }

    @Test
    void rejectsCommandsEmbeddedInPositionsAndIllegalRestrictions() {
        assertThrows(IllegalArgumentException.class, () -> new EnginePosition(ChessReplay.START_FEN + "\nquit", List.of()));
        assertThrows(IllegalArgumentException.class, () -> new EnginePosition(ChessReplay.START_FEN, List.of("e2e4\nquit")));
        try (var engine = fixture("NORMAL", Duration.ofSeconds(3))) {
            assertThrows(EngineException.class, () -> engine.evaluate(start, "e2e5"));
        }
    }
}
