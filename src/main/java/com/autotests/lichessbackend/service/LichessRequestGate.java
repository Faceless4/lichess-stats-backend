package com.autotests.lichessbackend.service;

import com.autotests.lichessbackend.exception.LichessRateLimitException;
import com.autotests.lichessbackend.exception.SyncUnavailableException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/** One upstream request at a time, with a shared cooldown for this application instance. */
@Component
public class LichessRequestGate {
    @FunctionalInterface
    interface Pause {
        void await(Duration delay) throws InterruptedException;
    }

    private final Semaphore permit = new Semaphore(1);
    private final AtomicReference<Instant> retryNotBefore = new AtomicReference<>(Instant.MIN);
    private final Clock clock;
    private final int maxRetries;
    private final Duration maxRetryDelay;
    private final Pause pause;

    @Autowired
    public LichessRequestGate(Clock clock,
            @Value("${lichess.sync.max-retries:1}") int maxRetries,
            @Value("${lichess.sync.max-retry-delay:2s}") Duration maxRetryDelay) {
        this(clock, maxRetries, maxRetryDelay, Thread::sleep);
    }

    LichessRequestGate(Clock clock, int maxRetries, Duration maxRetryDelay, Pause pause) {
        if (maxRetries < 0 || maxRetries > 3 || maxRetryDelay.isNegative()) {
            throw new IllegalArgumentException("Sync retries must be between 0 and 3 and retry delay must be non-negative");
        }
        this.clock = clock;
        this.maxRetries = maxRetries;
        this.maxRetryDelay = maxRetryDelay;
        this.pause = pause;
    }

    public <T> T execute(Supplier<T> request) {
        checkCooldown();
        if (!permit.tryAcquire()) {
            throw new SyncUnavailableException("Another Lichess request is running. Please retry shortly.",
                    clock.instant().plusSeconds(1));
        }
        try {
            for (int retries = 0; ; retries++) {
                checkCooldown();
                try {
                    return request.get();
                } catch (LichessRateLimitException exception) {
                    Instant retryAt = retryNotBefore.accumulateAndGet(exception.retryAt(),
                            (previous, next) -> previous.isAfter(next) ? previous : next);
                    Duration delay = Duration.between(clock.instant(), retryAt);
                    if (retries >= maxRetries || delay.compareTo(maxRetryDelay) > 0) {
                        throw exception;
                    }
                    try {
                        pause.await(delay.isNegative() ? Duration.ZERO : delay);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new SyncUnavailableException("Synchronization interrupted. Please retry later.", retryAt);
                    }
                }
            }
        } finally {
            permit.release();
        }
    }

    private void checkCooldown() {
        Instant retryAt = retryNotBefore.get();
        if (clock.instant().isBefore(retryAt)) {
            throw new LichessRateLimitException(retryAt);
        }
    }
}
