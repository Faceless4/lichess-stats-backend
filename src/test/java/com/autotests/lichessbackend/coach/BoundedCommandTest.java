package com.autotests.lichessbackend.coach;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BoundedCommandTest {
    @TempDir Path directory;
    private List<String> command(String mode) {
        String java = Path.of(System.getProperty("java.home"), "bin", System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java").toString();
        return List.of(java, "-cp", System.getProperty("java.class.path"), FakeCoachCommand.class.getName(), mode);
    }

    @Test
    void preservesRussianUtf8AndDoesNotExposeDatabaseCredentials() {
        var echo = BoundedCommand.run(command("ECHO"), directory, "Проверь ход конём — шах!", Duration.ofSeconds(5));
        assertEquals("Проверь ход конём — шах!", echo.stdout());
        assertEquals(0, echo.exitCode());
        assertEquals("true", BoundedCommand.run(command("ENV"), directory, "", Duration.ofSeconds(5)).stdout());
    }

    @Test
    void boundsHangsAndOversizedOutput() {
        assertTimeoutPreemptively(Duration.ofSeconds(8), () -> {
            assertThrows(CoachUnavailableException.class, () -> BoundedCommand.run(command("HANG"), directory, "facts", Duration.ofMillis(700)));
            assertThrows(CoachUnavailableException.class, () -> BoundedCommand.run(command("FLOOD"), directory, "facts", Duration.ofSeconds(3)));
        });
    }

    @Test
    void rejectsEmptyOversizedAndWrongLanguageExplanations() {
        assertThrows(IllegalArgumentException.class, () -> new CoachText("", "Русское объяснение ошибки", "Совет"));
        assertThrows(IllegalArgumentException.class, () -> new CoachText("Chess", "Only English text", "Try again"));
        assertThrows(IllegalArgumentException.class, () -> new CoachText("Заголовок", "Текст".repeat(1000), "Совет"));
    }
}
