package com.autotests.lichessbackend.development;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class LocalDevelopmentInitializerTest {
    private static final String JWT = Base64.getEncoder().encodeToString(new byte[48]);
    @TempDir Path project;

    @Test
    void mainLaunchLoadsGeneratedCredentialsAndEngineBeforeBeanCreation() throws IOException {
        prepareProject();
        Files.createDirectories(project.resolve(".local/stockfish"));
        Files.writeString(project.resolve(".local/stockfish/runtime.json"), "{\"path\":\"C:/chess/stockfish.exe\"}");
        var started = new AtomicBoolean();
        var environment = developmentEnvironment();
        try (var context = context(environment)) {
            new LocalDevelopmentInitializer(project, directory -> {
                assertEquals(project, directory);
                started.set(true);
            }).initialize(context);

            assertTrue(started.get());
            assertEquals("jdbc:postgresql://127.0.0.1:55445/lichess", environment.getProperty("spring.datasource.url"));
            assertEquals("lichess", environment.getProperty("DB_USERNAME"));
            assertEquals("local-password", environment.getProperty("spring.datasource.password"));
            assertEquals(JWT, environment.getProperty("application.security.jwt.secret-key"));
            assertEquals("C:/chess/stockfish.exe", environment.getProperty("STOCKFISH_PATH"));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"prod", "test", "dev,prod", "dev,test"})
    void productionAndTestNeverReadLocalSecretsOrLaunchPostgres(String profiles) {
        var environment = developmentEnvironment();
        environment.setActiveProfiles(profiles.split(","));
        try (var context = context(environment)) {
            new LocalDevelopmentInitializer(project, directory -> fail("Must not launch PostgreSQL")).initialize(context);
            assertNull(environment.getProperty("JWT_SECRET"));
            assertNull(environment.getPropertySources().get("local-development"));
        }
    }

    @Test
    void externalDatabaseDoesNotReceiveSavedLocalCredentials() throws IOException {
        prepareProject();
        var environment = developmentEnvironment().withProperty("DB_URL", "jdbc:postgresql://db.example/chess")
                .withProperty("DB_USERNAME", "external-user").withProperty("DB_PASSWORD", "external-password")
                .withProperty("JWT_SECRET", "external-key");
        try (var context = context(environment)) {
            new LocalDevelopmentInitializer(project, directory -> fail("Must not launch PostgreSQL")).initialize(context);
            assertEquals("jdbc:postgresql://db.example/chess", environment.getProperty("spring.datasource.url"));
            assertEquals("external-password", environment.getProperty("spring.datasource.password"));
            assertEquals("external-key", environment.getProperty("application.security.jwt.secret-key"));
        }
    }

    @Test
    void explicitlyConfiguredValuesOverrideSavedDefaults() throws IOException {
        prepareProject();
        var environment = developmentEnvironment().withProperty("DB_PASSWORD", "explicit-password")
                .withProperty("JWT_SECRET", "explicit-key").withProperty("STOCKFISH_PATH", "D:/engine.exe");
        try (var context = context(environment)) {
            new LocalDevelopmentInitializer(project, directory -> {}).initialize(context);
            assertEquals("explicit-password", environment.getProperty("spring.datasource.password"));
            assertEquals("explicit-key", environment.getProperty("application.security.jwt.secret-key"));
            assertEquals("D:/engine.exe", environment.getProperty("STOCKFISH_PATH"));
        }
    }

    @Test
    void optOutSkipsPreparationEvenWithDefaultDevProfile() {
        var environment = developmentEnvironment().withProperty("local.development.enabled", "false");
        try (var context = context(environment)) {
            new LocalDevelopmentInitializer(project, directory -> fail("Must not launch PostgreSQL")).initialize(context);
            assertNull(environment.getPropertySources().get("local-development"));
        }
    }

    @Test
    void incorrectWorkingDirectoryExplainsHowToFixRunConfiguration() {
        try (var context = context(developmentEnvironment())) {
            var error = assertThrows(IllegalStateException.class,
                    () -> new LocalDevelopmentInitializer(project, directory -> fail()).initialize(context));
            assertTrue(error.getMessage().contains("Run from the project directory"));
        }
    }

    @Test
    void malformedSettingsNeverIncludeSecretContentsInException() throws IOException {
        prepareProject();
        Files.writeString(project.resolve(".local/postgres/settings.json"), "{\"password\":\"super-private\",BROKEN");
        try (var context = context(developmentEnvironment())) {
            var error = assertThrows(IllegalStateException.class,
                    () -> new LocalDevelopmentInitializer(project, directory -> {}).initialize(context));
            assertFalse(error.getMessage().contains("super-private"));
            assertNull(error.getCause());
        }
    }

    private void prepareProject() throws IOException {
        Files.createDirectories(project.resolve("scripts"));
        Files.writeString(project.resolve("scripts/Start-LocalDatabase.ps1"), "# Test launcher");
        Files.createDirectories(project.resolve(".local/postgres"));
        Files.writeString(project.resolve(".local/postgres/settings.json"), """
                {"port":55445,"password":"local-password","jwtSecret":"%s"}
                """.formatted(JWT));
    }

    private static MockEnvironment developmentEnvironment() {
        var environment = new MockEnvironment().withProperty("spring.datasource.url", "${DB_URL:jdbc:postgresql://127.0.0.1:55440/lichess}")
                .withProperty("spring.datasource.password", "${DB_PASSWORD}")
                .withProperty("application.security.jwt.secret-key", "${JWT_SECRET}");
        environment.setDefaultProfiles("dev");
        return environment;
    }

    private static GenericApplicationContext context(MockEnvironment environment) {
        var context = new GenericApplicationContext();
        context.setEnvironment(environment);
        return context;
    }
}
