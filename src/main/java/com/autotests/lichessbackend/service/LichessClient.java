package com.autotests.lichessbackend.service;

import com.autotests.lichessbackend.dto.LichessGameDto;
import com.autotests.lichessbackend.exception.LichessRateLimitException;
import com.autotests.lichessbackend.exception.NotFoundException;
import com.autotests.lichessbackend.exception.SyncException;
import com.autotests.lichessbackend.integration.lichess.LichessGamePayload;
import com.autotests.lichessbackend.integration.lichess.NdjsonReader;
import com.autotests.lichessbackend.util.GameResult;
import com.autotests.lichessbackend.util.RetryAfter;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.cfg.CoercionAction;
import com.fasterxml.jackson.databind.cfg.CoercionInputShape;
import com.fasterxml.jackson.databind.type.LogicalType;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Component
public class LichessClient {
    private final RestClient restClient;
    private final ObjectMapper payloadMapper;
    private final Clock clock;
    private final ChessReplay replay;

    public LichessClient(RestClient lichessRestClient, ObjectMapper objectMapper, Clock clock, ChessReplay replay) {
        this.restClient = lichessRestClient;
        this.payloadMapper = objectMapper.copy().enable(DeserializationFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
        for (LogicalType type : List.of(LogicalType.Integer, LogicalType.Boolean)) {
            payloadMapper.coercionConfigFor(type).setCoercion(CoercionInputShape.String, CoercionAction.Fail)
                    .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                    .setCoercion(type == LogicalType.Integer ? CoercionInputShape.Boolean : CoercionInputShape.Integer,
                            CoercionAction.Fail);
        }
        payloadMapper.coercionConfigFor(LogicalType.Textual)
                .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail);
        this.clock = clock;
        this.replay = replay;
    }

    public List<LichessGameDto> fetchGamesByUsername(String username, int max) {
        if (max < 1 || max > 500) throw new IllegalArgumentException("Import limit must be between 1 and 500 games");
        try {
            return restClient.get().uri(builder -> builder.path("/api/games/user/{username}")
                            .queryParam("max", max).queryParam("opening", true).queryParam("moves", true).queryParam("pgnInJson", true)
                            .queryParam("clocks", false).queryParam("evals", false).queryParam("accuracy", false).build(username))
                    .exchange((request, response) -> {
                        int status = response.getStatusCode().value();
                        if (status == 429) throw new LichessRateLimitException(RetryAfter.parse(
                                response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER), clock.instant()));
                        if (status == 404) throw new NotFoundException("Lichess player not found: " + username);
                        if (status != 200) throw new SyncException("Lichess returned HTTP " + status);
                        var games = new ArrayList<LichessGameDto>();
                        NdjsonReader.read(response.getBody(), max, line -> {
                            LichessGamePayload payload = parse(line);
                            if (payload.hasResult()) games.add(map(payload, username));
                        });
                        return List.copyOf(games);
                    });
        } catch (NotFoundException | SyncException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new SyncException("Failed to import Lichess games for player: " + username, exception);
        }
    }

    private LichessGamePayload parse(String line) {
        try {
            var payload = payloadMapper.readValue(line, LichessGamePayload.class);
            if (payload == null) throw new IllegalArgumentException("Expected a game object");
            return payload;
        } catch (JsonProcessingException | IllegalArgumentException exception) {
            throw new SyncException("Malformed Lichess game record", exception);
        }
    }

    private LichessGameDto map(LichessGamePayload game, String username) {
        boolean white = username.equalsIgnoreCase(game.players().white().username());
        boolean black = username.equalsIgnoreCase(game.players().black().username());
        if (white == black) throw new SyncException("Lichess game does not identify the requested player's side");
        var opponent = white ? game.players().black() : game.players().white();
        var result = game.winner() == null ? GameResult.DRAW
                : (white == (game.winner() == LichessGamePayload.Color.WHITE) ? GameResult.WIN : GameResult.LOSS);
        return new LichessGameDto(game.id(), opponent.displayName(), result,
                game.opening() == null ? "Unknown opening" : game.opening().name(), game.speed(), game.rated(),
                Instant.ofEpochMilli(game.createdAt()), replay.source(game),
                white ? com.autotests.lichessbackend.util.PlayerColor.WHITE : com.autotests.lichessbackend.util.PlayerColor.BLACK);
    }
}
