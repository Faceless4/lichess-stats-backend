package com.autotests.lichessbackend.service;

import com.autotests.lichessbackend.dto.LichessGameDto;
import com.autotests.lichessbackend.exception.SyncException;
import com.autotests.lichessbackend.exception.NotFoundException;
import com.autotests.lichessbackend.exception.LichessRateLimitException;
import com.autotests.lichessbackend.util.RetryAfter;
import com.autotests.lichessbackend.util.GameResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

@Slf4j
@Component
public class LichessClient {

    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public LichessClient(RestClient lichessRestClient, ObjectMapper objectMapper, Clock clock) {
        this.restClient = lichessRestClient;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    public List<LichessGameDto> fetchGamesByUsername(String username, int max) {
        log.debug("Fetching games from Lichess. Username: {}, max: {}", username, max);

        try {
            String response = restClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .path("/api/games/user/{username}")
                            .queryParam("max", max)
                            .queryParam("opening", true)
                            .queryParam("moves", false)
                            .queryParam("clocks", false)
                            .queryParam("evals", false)
                            .queryParam("accuracy", false)
                            .build(username))
                    .retrieve()
                    .onStatus(status -> status.value() == 429, (request, upstreamResponse) -> {
                        throw new LichessRateLimitException(RetryAfter.parse(
                                upstreamResponse.getHeaders().getFirst(HttpHeaders.RETRY_AFTER), clock.instant()));
                    })
                    .onStatus(status -> status.value() == 404, (request, upstreamResponse) -> {
                        throw new NotFoundException("Lichess player not found: " + username);
                    })
                    .body(String.class);

            if (response == null || response.isBlank()) {
                log.warn("Empty response from Lichess for user: {}", username);
                return List.of();
            }

            List<LichessGameDto> games = new ArrayList<>();
            String[] lines = response.split("\\R");

            log.trace("Lichess returned {} NDJSON lines for user: {}", lines.length, username);

            for (String line : lines) {
                if (line == null || line.isBlank()) {
                    continue;
                }

                JsonNode gameNode = objectMapper.readTree(line);
                String status = gameNode.path("status").asText();
                if ("created".equals(status) || "started".equals(status) || "aborted".equals(status)) {
                    continue;
                }
                games.add(mapGame(gameNode, username));
            }

            log.debug("Mapped {} games from Lichess for user: {}", games.size(), username);

            return games;
        } catch (NotFoundException | LichessRateLimitException exception) {
            throw exception;
        } catch (Exception e) {
            log.error("Failed to fetch games from Lichess for user: {}", username, e);
            throw new SyncException("Failed to fetch games from Lichess for user: " + username, e);
        }
    }

    private LichessGameDto mapGame(JsonNode gameNode, String username) {
        String gameId = gameNode.path("id").asText();
        if (gameId.isBlank() || gameId.length() > 255) {
            throw new IllegalArgumentException("Missing or invalid game ID in Lichess response");
        }

        JsonNode playersNode = gameNode.path("players");
        JsonNode whiteNode = playersNode.path("white").path("user");
        JsonNode blackNode = playersNode.path("black").path("user");

        String whiteName = whiteNode.path("name").asText("");
        String blackName = blackNode.path("name").asText("");

        boolean playerIsWhite = username.equalsIgnoreCase(whiteName);
        boolean playerIsBlack = username.equalsIgnoreCase(blackName);
        if (playerIsWhite == playerIsBlack) {
            throw new IllegalArgumentException("Lichess game does not identify the requested player's side");
        }
        String opponentUsername = playerIsWhite ? blackName : whiteName;

        String winner = gameNode.path("winner").asText("");
        GameResult result = resolveResult(playerIsWhite, winner);

        String openingName = gameNode.path("opening").path("name").asText("Unknown opening");
        String speed = gameNode.path("speed").asText("unknown");
        boolean rated = gameNode.path("rated").asBoolean(false);

        long createdAtMillis = gameNode.path("createdAt").asLong(0L);
        LocalDateTime playedAt = createdAtMillis == 0L
                ? null
                : LocalDateTime.ofInstant(Instant.ofEpochMilli(createdAtMillis), ZoneOffset.UTC);

        return new LichessGameDto(
                gameId,
                opponentUsername == null || opponentUsername.isBlank() ? "Unknown" : opponentUsername,
                result,
                openingName,
                speed,
                rated,
                playedAt
        );
    }

    private GameResult resolveResult(boolean playerIsWhite, String winner) {
        if (winner == null || winner.isBlank()) {
            return GameResult.DRAW;
        }
        if (!"white".equals(winner) && !"black".equals(winner)) {
            throw new IllegalArgumentException("Invalid winner in Lichess response");
        }

        if (playerIsWhite && "white".equalsIgnoreCase(winner)) {
            return GameResult.WIN;
        }

        if (!playerIsWhite && "black".equalsIgnoreCase(winner)) {
            return GameResult.WIN;
        }

        return GameResult.LOSS;
    }
}
