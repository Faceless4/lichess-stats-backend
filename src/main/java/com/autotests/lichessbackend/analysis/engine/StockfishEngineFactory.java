package com.autotests.lichessbackend.analysis.engine;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;

@Component
public class StockfishEngineFactory {
    private final Path executable;
    private final EngineLimits limits;
    private final Duration commandTimeout;
    private long cachedModified = Long.MIN_VALUE;
    private long cachedSize;
    private String cachedHash;
    private final EngineAdmission admission;

    public StockfishEngineFactory(@Value("${analysis.stockfish.path}") String path,
            @Value("${analysis.stockfish.move-time:1s}") Duration moveTime,
            @Value("${analysis.stockfish.threads:1}") int threads,
            @Value("${analysis.stockfish.hash-mb:128}") int hashMb,
            @Value("${analysis.stockfish.command-timeout:5s}") Duration commandTimeout, EngineAdmission admission) {
        this.executable = Path.of(path).toAbsolutePath().normalize();
        this.limits = new EngineLimits(Math.toIntExact(moveTime.toMillis()), threads, hashMb);
        this.commandTimeout = commandTimeout;
        this.admission = admission;
        if (commandTimeout.toMillis() < 100 || commandTimeout.toSeconds() > 30) {
            throw new IllegalArgumentException("Invalid UCI command timeout");
        }
    }

    public EngineLimits limits() { return limits; }

    public synchronized String binaryHash() {
        try {
            if (!Files.isRegularFile(executable)) throw new EngineException("Stockfish is not installed; run scripts/Install-Stockfish.ps1 or set STOCKFISH_PATH");
            long modified = Files.getLastModifiedTime(executable).toMillis();
            long size = Files.size(executable);
            if (cachedHash == null || modified != cachedModified || size != cachedSize) {
                var digest = MessageDigest.getInstance("SHA-256");
                try (var input = Files.newInputStream(executable)) {
                    byte[] buffer = new byte[65536];
                    for (int count; (count = input.read(buffer)) != -1; ) digest.update(buffer, 0, count);
                }
                cachedHash = HexFormat.of().formatHex(digest.digest());
                cachedModified = modified;
                cachedSize = size;
            }
            return cachedHash;
        } catch (IOException failure) {
            throw new EngineException("Cannot read the configured Stockfish executable", failure);
        } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    public ChessEngine open(String expectedBinaryHash, EngineLimits jobLimits) {
        if (!binaryHash().equals(expectedBinaryHash)) throw new EngineException("Stockfish changed after submission; submit a new analysis");
        var holder = admission.acquire();
        try {
            var session = new StockfishSession(List.of(executable.toString()), jobLimits, commandTimeout);
            return new ChessEngine() {
                @Override public String name() { return session.name(); }
                @Override public EngineEvaluation evaluate(EnginePosition position, String restrictedMove) {
                    try {
                        admission.renew(holder);
                        var result = session.evaluate(position, restrictedMove);
                        admission.renew(holder);
                        return result;
                    } catch (RuntimeException failure) { close(); throw failure; }
                }
                @Override public void close() {
                    boolean interrupted = Thread.interrupted();
                    try { try { session.close(); } finally { admission.release(holder); } }
                    finally { if (interrupted) Thread.currentThread().interrupt(); }
                }
            };
        } catch (RuntimeException failure) { admission.release(holder); throw failure; }
    }
}
