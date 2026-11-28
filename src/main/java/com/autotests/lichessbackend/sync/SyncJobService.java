package com.autotests.lichessbackend.sync;

import com.autotests.lichessbackend.dto.LichessGameDto;
import com.autotests.lichessbackend.exception.NotFoundException;
import com.autotests.lichessbackend.service.PlayerGameImportService;
import com.autotests.lichessbackend.service.UserProfileService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class SyncJobService {
    public record Claim(UUID id, UUID token, String username) {}

    private static final String ACTIVE = "status IN ('PENDING','RUNNING','RETRY_WAIT')";
    private static final RowMapper<SyncJob> MAPPER = (rs, row) -> new SyncJob(rs.getObject("id", UUID.class),
            rs.getLong("player_id"), rs.getString("username"), SyncJob.Status.valueOf(rs.getString("status")),
            rs.getInt("attempts"), rs.getInt("fetched_games"), rs.getInt("imported_games"), rs.getLong("total_stored_games"),
            rs.getString("last_error"), instant(rs, "next_attempt_at"), instant(rs, "created_at"),
            instant(rs, "started_at"), instant(rs, "finished_at"));

    private final JdbcTemplate jdbc;
    private final UserProfileService profiles;
    private final PlayerGameImportService importer;

    @Transactional
    public SyncJob enqueue(long ownerId, String requestedUsername) {
        profiles.lockUser(ownerId);
        var profile = profiles.get(ownerId);
        if (requestedUsername != null && !profile.username().equalsIgnoreCase(requestedUsername)) {
            throw new AccessDeniedException("Synchronization is restricted to your linked profile");
        }
        var existing = jdbc.query("SELECT * FROM sync_jobs WHERE owner_id = ? AND " + ACTIVE, MAPPER, ownerId);
        if (!existing.isEmpty()) return existing.getFirst();
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO sync_jobs(id, owner_id, player_id, username, status) VALUES (?, ?, ?, ?, 'PENDING')",
                id, ownerId, profile.playerId(), profile.username());
        return get(ownerId, id);
    }

    @Transactional(readOnly = true)
    public SyncJob get(long ownerId, UUID id) {
        return jdbc.query("SELECT * FROM sync_jobs WHERE id = ? AND owner_id = ?", MAPPER, id, ownerId).stream()
                .findFirst().orElseThrow(() -> new NotFoundException("Synchronization job not found"));
    }

    @Transactional(readOnly = true)
    public List<SyncJob> recent(long ownerId) {
        return jdbc.query("SELECT * FROM sync_jobs WHERE owner_id = ? ORDER BY created_at DESC, id DESC LIMIT 20", MAPPER, ownerId);
    }

    @Transactional
    public SyncJob cancel(long ownerId, UUID id) {
        get(ownerId, id);
        jdbc.update("""
                UPDATE sync_jobs SET status = 'CANCELLED', finished_at = CURRENT_TIMESTAMP, lease_token = NULL, lease_until = NULL
                WHERE id = ? AND owner_id = ? AND status IN ('PENDING','RUNNING','RETRY_WAIT')
                """, id, ownerId);
        return get(ownerId, id);
    }

    /** Short database transaction; no external calls hold the dispatch lock. */
    @Transactional
    public Optional<Claim> claim() {
        jdbc.queryForObject("SELECT id FROM sync_dispatch WHERE id = 1 FOR UPDATE", Integer.class);
        jdbc.update("""
                UPDATE sync_jobs SET status = CASE WHEN attempts >= 3 THEN 'FAILED' ELSE 'PENDING' END,
                  last_error = 'Previous worker stopped before completion', lease_token = NULL, lease_until = NULL,
                  next_attempt_at = CURRENT_TIMESTAMP,
                  finished_at = CASE WHEN attempts >= 3 THEN CURRENT_TIMESTAMP ELSE NULL END
                WHERE status = 'RUNNING' AND lease_until <= CURRENT_TIMESTAMP
                """);
        if (Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM sync_jobs WHERE status = 'RUNNING')
                  OR EXISTS(SELECT 1 FROM sync_dispatch WHERE next_request_at > CURRENT_TIMESTAMP)
                """, Boolean.class))) return Optional.empty();
        var pending = jdbc.query("""
                SELECT * FROM sync_jobs WHERE status IN ('PENDING','RETRY_WAIT') AND next_attempt_at <= CURRENT_TIMESTAMP
                ORDER BY next_attempt_at, created_at, id LIMIT 1 FOR UPDATE SKIP LOCKED
                """, MAPPER);
        if (pending.isEmpty()) return Optional.empty();
        var job = pending.getFirst();
        UUID token = UUID.randomUUID();
        jdbc.update("""
                UPDATE sync_jobs SET status = 'RUNNING', attempts = attempts + 1, started_at = CURRENT_TIMESTAMP,
                  finished_at = NULL, lease_token = ?, lease_until = CURRENT_TIMESTAMP + INTERVAL '120 seconds'
                WHERE id = ?
                """, token, job.id());
        return Optional.of(new Claim(job.id(), token, job.username()));
    }

    @Transactional(readOnly = true)
    public boolean isCurrent(Claim claim) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM sync_jobs WHERE id = ? AND lease_token = ? AND status = 'RUNNING'
                  AND lease_until > CURRENT_TIMESTAMP)
                """, Boolean.class, claim.id(), claim.token()));
    }

    /** Fence the worker and commit both the games and the successful state atomically. */
    @Transactional(timeout = 30)
    public boolean complete(Claim claim, List<LichessGameDto> games) {
        var current = jdbc.query("""
                SELECT * FROM sync_jobs WHERE id = ? AND lease_token = ? AND status = 'RUNNING'
                  AND lease_until > CURRENT_TIMESTAMP FOR UPDATE
                """, MAPPER, claim.id(), claim.token());
        if (current.isEmpty()) return false;
        var result = importer.storeGames(claim.username(), games);
        jdbc.update("""
                UPDATE sync_jobs SET status = 'SUCCEEDED', fetched_games = ?, imported_games = ?, total_stored_games = ?,
                  finished_at = CURRENT_TIMESTAMP, lease_token = NULL, lease_until = NULL, last_error = NULL
                WHERE id = ?
                """, games.size(), result.getImportedGames(), result.getTotalStoredGames(), claim.id());
        return true;
    }

    @Transactional
    public void fail(Claim claim, String safeMessage, Instant retryAt) {
        // Always lock dispatch before a job, matching claim() and avoiding cross-instance deadlocks.
        jdbc.queryForObject("SELECT id FROM sync_dispatch WHERE id = 1 FOR UPDATE", Integer.class);
        var rows = jdbc.query("SELECT * FROM sync_jobs WHERE id = ? AND lease_token = ? AND status = 'RUNNING' FOR UPDATE",
                MAPPER, claim.id(), claim.token());
        if (rows.isEmpty()) return;
        boolean retry = retryAt != null && rows.getFirst().attempts() < 3;
        if (retryAt != null) {
            jdbc.update("UPDATE sync_dispatch SET next_request_at = greatest(next_request_at, ?) WHERE id = 1",
                    retryAt.atOffset(ZoneOffset.UTC));
        }
        jdbc.update("""
                UPDATE sync_jobs SET status = ?, last_error = ?, next_attempt_at = coalesce(?, next_attempt_at),
                  finished_at = CASE WHEN ? THEN NULL ELSE CURRENT_TIMESTAMP END, lease_token = NULL, lease_until = NULL
                WHERE id = ?
                """, retry ? "RETRY_WAIT" : "FAILED", safeMessage,
                retryAt == null ? null : retryAt.atOffset(ZoneOffset.UTC), retry, claim.id());
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        var value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}
