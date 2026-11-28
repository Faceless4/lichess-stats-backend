package com.autotests.lichessbackend.analysis;

import com.autotests.lichessbackend.analysis.engine.EngineLimits;
import com.autotests.lichessbackend.util.PlayerColor;

import java.time.Instant;
import java.util.UUID;

public record AnalysisJob(UUID id, Long gameId, Long sourceId, PlayerColor playerColor, Status status,
                          int attempts, int totalMoves, int processedMoves, int weakMoves, EngineLimits limits,
                          String binaryHash, String ruleVersion, String engineName, String lastError,
                          Instant createdAt, Instant startedAt, Instant finishedAt) {
    public enum Status { PENDING, RUNNING, SUCCEEDED, FAILED, CANCELLED }
}
