package com.autotests.lichessbackend.coach;

import com.autotests.lichessbackend.exception.*;
import com.autotests.lichessbackend.service.UserProfileService;
import com.autotests.lichessbackend.training.*;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.*;

@Service
public class CoachService {
    public record Explanation(UUID id, UUID attemptId, String status, CoachText text, String model, String error,
                              int launches, Long inputTokens, Long outputTokens, Instant createdAt) {}
    public record Claim(UUID id, UUID token, String factsJson) {}
    private final JdbcTemplate jdbc;
    private final TrainingStore training;
    private final UserProfileService profiles;
    private final ObjectMapper json;
    private final int dailyLimit;
    private final String model;
    private final RowMapper<Explanation> mapper;

    public CoachService(JdbcTemplate jdbc, TrainingStore training, UserProfileService profiles, ObjectMapper json,
            @Value("${coach.max-launches-per-day:10}") int dailyLimit, @Value("${coach.codex.model:}") String model) {
        if (dailyLimit < 0 || dailyLimit > 100) throw new IllegalArgumentException("Invalid daily Codex launch limit");
        this.jdbc = jdbc; this.training = training; this.profiles = profiles; this.json = json; this.dailyLimit = dailyLimit; this.model = model;
        mapper = (rs, row) -> new Explanation(rs.getObject("id", UUID.class), rs.getObject("attempt_id", UUID.class), rs.getString("status"),
                text(rs.getString("result_json")), rs.getString("model"), rs.getString("last_error"), rs.getInt("attempts"),
                rs.getObject("input_tokens", Long.class), rs.getObject("output_tokens", Long.class), rs.getObject("created_at", OffsetDateTime.class).toInstant());
    }

    @Transactional
    public Explanation request(long owner, UUID attemptId) {
        profiles.lockUser(owner);
        var attempt = training.attempt(owner, attemptId);
        if (!attempt.status().equals("SUCCEEDED")) throw new ConflictException("Сначала дождитесь проверки хода Stockfish.");
        var existing = jdbc.query("SELECT * FROM coach_explanations WHERE owner_id = ? AND attempt_id = ?", mapper, owner, attemptId);
        if (!existing.isEmpty()) return existing.getFirst();
        var result = attempt.result();
        var facts = new LinkedHashMap<String, Object>();
        facts.put("fen", result.original().fen());
        facts.put("scorePerspective", result.original().fen().split(" ")[1].equals("w") ? "WHITE" : "BLACK");
        facts.put("originalMistake", result.original().quality());
        facts.put("originalScoreBefore", result.original().best().score());
        facts.put("originalScoreAfter", result.original().played().score());
        facts.put("originalLine", TrainingResult.line(result.original().fen(), result.original().played().pv()).stream().limit(8).toList());
        facts.put("trainingVerdict", result.verdict());
        facts.put("submittedMove", result.chosenSan());
        facts.put("bestScore", result.best().score());
        facts.put("submittedScore", result.chosen().score());
        facts.put("bestLine", result.bestLine().stream().limit(8).toList());
        facts.put("submittedLine", result.chosenLine().stream().limit(8).toList());
        String payload = encode(facts);
        String key = hash("coach-v1|" + model + "|" + payload);
        var cached = jdbc.query("SELECT * FROM coach_explanations WHERE owner_id = ? AND cache_key = ? AND status = 'SUCCEEDED' ORDER BY created_at DESC LIMIT 1", mapper, owner, key);
        UUID id = UUID.randomUUID();
        var cache = cached.isEmpty() ? null : cached.getFirst();
        jdbc.update("""
                INSERT INTO coach_explanations(id, owner_id, attempt_id, cache_key, facts_json, status, result_json, model, finished_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, CASE WHEN ? THEN clock_timestamp() ELSE NULL END)
                """, id, owner, attemptId, key, payload, cache == null ? "PENDING" : "SUCCEEDED",
                cache == null ? null : encode(cache.text()), cache == null ? null : cache.model(), cache != null);
        return get(owner, id);
    }

    @Transactional(readOnly = true)
    public Explanation get(long owner, UUID id) {
        return jdbc.query("SELECT * FROM coach_explanations WHERE id = ? AND owner_id = ?", mapper, id, owner).stream()
                .findFirst().orElseThrow(() -> new NotFoundException("Объяснение не найдено."));
    }

    @Transactional
    public Explanation retry(long owner, UUID id) {
        profiles.lockUser(owner);
        var existing = get(owner, id);
        if (!existing.status().equals("FAILED")) return existing;
        if (existing.launches() >= 3) throw new ConflictException("Достигнут предел повторных запусков для этого объяснения.");
        jdbc.update("UPDATE coach_explanations SET status = 'PENDING', last_error = NULL, finished_at = NULL WHERE id = ? AND owner_id = ? AND status = 'FAILED'", id, owner);
        return get(owner, id);
    }

    @Transactional
    public Optional<Claim> claim() {
        if (jdbc.query("SELECT id FROM coach_dispatch WHERE id = 1 FOR UPDATE SKIP LOCKED", (rs, row) -> rs.getInt(1)).isEmpty()) return Optional.empty();
        jdbc.update("""
                UPDATE coach_explanations SET status = 'FAILED', last_error = 'Получение объяснения прервано. Его можно запросить повторно.',
                  token = NULL, lease_until = NULL, finished_at = clock_timestamp()
                WHERE status = 'RUNNING' AND lease_until <= clock_timestamp()
                """);
        if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM coach_explanations WHERE status = 'RUNNING')", Boolean.class))) return Optional.empty();
        var pending = jdbc.query("SELECT * FROM coach_explanations WHERE status = 'PENDING' ORDER BY created_at, id LIMIT 1 FOR UPDATE SKIP LOCKED", mapper);
        if (pending.isEmpty()) return Optional.empty();
        var next = pending.getFirst();
        jdbc.update("INSERT INTO coach_daily_usage(day, launches) VALUES ((clock_timestamp() AT TIME ZONE 'UTC')::date, 0) ON CONFLICT (day) DO NOTHING");
        if (jdbc.update("UPDATE coach_daily_usage SET launches = launches + 1 WHERE day = (clock_timestamp() AT TIME ZONE 'UTC')::date AND launches < ?", dailyLimit) != 1) {
            jdbc.update("UPDATE coach_explanations SET status = 'FAILED', last_error = 'Дневной лимит объяснений приложения исчерпан. Повторите запрос завтра (UTC).', finished_at = clock_timestamp() WHERE id = ?", next.id());
            return Optional.empty();
        }
        UUID token = UUID.randomUUID();
        jdbc.update("""
                UPDATE coach_explanations SET status = 'RUNNING', attempts = attempts + 1, token = ?,
                  lease_until = clock_timestamp() + INTERVAL '120 seconds' WHERE id = ?
                """, token, next.id());
        String facts = jdbc.queryForObject("SELECT facts_json FROM coach_explanations WHERE id = ?", String.class, next.id());
        return Optional.of(new Claim(next.id(), token, facts));
    }

    @Transactional
    public void complete(Claim claim, CoachGateway.Generated generated) {
        jdbc.update("""
                UPDATE coach_explanations SET status = 'SUCCEEDED', result_json = ?, model = ?, input_tokens = ?, output_tokens = ?,
                  token = NULL, lease_until = NULL, finished_at = clock_timestamp(), last_error = NULL
                WHERE id = ? AND token = ? AND status = 'RUNNING' AND lease_until > clock_timestamp()
                """, encode(generated.text()), generated.model(), generated.inputTokens(), generated.outputTokens(), claim.id(), claim.token());
    }

    @Transactional
    public void fail(Claim claim, String message) {
        jdbc.update("""
                UPDATE coach_explanations SET status = 'FAILED', last_error = ?, token = NULL, lease_until = NULL, finished_at = clock_timestamp()
                WHERE id = ? AND token = ? AND status = 'RUNNING'
                """, message.substring(0, Math.min(255, message.length())), claim.id(), claim.token());
    }

    private String encode(Object value) {
        try { return json.writeValueAsString(value); }
        catch (JsonProcessingException invalid) { throw new IllegalStateException("Cannot encode coach data", invalid); }
    }
    private CoachText text(String value) {
        if (value == null) return null;
        try { return json.readValue(value, CoachText.class); }
        catch (JsonProcessingException invalid) { throw new IllegalStateException("Invalid cached coach explanation", invalid); }
    }
    private String hash(String value) {
        try { return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
