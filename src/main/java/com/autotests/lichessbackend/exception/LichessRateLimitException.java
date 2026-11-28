package com.autotests.lichessbackend.exception;

import java.time.Instant;

public class LichessRateLimitException extends SyncUnavailableException {
    public LichessRateLimitException(Instant retryAt) {
        super("Lichess rate limit reached. Please retry later.", retryAt);
    }
}
