package com.autotests.lichessbackend.sync;

import com.autotests.lichessbackend.dto.LichessGameDto;
import com.autotests.lichessbackend.entity.User;
import com.autotests.lichessbackend.exception.ConflictException;
import com.autotests.lichessbackend.exception.NotFoundException;
import com.autotests.lichessbackend.repository.GameRepository;
import com.autotests.lichessbackend.repository.PlayerRepository;
import com.autotests.lichessbackend.repository.UserRepository;
import com.autotests.lichessbackend.service.UserProfileService;
import com.autotests.lichessbackend.support.PostgresIntegrationSupport;
import com.autotests.lichessbackend.util.GameResult;
import com.autotests.lichessbackend.util.Role;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
class SyncJobIntegrationTest extends PostgresIntegrationSupport {
    @Autowired SyncJobService jobs;
    @Autowired UserProfileService profiles;
    @Autowired UserRepository users;
    @Autowired PlayerRepository players;
    @Autowired GameRepository games;
    @Autowired JdbcTemplate jdbc;

    private long owner() {
        var user = new User();
        user.setUsername("job-test-" + UUID.randomUUID());
        user.setPassword("hash");
        user.setRole(Role.USER);
        long id = users.save(user).getId();
        profiles.link(id, "job-player-" + id);
        return id;
    }

    private List<LichessGameDto> fetched(String id) {
        return List.of(new LichessGameDto(id, "opponent", GameResult.DRAW, null, "blitz", true, Instant.now()));
    }

    @AfterEach
    void releaseTestJobs() {
        jdbc.update("""
                UPDATE sync_jobs SET status = 'CANCELLED', lease_token = NULL, lease_until = NULL
                WHERE owner_id IN (SELECT id FROM _user WHERE username LIKE 'job-test-%')
                  AND status IN ('PENDING','RUNNING','RETRY_WAIT')
                """);
        jdbc.update("UPDATE sync_dispatch SET next_request_at = CURRENT_TIMESTAMP WHERE id = 1");
    }

    @Test
    void concurrentSubmissionsCoalesceInPostgresAndClaimOnlyOnce() throws Exception {
        long owner = owner();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var submissions = java.util.stream.IntStream.range(0, 8)
                    .mapToObj(i -> executor.submit(() -> jobs.enqueue(owner, null))).toList();
            UUID first = submissions.getFirst().get(5, TimeUnit.SECONDS).id();
            for (var submission : submissions) assertEquals(first, submission.get(5, TimeUnit.SECONDS).id());
            var claims = List.of(executor.submit(jobs::claim), executor.submit(jobs::claim));
            int claimed = 0;
            for (var attempt : claims) if (attempt.get(5, TimeUnit.SECONDS).isPresent()) claimed++;
            assertEquals(1, claimed);
        }
        assertThrows(ConflictException.class, () -> profiles.link(owner, "another-profile"));
    }

    @Test
    void jobHistoryAndCancellationAreOwnerScoped() {
        long first = owner();
        long second = owner();
        var job = jobs.enqueue(first, null);
        assertThrows(NotFoundException.class, () -> jobs.get(second, job.id()));
        assertThrows(NotFoundException.class, () -> jobs.cancel(second, job.id()));
        assertTrue(jobs.recent(second).isEmpty());
        assertEquals(SyncJob.Status.CANCELLED, jobs.cancel(first, job.id()).status());
        assertTrue(jobs.claim().isEmpty());
        assertNotEquals(job.id(), jobs.enqueue(first, null).id());
    }

    @Test
    void cancellationFencesWorkerBeforeAnyGameIsImported() {
        long owner = owner();
        var job = jobs.enqueue(owner, null);
        var claim = jobs.claim().orElseThrow();
        jobs.cancel(owner, job.id());
        assertFalse(jobs.complete(claim, fetched("cancelled-game")));
        assertFalse(games.existsByLichessGameId("cancelled-game"));
        assertEquals(SyncJob.Status.CANCELLED, jobs.get(owner, job.id()).status());
    }

    @Test
    void expiredLeaseCanBeRecoveredAndOldWorkerCannotCompleteOrFailIt() {
        long owner = owner();
        var job = jobs.enqueue(owner, null);
        var stale = jobs.claim().orElseThrow();
        jdbc.update("UPDATE sync_jobs SET lease_until = CURRENT_TIMESTAMP - INTERVAL '1 second' WHERE id = ?", job.id());
        var recovered = jobs.claim().orElseThrow();
        assertNotEquals(stale.token(), recovered.token());
        assertFalse(jobs.complete(stale, fetched("stale-game")));
        jobs.fail(stale, "stale failure", null);
        assertTrue(jobs.isCurrent(recovered));
        assertTrue(jobs.complete(recovered, fetched("recovered-game")));
        var finished = jobs.get(owner, job.id());
        assertEquals(SyncJob.Status.SUCCEEDED, finished.status());
        assertEquals(2, finished.attempts());
        assertEquals(1, finished.importedGames());
        assertFalse(games.existsByLichessGameId("stale-game"));
        assertTrue(games.existsByLichessGameId("recovered-game"));
    }

    @Test
    void failuresRollBackTheWholeImportAndJobCannotReportSuccess() {
        long owner = owner();
        var job = jobs.enqueue(owner, null);
        var claim = jobs.claim().orElseThrow();
        var invalid = new LichessGameDto("rollback-bad", "opponent", null, null, "blitz", true, Instant.now());
        var batch = new java.util.ArrayList<>(fetched("rollback-valid"));
        batch.add(invalid);
        assertThrows(RuntimeException.class, () -> jobs.complete(claim, batch));
        assertFalse(games.existsByLichessGameId("rollback-valid"));
        assertEquals(SyncJob.Status.RUNNING, jobs.get(owner, job.id()).status());
        jobs.fail(claim, "Import failed", null);
        assertEquals(SyncJob.Status.FAILED, jobs.get(owner, job.id()).status());
    }

    @Test
    void rateLimitCooldownAndRetryCountSurviveWorkerReplacement() {
        long owner = owner();
        var job = jobs.enqueue(owner, null);
        for (int attempt = 1; attempt <= 3; attempt++) {
            var claim = jobs.claim().orElseThrow();
            jobs.fail(claim, "Upstream unavailable", Instant.now().plusSeconds(60));
            assertTrue(jobs.claim().isEmpty());
            assertEquals(attempt == 3 ? SyncJob.Status.FAILED : SyncJob.Status.RETRY_WAIT, jobs.get(owner, job.id()).status());
            jdbc.update("UPDATE sync_dispatch SET next_request_at = CURRENT_TIMESTAMP WHERE id = 1");
            jdbc.update("UPDATE sync_jobs SET next_attempt_at = CURRENT_TIMESTAMP WHERE id = ?", job.id());
        }
        assertEquals(3, jobs.get(owner, job.id()).attempts());
        assertTrue(jobs.claim().isEmpty());
    }
}
