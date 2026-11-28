package com.autotests.lichessbackend.service;

import com.autotests.lichessbackend.exception.LichessRateLimitException;
import com.autotests.lichessbackend.exception.SyncUnavailableException;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class LichessRequestGateTest {
    @Test
    void refusesOverlappingRequestsAndReleasesPermitAfterCompletion() throws Exception {
        var gate = new LichessRequestGate(Clock.systemUTC(), 0, Duration.ZERO);
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var executor = Executors.newSingleThreadExecutor()) {
            var first = executor.submit(() -> gate.execute(() -> {
                entered.countDown();
                try {
                    assertTrue(release.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException exception) {
                    throw new AssertionError(exception);
                }
                return "first";
            }));
            try {
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                assertThrows(SyncUnavailableException.class, () -> gate.execute(() -> fail("Overlapping upstream call")));
            } finally {
                release.countDown();
            }
            assertEquals("first", first.get(5, TimeUnit.SECONDS));
        }
        assertEquals("next", gate.execute(() -> "next"));
    }

    @Test
    void retriesShortRateLimitOnceAndWaitsUntilRetryAfter() {
        var clock = new MutableClock();
        var calls = new AtomicInteger();
        var gate = new LichessRequestGate(clock, 1, Duration.ofSeconds(2), clock::advance);
        String result = gate.execute(() -> {
            if (calls.incrementAndGet() == 1) {
                throw new LichessRateLimitException(clock.instant().plusSeconds(2));
            }
            return "success";
        });
        assertEquals("success", result);
        assertEquals(2, calls.get());
        assertEquals(Instant.parse("2026-01-01T00:00:02Z"), clock.instant());
    }

    @Test
    void longCooldownFailsFastAndAppliesToOtherPlayers() {
        var clock = new MutableClock();
        var gate = new LichessRequestGate(clock, 1, Duration.ofSeconds(2), delay -> fail("Long retry must not block"));
        Instant retryAt = clock.instant().plusSeconds(60);
        assertThrows(LichessRateLimitException.class,
                () -> gate.execute(() -> { throw new LichessRateLimitException(retryAt); }));
        var blocked = assertThrows(LichessRateLimitException.class,
                () -> gate.execute(() -> fail("Request during shared cooldown")));
        assertEquals(retryAt, blocked.retryAt());
        clock.advance(Duration.ofSeconds(60));
        assertEquals("ready", gate.execute(() -> "ready"));
    }

    @Test
    void retriesAreBoundedAndPermitIsReleasedOnFailure() {
        var clock = new MutableClock();
        var calls = new AtomicInteger();
        var gate = new LichessRequestGate(clock, 1, Duration.ofSeconds(2), clock::advance);
        assertThrows(LichessRateLimitException.class, () -> gate.execute(() -> {
            calls.incrementAndGet();
            throw new LichessRateLimitException(clock.instant().plusSeconds(1));
        }));
        assertEquals(2, calls.get());
        clock.advance(Duration.ofSeconds(1));
        assertEquals("ready", gate.execute(() -> "ready"));
    }

    @Test
    void interruptedRetryPreservesInterruptAndReleasesPermit() {
        var clock = new MutableClock();
        var gate = new LichessRequestGate(clock, 1, Duration.ofSeconds(2), delay -> { throw new InterruptedException(); });
        try {
            assertThrows(SyncUnavailableException.class, () -> gate.execute(() -> {
                throw new LichessRateLimitException(clock.instant().plusSeconds(1));
            }));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
        clock.advance(Duration.ofSeconds(1));
        assertEquals("ready", gate.execute(() -> "ready"));
    }

    private static class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-01-01T00:00:00Z");

        void advance(Duration duration) { now = now.plus(duration); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }
}
