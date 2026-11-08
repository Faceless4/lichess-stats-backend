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
class PlayerApiIntegrationTest {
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
        when(client.fetchGamesByUsername("sync-ui-player", 30)).thenReturn(List.of(
                new LichessGameDto("sync-ui-game", "opponent", GameResult.WIN, null, "blitz", true, null)));
        mvc.perform(post("/api/players/sync-ui-player/sync").header("Authorization", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.importedGames").value(1));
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
        mvc.perform(get("/logs-page").header("Authorization", token))
                .andExpect(status().isForbidden());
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

    private String register(String username) throws Exception {
        var response = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(java.util.Map.of("username", username, "password", "password123"))))
                .andExpect(status().isOk()).andReturn();
        return "Bearer " + json.readTree(response.getResponse().getContentAsString()).get("token").asText();
    }
}
