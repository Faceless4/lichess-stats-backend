package com.autotests.lichessbackend.training;

import com.autotests.lichessbackend.analysis.*;
import com.autotests.lichessbackend.analysis.engine.*;
import com.autotests.lichessbackend.exception.*;
import com.autotests.lichessbackend.repository.GameSourceRepository;
import com.autotests.lichessbackend.service.UserProfileService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.*;

@Service
@RequiredArgsConstructor
public class TrainingStore {
    public record Exercise(UUID id, long gameId, int ply, String fen, String playerColor, List<String> legalMoves,
                           Map<String, TrainingResult.Step> previews, int attempts, boolean solved, UUID latestAttemptId) {}
    public record Attempt(UUID id, UUID exerciseId, String move, String status, TrainingResult result, String error, Instant createdAt) {}
    public record Position(UUID exerciseId, AnalysisJob job, MoveAssessment original, EnginePosition position) {}
    public record Reservation(Attempt attempt, UUID token) {}

    private final JdbcTemplate jdbc;
    private final AnalysisJobService analyses;
    private final GameSourceRepository sources;
    private final UserProfileService profiles;
    private final ObjectMapper json;

    @Transactional
    public Exercise start(long owner, UUID analysisId, Integer requestedPly) {
        profiles.lockUser(owner);
        var job = analyses.get(owner, analysisId);
        if (job.status() != AnalysisJob.Status.SUCCEEDED) throw new ConflictException("Wait for the game analysis to finish before training");
        var weak = analyses.moves(owner, analysisId, true, 0, 200).content();
        // Up to 1024 own moves can exist in a source, so selection must cover every result page.
        var candidates = new ArrayList<>(weak);
        for (int page = 1; weak.size() == 200; page++) {
            weak = analyses.moves(owner, analysisId, true, page, 200).content();
            candidates.addAll(weak);
        }
        if (candidates.isEmpty()) throw new NotFoundException("This analysis has no weak moves to train");
        MoveAssessment chosen;
        if (requestedPly != null) {
            chosen = candidates.stream().filter(move -> move.ply() == requestedPly).findFirst()
                    .orElseThrow(() -> new NotFoundException("Weak move not found in this analysis"));
        } else {
            var solved = new HashSet<>(jdbc.query("""
                    SELECT e.ply FROM training_exercises e JOIN training_attempts a ON a.exercise_id = e.id
                    WHERE e.owner_id = ? AND e.analysis_job_id = ? AND a.verdict = 'ACCEPTED'
                    """, (rs, row) -> rs.getInt(1), owner, analysisId));
            chosen = candidates.stream().filter(move -> !solved.contains(move.ply())).findFirst().orElse(candidates.getFirst());
        }
        UUID id = jdbc.query("SELECT id FROM training_exercises WHERE owner_id = ? AND analysis_job_id = ? AND ply = ?",
                (rs, row) -> rs.getObject(1, UUID.class), owner, analysisId, chosen.ply()).stream().findFirst().orElse(null);
        if (id == null) {
            id = UUID.randomUUID();
            jdbc.update("INSERT INTO training_exercises(id, owner_id, analysis_job_id, ply) VALUES (?, ?, ?, ?)", id, owner, analysisId, chosen.ply());
        }
        return exercise(owner, id);
    }

    @Transactional(readOnly = true)
    public Exercise exercise(long owner, UUID id) {
        var position = position(owner, id);
        var board = position.position().board();
        var last = jdbc.query("SELECT id FROM training_attempts WHERE owner_id = ? AND exercise_id = ? ORDER BY created_at DESC, id DESC LIMIT 1",
                (rs, row) -> rs.getObject(1, UUID.class), owner, id).stream().findFirst().orElse(null);
        int count = jdbc.queryForObject("SELECT count(*) FROM training_attempts WHERE exercise_id = ? AND status = 'SUCCEEDED'", Integer.class, id);
        boolean solved = Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM training_attempts WHERE exercise_id = ? AND verdict = 'ACCEPTED')", Boolean.class, id));
        var previews = new LinkedHashMap<String, TrainingResult.Step>();
        for (var move : board.legalMoves()) {
            String uci = move.toString();
            previews.put(uci, TrainingResult.line(board.getFen(), List.of(uci)).getFirst());
        }
        return new Exercise(id, position.job().gameId(), position.original().ply(), board.getFen(), position.job().playerColor().name(),
                List.copyOf(previews.keySet()), Map.copyOf(previews), count, solved, last);
    }

    @Transactional(readOnly = true)
    public Position position(long owner, UUID exerciseId) {
        var rows = jdbc.query("SELECT analysis_job_id, ply FROM training_exercises WHERE id = ? AND owner_id = ?",
                (rs, row) -> Map.entry(rs.getObject(1, UUID.class), rs.getInt(2)), exerciseId, owner);
        if (rows.isEmpty()) throw new NotFoundException("Training exercise not found");
        var key = rows.getFirst();
        var job = analyses.get(owner, key.getKey());
        var original = analyses.move(owner, job.id(), key.getValue());
        if (!original.quality().weak()) throw new NotFoundException("Training source move not found");
        var source = sources.findById(job.sourceId()).orElseThrow(() -> new NotFoundException("Training source not found"));
        var moves = source.getUciMoves().isBlank() ? List.<String>of() : List.of(source.getUciMoves().split(" "));
        if (original.ply() > moves.size()) throw new IllegalStateException("Training ply exceeds the source");
        var enginePosition = new EnginePosition(source.getInitialFen(), moves.subList(0, original.ply() - 1));
        if (!enginePosition.board().getFen().equals(original.fen())) throw new IllegalStateException("Training position differs from saved analysis");
        return new Position(exerciseId, job, original, enginePosition);
    }

    @Transactional
    public Reservation reserve(long owner, UUID exerciseId, UUID requestId, String move) {
        profiles.lockUser(owner);
        var position = position(owner, exerciseId);
        expire(owner);
        var existing = findAttempt(owner, requestId);
        if (existing.isPresent()) {
            if (!existing.get().exerciseId().equals(exerciseId) || !existing.get().move().equals(move)) {
                throw new ConflictException("This request id was already used for another move");
            }
            return new Reservation(existing.get(), null);
        }
        if (!position.position().board().legalMoves().stream().map(Object::toString).toList().contains(move)) {
            throw new BadRequestException("Choose a legal move in this position");
        }
        if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM training_attempts WHERE owner_id = ? AND status = 'CHECKING')", Boolean.class, owner))) {
            throw new ConflictException("Your previous move is still being checked");
        }
        if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM training_attempts WHERE id = ?)", Boolean.class, requestId))) {
            throw new ConflictException("Request id is already in use");
        }
        UUID token = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO training_attempts(id, exercise_id, owner_id, move_uci, status, token, lease_until)
                VALUES (?, ?, ?, ?, 'CHECKING', ?, clock_timestamp() + INTERVAL '90 seconds')
                """, requestId, exerciseId, owner, move, token);
        return new Reservation(attempt(owner, requestId), token);
    }

    @Transactional
    public Attempt attempt(long owner, UUID id) {
        expire(owner);
        return findAttempt(owner, id).orElseThrow(() -> new NotFoundException("Training attempt not found"));
    }

    @Transactional
    public Attempt complete(long owner, UUID id, UUID token, TrainingResult result) {
        jdbc.update("""
                UPDATE training_attempts SET status = 'SUCCEEDED', verdict = ?, result_json = ?, token = NULL,
                  lease_until = NULL, finished_at = clock_timestamp() WHERE id = ? AND owner_id = ? AND token = ?
                  AND status = 'CHECKING' AND lease_until > clock_timestamp()
                """, result.verdict().name(), encode(result), id, owner, token);
        return attempt(owner, id);
    }

    @Transactional
    public void fail(long owner, UUID id, UUID token, String message) {
        jdbc.update("""
                UPDATE training_attempts SET status = 'FAILED', last_error = ?, token = NULL, lease_until = NULL,
                  finished_at = clock_timestamp() WHERE id = ? AND owner_id = ? AND token = ? AND status = 'CHECKING'
                """, message, id, owner, token);
    }

    private Optional<Attempt> findAttempt(long owner, UUID id) {
        return jdbc.query("SELECT * FROM training_attempts WHERE id = ? AND owner_id = ?", (rs, row) -> new Attempt(
                rs.getObject("id", UUID.class), rs.getObject("exercise_id", UUID.class), rs.getString("move_uci"),
                rs.getString("status"), decode(rs.getString("result_json")), rs.getString("last_error"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant()), id, owner).stream().findFirst();
    }

    private void expire(long owner) {
        jdbc.update("""
                UPDATE training_attempts SET status = 'FAILED', last_error = 'Move check was interrupted. Please try again.',
                  token = NULL, lease_until = NULL, finished_at = clock_timestamp()
                WHERE owner_id = ? AND status = 'CHECKING' AND lease_until <= clock_timestamp()
                """, owner);
    }

    private String encode(TrainingResult result) {
        try { return json.writeValueAsString(result); }
        catch (JsonProcessingException invalid) { throw new IllegalStateException("Cannot encode training result", invalid); }
    }
    private TrainingResult decode(String value) {
        if (value == null) return null;
        try { return json.readValue(value, TrainingResult.class); }
        catch (JsonProcessingException invalid) { throw new IllegalStateException("Invalid stored training result", invalid); }
    }
}
