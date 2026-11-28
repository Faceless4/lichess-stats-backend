package com.autotests.lichessbackend.controller;

import com.autotests.lichessbackend.dto.AuthResponse;
import com.autotests.lichessbackend.dto.RegisterRequest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class WebRuntimeIntegrationTest extends com.autotests.lichessbackend.support.PostgresIntegrationSupport {
    @Autowired TestRestTemplate http;

    @Test
    void forbiddenStatusSurvivesServletErrorDispatch() {
        var registration = http.postForEntity("/api/auth/register",
                new RegisterRequest("http-forbidden-user", "password123"), AuthResponse.class);
        assertEquals(HttpStatus.OK, registration.getStatusCode());
        assertNotNull(registration.getBody());
        var headers = new HttpHeaders();
        headers.setBearerAuth(registration.getBody().token());
        var request = new HttpEntity<Void>(headers);
        assertEquals(HttpStatus.FORBIDDEN,
                http.exchange("/api/admin/logs", HttpMethod.GET, request, String.class).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN,
                http.exchange("/api/admin/dashboard", HttpMethod.GET, request, String.class).getStatusCode());
    }

    @Test
    void publicMissingResourceIsNotFoundAndDirectErrorUrlStillRequiresAuthentication() {
        assertEquals(HttpStatus.NOT_FOUND, http.getForEntity("/js/no-such-script.js", String.class).getStatusCode());
        assertEquals(HttpStatus.UNAUTHORIZED, http.getForEntity("/error", String.class).getStatusCode());
    }
}
