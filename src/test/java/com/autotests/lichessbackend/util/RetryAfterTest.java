package com.autotests.lichessbackend.util;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class RetryAfterTest {
    private final Instant now = Instant.parse("2026-01-01T00:00:00Z");

    @Test
    void acceptsSecondsAndHttpDate() {
        assertEquals(now.plusSeconds(15), RetryAfter.parse("15", now));
        assertEquals(now.plusSeconds(30), RetryAfter.parse("Thu, 1 Jan 2026 00:00:30 GMT", now));
    }

    @Test
    void invalidOrMissingHeaderUsesOneMinuteAndPastDatesNeverRetryImmediately() {
        for (String header : new String[]{null, "", "invalid", "-1", "9223372036854775807"}) {
            assertEquals(now.plusSeconds(60), RetryAfter.parse(header, now));
        }
        assertEquals(now.plusSeconds(1), RetryAfter.parse("0", now));
        assertEquals(now.plusSeconds(1), RetryAfter.parse("Wed, 31 Dec 2025 23:59:59 GMT", now));
        assertEquals(2, RetryAfter.secondsUntil(now.plusMillis(1001), now));
    }
}
