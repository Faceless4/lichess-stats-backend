package com.autotests.lichessbackend.controller;

import com.autotests.lichessbackend.exception.GlobalExceptionHandler;
import com.autotests.lichessbackend.exception.LichessRateLimitException;
import com.autotests.lichessbackend.service.PlayerService;
import com.autotests.lichessbackend.service.PlayerSyncService;
import com.autotests.lichessbackend.service.StatsService;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class SyncErrorResponseTest {
    @Test
    void upstreamRateLimitReturnsServiceUnavailableAndRetryAfter() throws Exception {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        var sync = mock(PlayerSyncService.class);
        when(sync.syncPlayerGames("alice")).thenThrow(new LichessRateLimitException(now.plusMillis(59_001)));
        var mvc = MockMvcBuilders.standaloneSetup(new PlayerController(mock(PlayerService.class), mock(StatsService.class), sync))
                .setControllerAdvice(new GlobalExceptionHandler(Clock.fixed(now, ZoneOffset.UTC))).build();
        mvc.perform(post("/api/players/alice/sync"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Retry-After", "60"))
                .andExpect(jsonPath("$.status").value(503));
    }
}
