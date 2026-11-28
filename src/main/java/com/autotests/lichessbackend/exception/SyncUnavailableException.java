package com.autotests.lichessbackend.exception;

import java.time.Instant;

public class SyncUnavailableException extends SyncException {
    private final Instant retryAt;

    public SyncUnavailableException(String message, Instant retryAt) {
        super(message);
        this.retryAt = retryAt;
    }

    public Instant retryAt() {
        return retryAt;
    }
}
