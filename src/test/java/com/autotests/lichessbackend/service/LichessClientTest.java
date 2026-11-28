package com.autotests.lichessbackend.service;

import com.autotests.lichessbackend.exception.SyncException;
import com.autotests.lichessbackend.util.GameResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class LichessClientTest {
    private final ObjectMapper json = new ObjectMapper();
    private MockRestServiceServer server;
    private LichessClient client;

    @BeforeEach
    void setup() {
        var builder = RestClient.builder().baseUrl("https://lichess.org");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new LichessClient(builder.build(), json, Clock.systemUTC(), new ChessReplay());
    }

    private ObjectNode game(String id, String status) {
        var game = json.createObjectNode().put("id", id).put("status", status).put("rated", true)
                .put("variant", "standard").put("speed", "blitz").put("createdAt", 1704067200000L)
                .put("moves", "mate".equals(status) ? "e4 f6 Nc3 g5 Qh5#" : "e4 e5 Nf3");
        game.putObject("players").putObject("white").putObject("user").put("name", "alice");
        ((ObjectNode) game.get("players")).putObject("black").putObject("user").put("name", "bob");
        return game;
    }

    private void respond(String body) {
        server.expect(anything()).andRespond(withSuccess(body, MediaType.parseMediaType("application/x-ndjson")));
    }

    @Test
    void mapsResultsFromTheRequestedPlayersPerspective() {
        var win = game("one", "mate").put("winner", "white");
        var loss = game("two", "resign").put("winner", "black");
        respond(win + "\n" + loss + "\n" + game("three", "draw") + "\n");
        var games = client.fetchGamesByUsername("ALICE", 30);
        assertEquals(3, games.size());
        assertEquals(GameResult.WIN, games.get(0).getResult());
        assertEquals(GameResult.LOSS, games.get(1).getResult());
        assertEquals(GameResult.DRAW, games.get(2).getResult());
        assertEquals("bob", games.get(0).getOpponentUsername());
        assertEquals(Instant.parse("2024-01-01T00:00:00Z"), games.get(0).getPlayedAt());
        server.verify();
    }

    @Test
    void mapsBlackPlayersPerspective() {
        respond(game("one", "mate").put("winner", "white").toString());
        assertEquals(GameResult.LOSS, client.fetchGamesByUsername("BOB", 30).getFirst().getResult());
    }

    @Test
    void rejectsCheckmateWithoutWinner() {
        respond(game("one", "mate").toString());
        assertThrows(SyncException.class, () -> client.fetchGamesByUsername("alice", 30));
    }

    @Test
    void rejectsDrawWithWinnerAndUnknownWinner() {
        respond(game("one", "draw").put("winner", "white").toString());
        assertThrows(SyncException.class, () -> client.fetchGamesByUsername("alice", 30));
    }

    @Test
    void rejectsUnknownStatus() {
        respond(game("one", "not-a-real-status").toString());
        assertThrows(SyncException.class, () -> client.fetchGamesByUsername("alice", 30));
    }

    @Test
    void rejectsMalformedDateInsteadOfCoercingItToNull() {
        respond(game("one", "draw").put("createdAt", "invalid").toString());
        assertThrows(SyncException.class, () -> client.fetchGamesByUsername("alice", 30));
    }

    @Test
    void rejectsMissingRequiredDate() {
        var record = game("one", "draw");
        record.remove("createdAt");
        respond(record.toString());
        assertThrows(SyncException.class, () -> client.fetchGamesByUsername("alice", 30));
    }

    @Test
    void rejectsNumericGameIdAndStringBoolean() {
        respond(game("one", "draw").put("id", 123).put("rated", "true").toString());
        assertThrows(SyncException.class, () -> client.fetchGamesByUsername("alice", 30));
    }

    @Test
    void rejectsUnrelatedPlayer() {
        respond(game("one", "draw").toString());
        assertThrows(SyncException.class, () -> client.fetchGamesByUsername("carol", 30));
    }

    @Test
    void rejectsOrdinalEnumsAndTrailingJsonObjects() {
        respond(game("one", "draw").put("status", 1) + "{}");
        assertThrows(SyncException.class, () -> client.fetchGamesByUsername("alice", 30));
    }

    @Test
    void skipsUnfinishedAndUnscoredGames() {
        respond(game("one", "started") + "\n" + game("two", "aborted") + "\n" + game("three", "unknownFinish"));
        assertTrue(client.fetchGamesByUsername("alice", 30).isEmpty());
    }

    @Test
    void acceptsDrawOnTimeoutWithoutSufficientMatingMaterial() {
        respond(game("one", "outoftime").toString());
        assertEquals(GameResult.DRAW, client.fetchGamesByUsername("alice", 30).getFirst().getResult());
    }

    @Test
    void reportsAiOpponentInsteadOfInventingAUsername() {
        var record = game("one", "mate").put("winner", "white");
        ((ObjectNode) record.get("players")).set("black", json.createObjectNode().put("aiLevel", 8));
        respond(record.toString());
        assertEquals("Stockfish level 8", client.fetchGamesByUsername("alice", 30).getFirst().getOpponentUsername());
    }

    @Test
    void ignoresFutureOptionalFields() {
        respond(game("one", "draw").put("futureOptionalField", true).toString());
        assertEquals(1, client.fetchGamesByUsername("alice", 30).size());
    }

    @Test
    void rejectsTooManyRecords() {
        respond(game("one", "draw") + "\n" + game("two", "draw"));
        assertThrows(SyncException.class, () -> client.fetchGamesByUsername("alice", 1));
    }

    @Test
    void rejectsOversizedLine() {
        respond(game("one", "draw").put("large", "x".repeat(256 * 1024)).toString());
        assertThrows(SyncException.class, () -> client.fetchGamesByUsername("alice", 30));
    }

    @Test
    void rejectsMalformedJson() {
        respond("invalid json");
        assertThrows(SyncException.class, () -> client.fetchGamesByUsername("alice", 30));
    }

    @Test
    void acceptsEmptyResponse() {
        respond("");
        assertTrue(client.fetchGamesByUsername("alice", 30).isEmpty());
    }

    @Test
    void rateLimitPreservesRetryAfter() {
        server.expect(anything()).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).header("Retry-After", "120"));
        var before = Instant.now();
        var exception = assertThrows(com.autotests.lichessbackend.exception.LichessRateLimitException.class,
                () -> client.fetchGamesByUsername("alice", 30));
        assertFalse(exception.retryAt().isBefore(before.plusSeconds(120)));
    }

    @Test
    void missingUserRemainsNotFound() {
        server.expect(anything()).andRespond(withResourceNotFound());
        assertThrows(com.autotests.lichessbackend.exception.NotFoundException.class,
                () -> client.fetchGamesByUsername("alice", 30));
    }
}
