package com.autotests.lichessbackend.coach;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.*;

final class BoundedCommand {
    record Output(int exitCode, String stdout, String stderr) {}
    private BoundedCommand() {}

    static Output run(List<String> arguments, Path directory, String stdin, Duration timeout) {
        var builder = new ProcessBuilder(arguments).directory(directory.toFile());
        for (String name : List.of("OPENAI_API_KEY", "CODEX_API_KEY", "OPENAI_BASE_URL", "OPENAI_API_BASE",
                "DB_URL", "DB_USERNAME", "DB_PASSWORD", "JWT_SECRET", "TEST_DATABASE_URL", "TEST_DATABASE_USERNAME", "TEST_DATABASE_PASSWORD")) {
            builder.environment().remove(name);
        }
        Process process;
        try { process = builder.start(); }
        catch (IOException failure) { throw new CoachUnavailableException("Не удалось запустить Codex CLI. Проверьте CODEX_CLI_PATH.", failure); }
        long deadline = System.nanoTime() + timeout.toNanos();
        try (var tasks = Executors.newVirtualThreadPerTaskExecutor()) {
            var output = tasks.submit(() -> read(process.getInputStream(), process));
            var errors = tasks.submit(() -> read(process.getErrorStream(), process));
            var input = tasks.submit(() -> {
                try (var writer = new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8)) { writer.write(stdin); writer.write('\n'); }
                return true;
            });
            try {
                input.get(remaining(deadline), TimeUnit.NANOSECONDS);
                if (!process.waitFor(remaining(deadline), TimeUnit.NANOSECONDS)) throw new TimeoutException();
                return new Output(process.exitValue(), output.get(remaining(deadline), TimeUnit.NANOSECONDS),
                        errors.get(remaining(deadline), TimeUnit.NANOSECONDS));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new CoachUnavailableException("Получение объяснения Codex прервано.", interrupted);
            } catch (TimeoutException timeoutFailure) {
                throw new CoachUnavailableException("Codex не успел ответить. Объяснение можно запросить повторно.", timeoutFailure);
            } catch (ExecutionException failure) {
                throw new CoachUnavailableException("Codex вернул слишком большой или неполный ответ.", failure);
            } finally {
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly();
                tasks.shutdownNow();
            }
        }
    }

    private static long remaining(long deadline) throws TimeoutException {
        long remaining = deadline - System.nanoTime();
        if (remaining <= 0) throw new TimeoutException();
        return remaining;
    }

    private static String read(InputStream stream, Process process) throws IOException {
        try (stream; var output = new ByteArrayOutputStream()) {
            byte[] bytes = new byte[4096];
            for (int count; (count = stream.read(bytes)) != -1; ) {
                if (output.size() + count > 131072) { process.destroyForcibly(); throw new IOException("CLI output exceeds limit"); }
                output.write(bytes, 0, count);
            }
            return output.toString(StandardCharsets.UTF_8);
        }
    }
}
