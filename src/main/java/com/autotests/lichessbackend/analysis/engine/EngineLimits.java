package com.autotests.lichessbackend.analysis.engine;

public record EngineLimits(int moveTimeMs, int threads, int hashMb) {
    public EngineLimits {
        if (moveTimeMs < 50 || moveTimeMs > 5000 || threads < 1 || threads > 4 || hashMb < 16 || hashMb > 512) {
            throw new IllegalArgumentException("Invalid Stockfish resource limits");
        }
    }
}
