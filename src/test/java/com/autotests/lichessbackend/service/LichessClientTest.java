package com.autotests.lichessbackend.service;

import com.autotests.lichessbackend.exception.SyncException;
import com.autotests.lichessbackend.util.GameResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.*;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class LichessClientTest {
    private MockRestServiceServer server;
    private LichessClient client;

    @BeforeEach
    void setUp() {
        var builder = RestClient.builder().baseUrl("https://lichess.org");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new LichessClient(builder.build(), new ObjectMapper(), java.time.Clock.systemUTC());
    }

    @Test
    void mapsResultsFromRequestedPlayersPerspective() {
        server.expect(requestTo("https://lichess.org/api/games/user/Alice?max=30&opening=true&moves=false&clocks=false&evals=false&accuracy=false"))
                .andRespond(withSuccess("""
                        {"id":"one","players":{"white":{"user":{"name":"alice"}},"black":{"user":{"name":"bob"}}},"winner":"white","opening":{"name":"Italian"}}
                        {"id":"two","players":{"white":{"user":{"name":"bob"}},"black":{"user":{"name":"alice"}}},"winner":"white"}
                        {"id":"three","players":{"white":{"user":{"name":"alice"}}}}
                        """, MediaType.parseMediaType("application/x-ndjson")));
        var games = client.fetchGamesByUsername("Alice", 30);
        assertAll(() -> assertEquals(GameResult.WIN, games.get(0).getResult()),
                () -> assertEquals("bob", games.get(0).getOpponentUsername()),
                () -> assertEquals("Italian", games.get(0).getOpeningName()),
                () -> assertEquals(GameResult.LOSS, games.get(1).getResult()),
                () -> assertEquals(GameResult.DRAW, games.get(2).getResult()));
        server.verify();
    }

    @Test
    void wrapsUpstreamErrors() {
        server.expect(anything()).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        assertThrows(SyncException.class, () -> client.fetchGamesByUsername("alice", 30));
        server.verify();
    }

    @Test
    void rateLimitPreservesRetryAfterForTheCoordinator() {
        server.expect(anything()).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).header("Retry-After", "120"));
        var before = java.time.Instant.now();
        var exception = assertThrows(com.autotests.lichessbackend.exception.LichessRateLimitException.class,
                () -> client.fetchGamesByUsername("alice", 30));
        assertFalse(exception.retryAt().isBefore(before.plusSeconds(120)));
        server.verify();
    }

    @Test
    void rejectsMalformedResponse() {
        server.expect(anything()).andRespond(withSuccess("invalid json", MediaType.TEXT_PLAIN));
        assertThrows(SyncException.class, () -> client.fetchGamesByUsername("alice", 30));
    }

    @Test
    void acceptsEmptyResponse() {
        server.expect(anything()).andRespond(withSuccess("", MediaType.TEXT_PLAIN));
        assertTrue(client.fetchGamesByUsername("alice", 30).isEmpty());
    }

    @Test
    void rejectsGameWithoutId() {
        respond("{\"players\":{\"white\":{\"user\":{\"name\":\"alice\"}}}}");
        assertThrows(SyncException.class, () -> client.fetchGamesByUsername("alice", 30));
    }

    @Test
    void rejectsGameThatDoesNotContainRequestedPlayer() {
        respond("""
                {"id":"unrelated","players":{"white":{"user":{"name":"bob"}},"black":{"user":{"name":"carol"}}},"winner":"black"}
                """);
        assertThrows(SyncException.class, () -> client.fetchGamesByUsername("alice", 30));
    }

    @Test
    void rejectsUnknownWinner() {
        respond("{\"id\":\"bad-winner\",\"players\":{\"white\":{\"user\":{\"name\":\"alice\"}}},\"winner\":\"purple\"}");
        assertThrows(SyncException.class, () -> client.fetchGamesByUsername("alice", 30));
    }

    @Test
    void convertsTimestampsToUtcRegardlessOfServerTimeZone() {
        respond("{\"id\":\"utc-game\",\"players\":{\"white\":{\"user\":{\"name\":\"alice\"}}},\"createdAt\":1704067200000}");
        var previous = java.util.TimeZone.getDefault();
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Pacific/Honolulu"));
            assertEquals(java.time.Instant.parse("2024-01-01T00:00:00Z"),
                    client.fetchGamesByUsername("alice", 30).getFirst().getPlayedAt());
        } finally {
            java.util.TimeZone.setDefault(previous);
        }
    }

    private void respond(String body) {
        server.expect(anything()).andRespond(withSuccess(body, MediaType.TEXT_PLAIN));
    }

    @Test
    void unknownLichessPlayerIsReportedAsNotFound() {
        server.expect(anything()).andRespond(withResourceNotFound());
        assertThrows(com.autotests.lichessbackend.exception.NotFoundException.class,
                () -> client.fetchGamesByUsername("alice", 30));
    }

    @Test
    void unfinishedAndAbortedGamesDoNotBecomeDraws() {
        respond("""
                {"id":"ongoing","status":"started"}
                {"id":"aborted","status":"aborted"}
                {"id":"created","status":"created"}
                """);
        assertTrue(client.fetchGamesByUsername("alice", 30).isEmpty());
    }
}
