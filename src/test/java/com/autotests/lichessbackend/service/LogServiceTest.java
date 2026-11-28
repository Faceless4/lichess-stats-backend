package com.autotests.lichessbackend.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class LogServiceTest {
    @TempDir Path directory;

    @Test
    void readsLastTwoHundredUtf8LinesFromConfiguredFile() throws Exception {
        Path file = directory.resolve("custom.log");
        var lines = IntStream.range(0, 300).mapToObj(i -> "Строка " + i).toList();
        Files.write(file, lines);
        assertEquals(lines.subList(100, 300), new LogService(file.toString()).readLastLines());
    }

    @Test
    void skipsPartialLineAtBoundedReadBoundary() throws Exception {
        Path file = directory.resolve("large.log");
        Files.writeString(file, "я".repeat(200_000) + "\r\nПоследняя строка\r\n");
        assertEquals(java.util.List.of("Последняя строка"), new LogService(file.toString()).readLastLines());
    }

    @Test
    void handlesOversizedFinalLineAndMissingFile() throws Exception {
        Path file = directory.resolve("oversized.log");
        var service = new LogService(file.toString());
        assertEquals(java.util.List.of("Log file does not exist yet."), service.readLastLines());
        Files.writeString(file, "x".repeat(300_000));
        assertEquals(java.util.List.of("The final log line exceeds the display limit."), service.readLastLines());
    }
}
