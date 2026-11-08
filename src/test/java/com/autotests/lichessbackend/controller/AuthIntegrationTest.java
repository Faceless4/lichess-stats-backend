package com.autotests.lichessbackend.controller;

import com.autotests.lichessbackend.repository.UserRepository;
import com.autotests.lichessbackend.util.Role;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;

    @Test
    void publicRegistrationCannotGrantAdministratorRole() throws Exception {
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"username":"http-user","password":"password123","role":"ADMIN"}
                        """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.token").isNotEmpty());
        var user = users.findByUsername("http-user").orElseThrow();
        assertEquals(Role.USER, user.getRole());
        assertNotEquals("password123", user.getPassword());
    }

    @Test
    void invalidCredentialsReturnUnauthorized() throws Exception {
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"username":"unknown","password":"wrong"}
                        """))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void missingCredentialsReturnBadRequest() throws Exception {
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void duplicateRegistrationReturnsConflictAndValidCredentialsCanLogin() throws Exception {
        String body = """
                {"username":"duplicate-user","password":"password123"}
                """;
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.token").isNotEmpty());
    }

    @Test
    void invalidGameBodyReturnsBadRequest() throws Exception {
        var registered = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"username":"game-validator","password":"password123"}
                        """))
                .andExpect(status().isOk()).andReturn();
        String token = new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree(registered.getResponse().getContentAsString()).get("token").asText();
        mvc.perform(post("/api/games").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/games").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"lichessGameId":"game1234","opponentUsername":"bob","playerId":1,"result":"INVALID"}
                        """))
                .andExpect(status().isBadRequest());
    }
}
