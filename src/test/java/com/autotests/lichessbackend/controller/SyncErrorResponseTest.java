package com.autotests.lichessbackend.controller;

import com.autotests.lichessbackend.exception.GlobalExceptionHandler;
import com.autotests.lichessbackend.exception.LichessRateLimitException;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class SyncErrorResponseTest {
    @org.springframework.web.bind.annotation.RestController
    static class FailingController {
        @org.springframework.web.bind.annotation.PostMapping("/sync-error")
        public void sync() {
            throw new LichessRateLimitException(Instant.parse("2026-01-01T00:00:59.001Z"));
        }
    }
    @Test
    void upstreamRateLimitReturnsServiceUnavailableAndRetryAfter() throws Exception {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        var mvc = MockMvcBuilders.standaloneSetup(new FailingController())
                .setControllerAdvice(new GlobalExceptionHandler(Clock.fixed(now, ZoneOffset.UTC))).build();
        mvc.perform(post("/sync-error"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Retry-After", "60"))
                .andExpect(jsonPath("$.status").value(503));
    }
}
