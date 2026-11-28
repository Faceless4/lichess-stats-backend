package com.autotests.lichessbackend.development;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.function.Consumer;

/** Prepares a source-checkout launch; deliberately registered by main, not component scanning. */
public final class LocalDevelopmentInitializer implements ApplicationContextInitializer<ConfigurableApplicationContext> {
    private static final String DEFAULT_DATABASE_URL = "jdbc:postgresql://127.0.0.1:55440/lichess";
    private final Path projectDirectory;
    private final Consumer<Path> startDatabase;

    public LocalDevelopmentInitializer() {
        this(Path.of("").toAbsolutePath(), LocalDatabaseLauncher::start);
    }

    LocalDevelopmentInitializer(Path projectDirectory, Consumer<Path> startDatabase) {
        this.projectDirectory = projectDirectory;
        this.startDatabase = startDatabase;
    }

    @Override
    public void initialize(ConfigurableApplicationContext context) {
        var environment = context.getEnvironment();
        if (!environment.matchesProfiles("dev & !prod & !test")
                || !environment.getProperty("local.development.enabled", Boolean.class, true)) {
            return;
        }
        var properties = new LinkedHashMap<String, Object>();
        boolean useLocalDatabase = environment.getProperty("DB_URL") == null
                && DEFAULT_DATABASE_URL.equals(environment.getProperty("spring.datasource.url"));
        if (useLocalDatabase) {
            Path script = projectDirectory.resolve("scripts/Start-LocalDatabase.ps1");
            if (!Files.isRegularFile(script)) {
                throw new IllegalStateException("Run from the project directory containing scripts/Start-LocalDatabase.ps1. "
                        + "For an external database, set DB_URL, DB_USERNAME, DB_PASSWORD and JWT_SECRET.");
            }
            startDatabase.accept(projectDirectory);
            JsonNode settings = readJson(projectDirectory.resolve(".local/postgres/settings.json"));
            int port = settings.path("port").asInt();
            if (port < 1 || port > 65535) {
                throw new IllegalStateException("Invalid port in .local/postgres/settings.json");
            }
            String password = requiredText(settings, "password", ".local/postgres/settings.json");
            String jwtSecret = requiredText(settings, "jwtSecret", ".local/postgres/settings.json");
            validateJwtSecret(jwtSecret);
            properties.put("DB_URL", "jdbc:postgresql://127.0.0.1:" + port + "/lichess");
            properties.put("DB_USERNAME", "lichess");
            properties.put("DB_PASSWORD", password);
            properties.put("JWT_SECRET", jwtSecret);
        }
        Path engineSettings = projectDirectory.resolve(".local/stockfish/runtime.json");
        if (Files.isRegularFile(engineSettings) && environment.getProperty("STOCKFISH_PATH") == null) {
            properties.put("STOCKFISH_PATH", requiredText(readJson(engineSettings), "path", ".local/stockfish/runtime.json"));
        }
        // Terminal, IDE and command-line settings always take precedence over saved local defaults.
        environment.getPropertySources().addLast(new MapPropertySource("local-development", properties));
    }

    private static JsonNode readJson(Path path) {
        try {
            JsonNode settings = new ObjectMapper().readTree(path.toFile());
            if (settings == null || !settings.isObject()) throw new IOException("Expected a JSON object");
            return settings;
        } catch (IOException failure) {
            // Jackson's parse exception can contain credential values; do not attach it to startup logs.
            throw new IllegalStateException("Cannot read local settings: " + path.getFileName());
        }
    }

    private static String requiredText(JsonNode settings, String name, String file) {
        JsonNode value = settings.path(name);
        if (!value.isTextual() || value.textValue().isBlank()) {
            throw new IllegalStateException("Missing " + name + " in " + file);
        }
        return value.textValue();
    }

    private static void validateJwtSecret(String secret) {
        try {
            if (Base64.getDecoder().decode(secret).length >= 32) return;
        } catch (IllegalArgumentException ignored) {
            // Report a safe configuration error without echoing the key.
        }
        throw new IllegalStateException("Invalid JWT key in .local/postgres/settings.json; at least 32 random bytes are required");
    }
}
