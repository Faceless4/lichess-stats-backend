package com.autotests.lichessbackend.analysis;

import com.autotests.lichessbackend.analysis.engine.*;
import com.autotests.lichessbackend.exception.BadRequestException;
import com.autotests.lichessbackend.exception.ConflictException;
import com.autotests.lichessbackend.exception.NotFoundException;
import com.autotests.lichessbackend.repository.GameRepository;
import com.autotests.lichessbackend.repository.GameSourceRepository;
import com.autotests.lichessbackend.service.UserProfileService;
import com.autotests.lichessbackend.util.PlayerColor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.concurrent.CancellationException;

@Service
public class AnalysisJobService {
    public record Claim(UUID id, UUID token) {}
    public record Work(AnalysisJob job, AnalysisInput input, Set<Integer> completedPlies) {}
    public record MovePage(List<MoveAssessment> content, long totalElements, int page, int size) {}

    private static final String WEAK = "quality IN ('INACCURACY','MISTAKE','BLUNDER','MISSED_MATE','ALLOWS_MATE')";
    private static final RowMapper<AnalysisJob> JOB = (rs, row) -> new AnalysisJob(rs.getObject("id", UUID.class),
            rs.getLong("game_id"), rs.getLong("source_id"), PlayerColor.valueOf(rs.getString("player_color")),
            AnalysisJob.Status.valueOf(rs.getString("status")), rs.getInt("attempts"), rs.getInt("total_moves"),
            rs.getInt("processed_moves"), rs.getInt("weak_moves"),
            new EngineLimits(rs.getInt("move_time_ms"), rs.getInt("threads"), rs.getInt("hash_mb")),
            rs.getString("binary_hash"), rs.getString("rule_version"), rs.getString("engine_name"), rs.getString("last_error"),
            instant(rs, "created_at"), instant(rs, "started_at"), instant(rs, "finished_at"));
    private static final RowMapper<MoveAssessment> MOVE = (rs, row) -> new MoveAssessment(rs.getInt("ply"), rs.getString("fen"),
            rs.getString("played_move"), evaluation(rs, "best", rs.getString("best_move")),
            evaluation(rs, "played", rs.getString("played_move")), rs.getObject("loss_cp", Integer.class),
            MoveQuality.valueOf(rs.getString("quality")));

    private final JdbcTemplate jdbc;
    private final UserProfileService profiles;
    private final GameRepository games;
    private final GameSourceRepository sources;
    private final StockfishEngineFactory engines;
    private final int timeoutSeconds;

    public AnalysisJobService(JdbcTemplate jdbc, UserProfileService profiles, GameRepository games,
            GameSourceRepository sources, StockfishEngineFactory engines,
            @Value("${analysis.job-timeout:15m}") Duration timeout) {
        this.jdbc = jdbc;
        this.profiles = profiles;
        this.games = games;
        this.sources = sources;
        this.engines = engines;
        timeoutSeconds = Math.toIntExact(timeout.toSeconds());
        if (timeoutSeconds < 30 || timeoutSeconds > 3600) throw new IllegalArgumentException("Invalid analysis task timeout");
    }

    @Transactional
    public AnalysisJob enqueue(long ownerId, long gameId) {
        profiles.lockUser(ownerId);
        var profile = profiles.get(ownerId);
        var game = games.findById(gameId).filter(found -> found.getPlayer().getId().equals(profile.playerId()))
                .orElseThrow(() -> new NotFoundException("Game not found in your profile"));
        var source = game.getSource();
        if (source == null || game.getPlayerColor() == null) throw new ConflictException("Synchronize this game again to obtain moves and player color");
        if (!source.isReplayable()) throw new ConflictException("Analysis currently supports standard chess only");
        var input = input(source.getInitialFen(), source.getUciMoves(), game.getPlayerColor());
        int total = input.totalPlayerMoves();
        if (total == 0) throw new ConflictException("This game has no moves by your player");
        var active = jdbc.query("SELECT * FROM analysis_jobs WHERE owner_id = ? AND game_id = ? AND status IN ('PENDING','RUNNING')",
                JOB, ownerId, gameId);
        if (!active.isEmpty()) return active.getFirst();
        String binaryHash = engines.binaryHash();
        var limits = engines.limits();
        String settingsHash = settingsHash(binaryHash, limits);
        var cached = jdbc.query("""
                SELECT * FROM analysis_jobs WHERE owner_id = ? AND game_id = ? AND source_id = ? AND settings_hash = ?
                  AND status = 'SUCCEEDED' ORDER BY created_at DESC, id DESC LIMIT 1
                """, JOB, ownerId, gameId, source.getId(), settingsHash);
        if (!cached.isEmpty()) return cached.getFirst();
        if (jdbc.queryForObject("SELECT count(*) FROM analysis_jobs WHERE owner_id = ? AND status IN ('PENDING','RUNNING')", Integer.class, ownerId) >= 5) {
            throw new ConflictException("At most five analysis jobs may be queued for your account");
        }
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO analysis_jobs(id, owner_id, game_id, source_id, player_color, binary_hash, settings_hash, rule_version,
                    move_time_ms, threads, hash_mb, timeout_seconds, status, total_moves)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'PENDING', ?)
                """, id, ownerId, gameId, source.getId(), game.getPlayerColor().name(), binaryHash, settingsHash,
                MoveQuality.RULE_VERSION, limits.moveTimeMs(), limits.threads(), limits.hashMb(), timeoutSeconds, total);
        return get(ownerId, id);
    }

    @Transactional(readOnly = true)
    public AnalysisJob get(long ownerId, UUID id) {
        return jdbc.query("SELECT * FROM analysis_jobs WHERE owner_id = ? AND id = ?", JOB, ownerId, id).stream()
                .findFirst().orElseThrow(() -> new NotFoundException("Analysis job not found"));
    }

    @Transactional(readOnly = true)
    public List<AnalysisJob> recent(long ownerId) {
        return jdbc.query("SELECT * FROM analysis_jobs WHERE owner_id = ? ORDER BY created_at DESC, id DESC LIMIT 20", JOB, ownerId);
    }

    @Transactional(readOnly = true)
    public List<Integer> weakPlies(long ownerId, UUID id) {
        get(ownerId, id);
        return jdbc.query("SELECT ply FROM analysis_moves WHERE job_id = ? AND " + WEAK + " ORDER BY ply",
                (rs, row) -> rs.getInt("ply"), id);
    }

    @Transactional(readOnly = true)
    public MoveAssessment move(long ownerId, UUID id, int ply) {
        get(ownerId, id);
        return jdbc.query("SELECT * FROM analysis_moves WHERE job_id = ? AND ply = ?", MOVE, id, ply).stream()
                .findFirst().orElseThrow(() -> new NotFoundException("Analyzed move not found"));
    }

    @Transactional
    public AnalysisJob cancel(long ownerId, UUID id) {
        get(ownerId, id);
        jdbc.update("""
                UPDATE analysis_jobs SET status = 'CANCELLED', finished_at = clock_timestamp(), lease_token = NULL,
                  lease_until = NULL, attempt_deadline = NULL WHERE id = ? AND owner_id = ? AND status IN ('PENDING','RUNNING')
                """, id, ownerId);
        return get(ownerId, id);
    }

    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public MovePage moves(long ownerId, UUID id, boolean weakOnly, int page, int size) {
        get(ownerId, id);
        if (page < 0 || page > 1_000_000 || size < 1 || size > 200) throw new BadRequestException("Invalid analysis page range");
        String where = "job_id = ?" + (weakOnly ? " AND " + WEAK : "");
        long total = jdbc.queryForObject("SELECT count(*) FROM analysis_moves WHERE " + where, Long.class, id);
        var content = jdbc.query("SELECT * FROM analysis_moves WHERE " + where + " ORDER BY ply LIMIT ? OFFSET ?",
                MOVE, id, size, (long) page * size);
        return new MovePage(content, total, page, size);
    }

    @Transactional
    public Optional<Claim> claim() {
        if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM stockfish_slots WHERE lease_until > clock_timestamp())", Boolean.class))) {
            return Optional.empty();
        }
        if (jdbc.query("SELECT id FROM analysis_dispatch WHERE id = 1 FOR UPDATE SKIP LOCKED", (rs, row) -> rs.getInt(1)).isEmpty()) {
            return Optional.empty();
        }
        jdbc.update("""
                UPDATE analysis_jobs SET status = CASE WHEN attempts >= 3 THEN 'FAILED' ELSE 'PENDING' END,
                  last_error = 'Previous worker stopped; resuming saved positions', lease_token = NULL, lease_until = NULL,
                  attempt_deadline = NULL, finished_at = CASE WHEN attempts >= 3 THEN clock_timestamp() ELSE NULL END
                WHERE status = 'RUNNING' AND lease_until <= clock_timestamp()
                """);
        if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM analysis_jobs WHERE status = 'RUNNING')", Boolean.class))) {
            return Optional.empty();
        }
        var pending = jdbc.query("SELECT * FROM analysis_jobs WHERE status = 'PENDING' ORDER BY created_at, id LIMIT 1 FOR UPDATE SKIP LOCKED", JOB);
        if (pending.isEmpty()) return Optional.empty();
        UUID token = UUID.randomUUID();
        var job = pending.getFirst();
        jdbc.update("""
                UPDATE analysis_jobs SET status = 'RUNNING', attempts = attempts + 1, started_at = clock_timestamp(),
                  finished_at = NULL, lease_token = ?, lease_until = clock_timestamp() + INTERVAL '30 seconds',
                  attempt_deadline = clock_timestamp() + timeout_seconds * INTERVAL '1 second' WHERE id = ?
                """, token, job.id());
        return Optional.of(new Claim(job.id(), token));
    }

    @Transactional(readOnly = true)
    public Work work(Claim claim) {
        var job = current(claim, false).orElseThrow(CancellationException::new);
        var source = sources.findById(job.sourceId()).orElseThrow(() -> new NotFoundException("Analysis source no longer exists"));
        var completed = new HashSet<>(jdbc.query("SELECT ply FROM analysis_moves WHERE job_id = ?", (rs, row) -> rs.getInt(1), job.id()));
        return new Work(job, input(source.getInitialFen(), source.getUciMoves(), job.playerColor()), Set.copyOf(completed));
    }

    @Transactional
    public boolean renew(Claim claim) {
        return jdbc.update("""
                UPDATE analysis_jobs SET lease_until = least(clock_timestamp() + INTERVAL '30 seconds', attempt_deadline)
                WHERE id = ? AND lease_token = ? AND status = 'RUNNING' AND lease_until > clock_timestamp()
                  AND attempt_deadline > clock_timestamp()
                """, claim.id(), claim.token()) == 1;
    }

    @Transactional
    public boolean engineStarted(Claim claim, String name) {
        return jdbc.update("""
                UPDATE analysis_jobs SET engine_name = ? WHERE id = ? AND lease_token = ? AND status = 'RUNNING'
                  AND lease_until > clock_timestamp() AND attempt_deadline > clock_timestamp()
                """, name, claim.id(), claim.token()) == 1;
    }

    @Transactional
    public boolean save(Claim claim, MoveAssessment move) {
        var job = current(claim, true);
        if (job.isEmpty()) return false;
        var source = sources.findById(job.get().sourceId()).orElseThrow(() -> new NotFoundException("Analysis source no longer exists"));
        var moves = List.of(source.getUciMoves().split(" "));
        int expectedParity = new EnginePosition(source.getInitialFen(), List.of()).board().getSideToMove().name()
                .equals(job.get().playerColor().name()) ? 1 : 0;
        if (move.ply() < 1 || move.ply() > moves.size() || move.ply() % 2 != expectedParity ||
                !moves.get(move.ply() - 1).equals(move.playedMove())) {
            throw new IllegalArgumentException("Assessment does not match this player's source move");
        }
        jdbc.update("""
                INSERT INTO analysis_moves(job_id, ply, fen, played_move, best_move, best_score_type, best_score,
                  played_score_type, played_score, best_depth, played_depth, best_pv, played_pv, loss_cp, quality)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT (job_id, ply) DO NOTHING
                """, claim.id(), move.ply(), move.fen(), move.playedMove(), move.best().bestMove(), move.best().score().type().name(),
                move.best().score().value(), move.played().score().type().name(), move.played().score().value(),
                move.best().depth(), move.played().depth(), String.join(" ", move.best().pv()), String.join(" ", move.played().pv()),
                move.lossCp(), move.quality().name());
        jdbc.update("""
                UPDATE analysis_jobs SET processed_moves = (SELECT count(*) FROM analysis_moves WHERE job_id = ?),
                  weak_moves = (SELECT count(*) FROM analysis_moves WHERE job_id = ? AND
                    quality IN ('INACCURACY','MISTAKE','BLUNDER','MISSED_MATE','ALLOWS_MATE')) WHERE id = ?
                """, claim.id(), claim.id(), claim.id());
        return true;
    }

    @Transactional
    public boolean complete(Claim claim) {
        var job = current(claim, true);
        if (job.isEmpty()) return false;
        if (job.get().processedMoves() != job.get().totalMoves()) throw new IllegalStateException("Analysis did not cover all player moves");
        terminal(claim, "SUCCEEDED", null);
        return true;
    }

    @Transactional
    public void fail(Claim claim, String message) {
        if (current(claim, true).isEmpty()) return;
        terminal(claim, "FAILED", message.length() > 255 ? message.substring(0, 255) : message);
    }

    @Transactional
    public void deferForTraining(Claim claim) {
        jdbc.update("""
                UPDATE analysis_jobs SET status = 'PENDING', attempts = attempts - 1,
                  lease_token = NULL, lease_until = NULL, attempt_deadline = NULL
                WHERE id = ? AND lease_token = ? AND status = 'RUNNING'
                """, claim.id(), claim.token());
    }

    @Transactional
    public void expireDeadline(Claim claim) {
        jdbc.update("""
                UPDATE analysis_jobs SET status = 'FAILED', last_error = 'Analysis exceeded its configured task time limit',
                  finished_at = clock_timestamp(), lease_token = NULL, lease_until = NULL, attempt_deadline = NULL
                WHERE id = ? AND lease_token = ? AND status = 'RUNNING' AND attempt_deadline <= clock_timestamp()
                """, claim.id(), claim.token());
    }

    private void terminal(Claim claim, String status, String message) {
        jdbc.update("""
                UPDATE analysis_jobs SET status = ?, last_error = ?, finished_at = clock_timestamp(),
                  lease_token = NULL, lease_until = NULL, attempt_deadline = NULL
                WHERE id = ? AND lease_token = ? AND status = 'RUNNING'
                """, status, message, claim.id(), claim.token());
    }

    private Optional<AnalysisJob> current(Claim claim, boolean lock) {
        var job = jdbc.query("""
                SELECT * FROM analysis_jobs WHERE id = ? AND lease_token = ? AND status = 'RUNNING'
                  AND lease_until > clock_timestamp() AND attempt_deadline > clock_timestamp()
                """ + (lock ? " FOR UPDATE" : ""), JOB, claim.id(), claim.token()).stream().findFirst();
        // A lock wait can cross the deadline; check the clock again after acquiring it.
        return lock && job.isPresent() ? current(claim, false) : job;
    }

    private static AnalysisInput input(String fen, String uci, PlayerColor color) {
        return new AnalysisInput(fen, uci.isBlank() ? List.of() : List.of(uci.split(" ")), color);
    }

    private String settingsHash(String binaryHash, EngineLimits limits) {
        try {
            String settings = binaryHash + ":" + limits.moveTimeMs() + ":" + limits.threads() + ":" + limits.hashMb() + ":" + MoveQuality.RULE_VERSION;
            return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(settings.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    private static EngineEvaluation evaluation(ResultSet rs, String prefix, String move) throws SQLException {
        return new EngineEvaluation(move, new EngineScore(EngineScore.Type.valueOf(rs.getString(prefix + "_score_type")),
                rs.getInt(prefix + "_score")), rs.getInt(prefix + "_depth"), List.of(rs.getString(prefix + "_pv").split(" ")));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        var value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}
