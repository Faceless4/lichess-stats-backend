package com.autotests.lichessbackend.controller;

import com.autotests.lichessbackend.dto.LichessGameDto;
import com.autotests.lichessbackend.repository.PlayerRepository;
import com.autotests.lichessbackend.service.LichessClient;
import com.autotests.lichessbackend.service.PlayerGameImportService;
import com.autotests.lichessbackend.util.GameResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PlayerApiIntegrationTest extends com.autotests.lichessbackend.support.PostgresIntegrationSupport {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired PlayerRepository players;
    @Autowired PlayerGameImportService importer;
    @MockitoBean LichessClient client;

    @Test
    void anonymousRequestsCannotCreatePlayersOrSynchronizeGames() throws Exception {
        mvc.perform(post("/players-page").param("username", "anonymous-player"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/players-page/anonymous-player/sync"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/players").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"anonymous-player\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/players/anonymous-player/sync"))
                .andExpect(status().isUnauthorized());
        assertTrue(players.findByUsernameIgnoreCase("anonymous-player").isEmpty());
        verifyNoInteractions(client);
    }

    @Test
    void publicPageRendersDtoAndFormsTargetAuthenticatedApi() throws Exception {
        importer.storeGames("page-player", List.of(new LichessGameDto(
                "page-game", "opponent", GameResult.DRAW, null, "blitz", false, null)));
        mvc.perform(get("/players-page").param("size", "100"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("data-server-rendered=\"true\"")))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("Этот HTML-файл является шаблоном"))))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("/api/players/page-player/sync")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("/js/players.js")));
        mvc.perform(get("/js/players.js")).andExpect(status().isOk());
    }

    @Test
    void authenticatedUserCanCreatePlayerAndGameAndReadBoundedDtos() throws Exception {
        String token = register("resource-user");
        var admin = users.findByUsername("resource-user").orElseThrow();
        admin.setRole(com.autotests.lichessbackend.util.Role.ADMIN);
        users.save(admin);
        var response = mvc.perform(post("/api/players").header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"username\":\"resource-player\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.storedGames").value(0))
                .andExpect(jsonPath("$.games").doesNotExist()).andReturn();
        long playerId = json.readTree(response.getResponse().getContentAsString()).get("id").asLong();
        String game = """
                {"playerId":%d,"lichessGameId":"resource-game","opponentUsername":"bob","result":"WIN"}
                """.formatted(playerId);
        var created = mvc.perform(post("/api/games").header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON).content(game))
                .andExpect(status().isOk()).andExpect(jsonPath("$.playerId").value(playerId))
                .andExpect(jsonPath("$.player").doesNotExist()).andReturn();
        long gameId = json.readTree(created.getResponse().getContentAsString()).get("id").asLong();
        mvc.perform(get("/api/games/{id}", gameId).header("Authorization", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result").value("WIN"));
        mvc.perform(get("/api/games").header("Authorization", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].player").doesNotExist());
        mvc.perform(get("/api/players/id/{id}", playerId).header("Authorization", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.storedGames").value(1))
                .andExpect(jsonPath("$.games").doesNotExist());
        mvc.perform(get("/api/players/resource-player").header("Authorization", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.storedGames").value(1));
        mvc.perform(get("/api/players").header("Authorization", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].games").doesNotExist());
        mvc.perform(post("/api/games").header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON).content(game))
                .andExpect(status().isConflict());
    }

    @Test
    void authenticatedUserCanSyncThroughApiUsedByForm() throws Exception {
        String token = register("sync-ui-user");
        mvc.perform(put("/api/me/lichess-profile").header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"username\":\"sync-ui-player\"}"))
                .andExpect(status().isOk());
        when(client.fetchGamesByUsername("sync-ui-player", 30)).thenReturn(List.of(
                new LichessGameDto("sync-ui-game", "opponent", GameResult.WIN, null, "blitz", true, null)));
        var queued = mvc.perform(post("/api/players/sync-ui-player/sync").header("Authorization", token))
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(header().exists("Location")).andReturn();
        String location = queued.getResponse().getHeader("Location");
        verifyNoInteractions(client);
        try (var worker = new WorkerForTest(jobs, client, requestGate)) {
            worker.instance.tick();
            var deadline = java.time.Instant.now().plusSeconds(5);
            while (java.time.Instant.now().isBefore(deadline)) {
                var result = mvc.perform(get(location).header("Authorization", token)).andReturn();
                if (json.readTree(result.getResponse().getContentAsString()).path("status").asText().equals("SUCCEEDED")) break;
                Thread.sleep(20);
            }
        }
        mvc.perform(get(location).header("Authorization", token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED")).andExpect(jsonPath("$.importedGames").value(1));
        verify(client).fetchGamesByUsername("sync-ui-player", 30);
    }

    @Test
    void malformedTokenAndTokenForDeletedAccountReturnUnauthorized() throws Exception {
        mvc.perform(get("/api/players").header("Authorization", "Bearer invalid-token"))
                .andExpect(status().isUnauthorized());
        String token = register("deleted-user");
        users.delete(users.findByUsername("deleted-user").orElseThrow());
        mvc.perform(get("/api/players").header("Authorization", token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void oldMvcWriteRoutesAreRemovedEvenForAuthenticatedUsers() throws Exception {
        String token = register("legacy-route-user");
        mvc.perform(post("/players-page").header("Authorization", token).param("username", "legacy-player"))
                .andExpect(status().isMethodNotAllowed());
        assertTrue(players.findByUsernameIgnoreCase("legacy-player").isEmpty());
    }

    @Test
    void regularUserCannotAccessAdministrationOrLogs() throws Exception {
        String token = register("regular-role-user");
        mvc.perform(get("/api/admin/dashboard").header("Authorization", token))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/logs").header("Authorization", token))
                .andExpect(status().isForbidden());
    }

    @Test
    void logsShellIsPublicButLogDataRequiresAdministrator() throws Exception {
        mvc.perform(get("/logs-page")).andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("/js/logs.js")));
        mvc.perform(get("/api/admin/logs")).andExpect(status().isUnauthorized());
        String token = register("log-admin-user");
        var admin = users.findByUsername("log-admin-user").orElseThrow();
        admin.setRole(com.autotests.lichessbackend.util.Role.ADMIN);
        users.save(admin);
        mvc.perform(get("/api/admin/logs").header("Authorization", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isArray())
                .andExpect(header().string("Cache-Control", "no-store"));
    }


    @Test
    void regularUserCannotAddManualGames() throws Exception {
        String token = register("manual-denied-user");
        mvc.perform(post("/api/games").header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"playerId":1,"lichessGameId":"fake","opponentUsername":"bob","result":"WIN"}
                        """))
                .andExpect(status().isForbidden());
    }

    @Autowired com.autotests.lichessbackend.repository.UserRepository users;

    @Test
    void invalidNumericIdReturnsBadRequest() throws Exception {
        mvc.perform(get("/api/games/not-a-number").header("Authorization", register("invalid-id-user")))
                .andExpect(status().isBadRequest());
    }

    @org.springframework.beans.factory.annotation.Value("${application.security.jwt.secret-key}")
    String jwtSecret;

    @Test
    void signedTokensWithoutRequiredClaimsReturnUnauthorized() throws Exception {
        register("claim-check-user");
        var key = io.jsonwebtoken.security.Keys.hmacShaKeyFor(io.jsonwebtoken.io.Decoders.BASE64.decode(jwtSecret));
        String noExpiration = io.jsonwebtoken.Jwts.builder().subject("claim-check-user").signWith(key).compact();
        String noSubject = io.jsonwebtoken.Jwts.builder()
                .expiration(new java.util.Date(System.currentTimeMillis() + 60_000)).signWith(key).compact();
        for (String token : List.of(noExpiration, noSubject)) {
            mvc.perform(get("/api/players").header("Authorization", "Bearer " + token))
                    .andExpect(status().isUnauthorized());
        }
    }

    @Test
    void unsupportedRequestContentTypeReturnsUnsupportedMediaType() throws Exception {
        mvc.perform(post("/api/players").header("Authorization", register("content-type-user"))
                        .contentType(MediaType.TEXT_PLAIN).content("alice"))
                .andExpect(status().isUnsupportedMediaType());
    }

    @Test
    void unsupportedSortReturnsBadRequest() throws Exception {
        mvc.perform(get("/api/players").param("sort", "missingField")
                        .header("Authorization", register("invalid-sort-user")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void invalidSyncUsernameDoesNotContactLichess() throws Exception {
        mvc.perform(post("/api/players/bad name/sync")
                        .header("Authorization", register("invalid-sync-user")))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(client);
    }

    private String register(String username) throws Exception {
        var response = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(java.util.Map.of("username", username, "password", "password123"))))
                .andExpect(status().isOk()).andReturn();
        return "Bearer " + json.readTree(response.getResponse().getContentAsString()).get("token").asText();
    }

    @Test
    void profilesArePersonalAndSyncCannotTargetAnotherPlayer() throws Exception {
        String first = register("profile-first");
        String second = register("profile-second");
        mvc.perform(get("/api/me/lichess-profile").header("Authorization", first)).andExpect(status().isNotFound());
        for (String token : List.of(first, second)) {
            mvc.perform(put("/api/me/lichess-profile").header("Authorization", token)
                            .contentType(MediaType.APPLICATION_JSON).content("{\"username\":\"Profile-Player\"}"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.ownershipVerified").value(false));
        }
        mvc.perform(get("/api/me/lichess-profile").header("Authorization", first))
                .andExpect(status().isOk()).andExpect(jsonPath("$.username").value("Profile-Player"));
        mvc.perform(post("/api/players/another-player/sync").header("Authorization", first))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/me/lichess-profile").header("Authorization", first)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"username\":\"bad name\"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(client);
        importer.storeGames("other-profile-games", List.of(new LichessGameDto(
                "other-profile-game", "opponent", GameResult.DRAW, null, "blitz", false, null)));
        var other = players.findByUsernameIgnoreCase("other-profile-games").orElseThrow();
        long gameId = games.findAllByPlayer(other).getFirst().getId();
        mvc.perform(get("/api/me/games/{id}/positions", gameId).header("Authorization", first))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/me/games").header("Authorization", first))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
    }

    @Autowired com.autotests.lichessbackend.repository.GameRepository games;
    @Autowired com.autotests.lichessbackend.sync.SyncJobService jobs;
    @Autowired com.autotests.lichessbackend.service.LichessRequestGate requestGate;

    private static class WorkerForTest implements AutoCloseable {
        final com.autotests.lichessbackend.sync.SyncJobWorker instance;
        WorkerForTest(com.autotests.lichessbackend.sync.SyncJobService jobs, LichessClient client,
                      com.autotests.lichessbackend.service.LichessRequestGate gate) {
            instance = new com.autotests.lichessbackend.sync.SyncJobWorker(jobs, client, gate, 30);
        }
        public void close() { instance.stop(); }
    }

    @Test
    void instantContractAcceptsOffsetsAndRejectsZoneFreeDates() throws Exception {
        String token = register("instant-api-user");
        var admin = users.findByUsername("instant-api-user").orElseThrow();
        admin.setRole(com.autotests.lichessbackend.util.Role.ADMIN);
        users.save(admin);
        importer.storeGames("instant-player", List.of());
        long playerId = players.findByUsernameIgnoreCase("instant-player").orElseThrow().getId();
        String body = """
                {"playerId":%d,"lichessGameId":"instant-game","opponentUsername":"bob","result":"WIN",
                 "playedAt":"2026-01-02T12:30:00.123456789+02:00"}
                """.formatted(playerId);
        var created = mvc.perform(post("/api/games").header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.playedAt").value("2026-01-02T10:30:00.123456Z")).andReturn();
        long gameId = json.readTree(created.getResponse().getContentAsString()).get("id").asLong();
        mvc.perform(get("/api/games/{id}", gameId).header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.playedAt").value("2026-01-02T10:30:00.123456Z"));
        mvc.perform(get("/api/players/instant-player").header("Authorization", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.createdAt", org.hamcrest.Matchers.endsWith("Z")));
        String invalid = body.replace("instant-game", "zone-free-game")
                .replace("2026-01-02T12:30:00.123456789+02:00", "2026-01-02T12:30:00");
        mvc.perform(post("/api/games").header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON).content(invalid))
                .andExpect(status().isBadRequest());
    }
}
