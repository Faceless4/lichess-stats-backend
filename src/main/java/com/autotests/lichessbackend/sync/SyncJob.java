package com.autotests.lichessbackend.sync;

import java.time.Instant;
import java.util.UUID;

public record SyncJob(UUID id, Long playerId, String username, Status status, int attempts,
                      int fetchedGames, int importedGames, long totalStoredGames, String lastError,
                      Instant nextAttemptAt, Instant createdAt, Instant startedAt, Instant finishedAt) {
    public enum Status { PENDING, RUNNING, RETRY_WAIT, SUCCEEDED, FAILED, CANCELLED }
}
