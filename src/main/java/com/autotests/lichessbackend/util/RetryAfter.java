package com.autotests.lichessbackend.util;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

public final class RetryAfter {
    private static final Duration DEFAULT_DELAY = Duration.ofMinutes(1);

    private RetryAfter() {}

    public static Instant parse(String header, Instant now) {
        if (header == null || header.isBlank()) {
            return now.plus(DEFAULT_DELAY);
        }
        try {
            long seconds = Long.parseLong(header.trim());
            return seconds < 0 ? now.plus(DEFAULT_DELAY) : now.plusSeconds(Math.max(1, seconds));
        } catch (NumberFormatException exception) {
            try {
                Instant date = ZonedDateTime.parse(header.trim(), DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
                return date.isAfter(now) ? date : now.plusSeconds(1);
            } catch (DateTimeException invalidDate) {
                return now.plus(DEFAULT_DELAY);
            }
        } catch (DateTimeException | ArithmeticException overflow) {
            return now.plus(DEFAULT_DELAY);
        }
    }

    public static long secondsUntil(Instant retryAt, Instant now) {
        Duration remaining = Duration.between(now, retryAt);
        if (remaining.isNegative() || remaining.isZero()) {
            return 1;
        }
        return remaining.getSeconds() + (remaining.getNano() == 0 ? 0 : 1);
    }
}
