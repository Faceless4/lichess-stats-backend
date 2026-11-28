package com.autotests.lichessbackend.development;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

final class LocalDatabaseLauncher {
    private static final Logger log = LoggerFactory.getLogger(LocalDatabaseLauncher.class);

    private LocalDatabaseLauncher() {}

    static void start(Path projectDirectory) {
        String windowsDirectory = System.getenv("SystemRoot");
        if (windowsDirectory == null) {
            throw new IllegalStateException("Automatic local PostgreSQL startup requires Windows. "
                    + "For an external database, set DB_URL, DB_USERNAME, DB_PASSWORD and JWT_SECRET.");
        }
        Path powershell = Path.of(windowsDirectory, "System32/WindowsPowerShell/v1.0/powershell.exe");
        Path output = projectDirectory.resolve(".local/postgres/bootstrap.log");
        Process process = null;
        try {
            Files.createDirectories(output.getParent());
            log.info("Preparing local PostgreSQL; startup details: {}", output);
            process = new ProcessBuilder(powershell.toString(), "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-File", projectDirectory.resolve("scripts/Start-LocalDatabase.ps1").toString())
                    .directory(projectDirectory.toFile())
                    .redirectErrorStream(true).redirectOutput(output.toFile()).start();
            if (!process.waitFor(90, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Local PostgreSQL preparation timed out; see " + output);
            }
            if (process.exitValue() != 0) {
                throw new IllegalStateException("Cannot prepare local PostgreSQL; see " + output
                        + ". Install PostgreSQL binaries or configure POSTGRES_BIN.");
            }
        } catch (IOException failure) {
            throw new IllegalStateException("Cannot launch local PostgreSQL setup; see " + output, failure);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Local PostgreSQL preparation interrupted", interrupted);
        } finally {
            if (process != null && process.isAlive()) {
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly();
            }
        }
    }
}
