package com.autotests.lichessbackend.analysis.engine;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class StockfishRealEngineTest {
    static String executable() {
        return System.getenv().getOrDefault("STOCKFISH_PATH", ".local/stockfish/19/stockfish/stockfish-windows-x86-64-universal.exe");
    }
    static boolean installed() { return Files.isRegularFile(Path.of(executable())); }

    @Test
    @EnabledIf("installed")
    void realStockfishFindsWhiteAndBlackMateAndReportsRootPerspective() {
        try (var engine = new StockfishSession(List.of(executable()), new EngineLimits(150, 1, 16), Duration.ofSeconds(5))) {
            for (var position : List.of(
                    new EnginePosition("7k/5Q2/6K1/8/8/8/8/8 w - - 0 1", List.of()),
                    new EnginePosition("8/8/8/8/8/6k1/5q2/7K b - - 0 1", List.of()))) {
                var result = engine.evaluate(position, position.initialFen().contains(" w ") ? "f7g7" : "f2g2");
                assertEquals(new EngineScore(EngineScore.Type.MATE, 1), result.score());
            }
            assertTrue(engine.name().startsWith("Stockfish"));
        }
    }
}
