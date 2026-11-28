package com.autotests.lichessbackend.analysis;

import com.autotests.lichessbackend.analysis.engine.*;
import com.autotests.lichessbackend.dto.LichessGameDto;
import com.autotests.lichessbackend.entity.User;
import com.autotests.lichessbackend.exception.ConflictException;
import com.autotests.lichessbackend.integration.lichess.LichessGamePayload;
import com.autotests.lichessbackend.repository.*;
import com.autotests.lichessbackend.service.*;
import com.autotests.lichessbackend.support.PostgresIntegrationSupport;
import com.autotests.lichessbackend.util.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AnalysisJobIntegrationTest extends PostgresIntegrationSupport {
    record Fixture(long owner, long game) {}
    @Autowired AnalysisJobService jobs;
    @Autowired UserProfileService profiles;
    @Autowired UserRepository users;
    @Autowired PlayerRepository players;
    @Autowired GameRepository games;
    @Autowired PlayerGameImportService importer;
    @Autowired JdbcTemplate jdbc;
    @Autowired JwtService jwt;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @MockitoBean StockfishEngineFactory engines;

    @BeforeEach
    void engineConfiguration() {
        when(engines.binaryHash()).thenReturn("b".repeat(64));
        when(engines.limits()).thenReturn(new EngineLimits(1000, 1, 128));
    }

    private long owner() {
        var user = new User();
        user.setUsername("analysis-test-" + UUID.randomUUID());
        user.setPassword("hash");
        user.setRole(Role.USER);
        long id = users.save(user).getId();
        profiles.link(id, "an-" + id);
        return id;
    }

    private Fixture fixture() { long owner = owner(); return new Fixture(owner, game(owner, true)); }

    private long game(long owner, boolean sourceAvailable) {
        String name = profiles.get(owner).username();
        String id = "analysis-source-" + UUID.randomUUID();
        var payload = new LichessGamePayload(id, true, "standard", "blitz", 1704067200000L,
                LichessGamePayload.Status.DRAW, new LichessGamePayload.Players(
                new LichessGamePayload.Side(new LichessGamePayload.User(name), null),
                new LichessGamePayload.Side(new LichessGamePayload.User("opponent"), null)),
                null, null, "e4 e5 Nf3 Nc6", null, null);
        var source = sourceAvailable ? new ChessReplay().source(payload) : null;
        importer.storeGames(name, List.of(new LichessGameDto(id, "opponent", GameResult.DRAW, null, "blitz", true,
                Instant.now(), source, sourceAvailable ? PlayerColor.WHITE : null)));
        return games.findByPlayerAndLichessGameIdIn(players.findByUsernameIgnoreCase(name).orElseThrow(), List.of(id)).getFirst().getId();
    }

    private String token(long owner) { return "Bearer " + jwt.generateToken(users.findById(owner).orElseThrow()); }

    private MoveAssessment result(int ply) {
        var history = ply == 1 ? List.<String>of() : List.of("e2e4", "e7e5");
        String actual = ply == 1 ? "e2e4" : "g1f3";
        var best = new EngineEvaluation(ply == 1 ? actual : "d2d4", new EngineScore(EngineScore.Type.CP, 20), 15,
                List.of(ply == 1 ? actual : "d2d4"));
        var played = new EngineEvaluation(actual, new EngineScore(EngineScore.Type.CP, ply == 1 ? 20 : -100), 15, List.of(actual));
        return new MoveAssessment(ply, new EnginePosition(ChessReplay.START_FEN, history).board().getFen(), actual,
                best, played, MoveQuality.centipawnLoss(best.score(), played.score()), MoveQuality.classify(actual, best, played));
    }

    @AfterEach
    void releaseJobs() {
        jdbc.update("""
                UPDATE analysis_jobs SET status = 'CANCELLED', lease_token = NULL, lease_until = NULL, attempt_deadline = NULL
                WHERE owner_id IN (SELECT id FROM _user WHERE username LIKE 'analysis-test-%') AND status IN ('PENDING','RUNNING')
                """);
    }

    @Test
    void httpAdmissionIsAsynchronousIdempotentAndOwnerScoped() throws Exception {
        var first = fixture();
        long second = owner();
        mvc.perform(post("/api/me/games/{id}/analysis", first.game)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/me/games/{id}/analysis", first.game).header("Authorization", token(second)))
                .andExpect(status().isNotFound());
        var response = mvc.perform(post("/api/me/games/{id}/analysis", first.game).header("Authorization", token(first.owner)))
                .andExpect(status().isAccepted()).andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.limits.moveTimeMs").value(1000)).andReturn();
        var id = UUID.fromString(json.readTree(response.getResponse().getContentAsString()).get("id").asText());
        mvc.perform(post("/api/me/games/{id}/analysis", first.game).header("Authorization", token(first.owner)))
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.id").value(id.toString()));
        for (String suffix : List.of("", "/moves")) {
            mvc.perform(get("/api/me/analysis-jobs/" + id + suffix).header("Authorization", token(second)))
                    .andExpect(status().isNotFound());
        }
        mvc.perform(delete("/api/me/analysis-jobs/{id}", id).header("Authorization", token(second))).andExpect(status().isNotFound());
        mvc.perform(get("/api/me/analysis-jobs/{id}/moves", id).param("size", "201").header("Authorization", token(first.owner)))
                .andExpect(status().isBadRequest());
        assertThrows(ConflictException.class, () -> profiles.link(first.owner, "switch-profile"));
        verify(engines, never()).open(anyString(), any());
    }

    @Test
    void savesProgressWeakPositionsAndReusesCompletedAnalysisWithTheSameSettings() throws Exception {
        var fixture = fixture();
        var job = jobs.enqueue(fixture.owner, fixture.game);
        var claim = jobs.claim().orElseThrow();
        assertTrue(jobs.engineStarted(claim, "Stockfish test"));
        assertTrue(jobs.save(claim, result(1)));
        assertTrue(jobs.save(claim, result(1)));
        assertEquals(1, jobs.get(fixture.owner, job.id()).processedMoves());
        assertTrue(jobs.save(claim, result(3)));
        assertTrue(jobs.complete(claim));
        var complete = jobs.get(fixture.owner, job.id());
        assertEquals(AnalysisJob.Status.SUCCEEDED, complete.status());
        assertEquals(2, complete.processedMoves());
        assertEquals(1, complete.weakMoves());
        assertEquals(1, jobs.moves(fixture.owner, job.id(), true, 0, 50).totalElements());
        var weak = jobs.moves(fixture.owner, job.id(), true, 0, 50).content().getFirst();
        assertEquals(3, weak.ply());
        assertEquals(120, weak.lossCp());
        assertEquals(MoveQuality.MISTAKE, weak.quality());
        assertEquals(job.id(), jobs.enqueue(fixture.owner, fixture.game).id());
        mvc.perform(post("/api/me/games/{id}/analysis", fixture.game).header("Authorization", token(fixture.owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(job.id().toString()));
        when(engines.limits()).thenReturn(new EngineLimits(250, 1, 64));
        assertNotEquals(job.id(), jobs.enqueue(fixture.owner, fixture.game).id());
    }

    @Test
    void resumesDurablePositionsAfterAnExpiredLeaseAndFencesThePreviousWorker() {
        var fixture = fixture();
        var job = jobs.enqueue(fixture.owner, fixture.game);
        var stale = jobs.claim().orElseThrow();
        jobs.save(stale, result(1));
        jdbc.update("UPDATE analysis_jobs SET lease_until = clock_timestamp() - INTERVAL '1 second' WHERE id = ?", job.id());
        assertFalse(jobs.renew(stale));
        jobs.expireDeadline(stale);
        jobs.fail(stale, "expired worker must not terminate a recoverable job");
        assertEquals(AnalysisJob.Status.RUNNING, jobs.get(fixture.owner, job.id()).status());
        var recovered = jobs.claim().orElseThrow();
        assertEquals(Set.of(1), jobs.work(recovered).completedPlies());
        assertFalse(jobs.save(stale, result(3)));
        jobs.fail(stale, "obsolete worker");
        assertTrue(jobs.renew(recovered));
        assertTrue(jobs.save(recovered, result(3)));
        assertTrue(jobs.complete(recovered));
        assertEquals(2, jobs.get(fixture.owner, job.id()).attempts());
        assertEquals(2, jobs.moves(fixture.owner, job.id(), false, 0, 50).totalElements());
    }

    @Test
    void expiresTheTaskDeadlineAndBoundsCrashRecoveryToThreeAttempts() {
        var fixture = fixture();
        var job = jobs.enqueue(fixture.owner, fixture.game);
        var claim = jobs.claim().orElseThrow();
        jdbc.update("UPDATE analysis_jobs SET attempt_deadline = clock_timestamp() - INTERVAL '1 second' WHERE id = ?", job.id());
        assertFalse(jobs.renew(claim));
        jobs.expireDeadline(claim);
        assertEquals(AnalysisJob.Status.FAILED, jobs.get(fixture.owner, job.id()).status());
        var retry = jobs.enqueue(fixture.owner, fixture.game);
        for (int attempt = 0; attempt < 3; attempt++) {
            assertTrue(jobs.claim().isPresent());
            jdbc.update("UPDATE analysis_jobs SET lease_until = clock_timestamp() - INTERVAL '1 second' WHERE id = ?", retry.id());
        }
        assertTrue(jobs.claim().isEmpty());
        assertEquals(AnalysisJob.Status.FAILED, jobs.get(fixture.owner, retry.id()).status());
        assertEquals(3, jobs.get(fixture.owner, retry.id()).attempts());
    }

    @Test
    void cancellationPreservesCheckpointsAndPreventsAnyFurtherResults() {
        var fixture = fixture();
        var job = jobs.enqueue(fixture.owner, fixture.game);
        var claim = jobs.claim().orElseThrow();
        jobs.save(claim, result(1));
        jobs.cancel(fixture.owner, job.id());
        assertFalse(jobs.save(claim, result(3)));
        assertFalse(jobs.complete(claim));
        assertFalse(jobs.renew(claim));
        assertEquals(AnalysisJob.Status.CANCELLED, jobs.get(fixture.owner, job.id()).status());
        assertEquals(1, jobs.moves(fixture.owner, job.id(), false, 0, 50).totalElements());
    }

    @Test
    void refusesIncompleteSuccessAndAssessmentsOfAnOpponentMove() {
        var fixture = fixture();
        jobs.enqueue(fixture.owner, fixture.game);
        var claim = jobs.claim().orElseThrow();
        assertThrows(IllegalStateException.class, () -> jobs.complete(claim));
        var valid = result(1);
        var invalid = new MoveAssessment(2, valid.fen(), "e7e5", valid.best(), valid.played(), 0, MoveQuality.BEST);
        assertThrows(IllegalArgumentException.class, () -> jobs.save(claim, invalid));
        assertTrue(jobs.work(claim).completedPlies().isEmpty());
    }

    @Test
    void onlyOneEngineCanBeClaimedAcrossConcurrentWorkersAndQueueIsBounded() throws Exception {
        long owner = owner();
        var ids = java.util.stream.IntStream.range(0, 6).mapToLong(i -> game(owner, true)).toArray();
        for (int i = 0; i < 5; i++) jobs.enqueue(owner, ids[i]);
        assertThrows(ConflictException.class, () -> jobs.enqueue(owner, ids[5]));
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var claims = java.util.stream.IntStream.range(0, 4).mapToObj(i -> executor.submit(jobs::claim)).toList();
            int accepted = 0;
            for (var candidate : claims) if (candidate.get(5, TimeUnit.SECONDS).isPresent()) accepted++;
            assertEquals(1, accepted);
        }
    }

    @Test
    void missingSourceAndMissingEngineReturnActionableErrors() throws Exception {
        long owner = owner();
        long legacy = game(owner, false);
        mvc.perform(post("/api/me/games/{id}/analysis", legacy).header("Authorization", token(owner)))
                .andExpect(status().isConflict());
        long sourced = game(owner, true);
        when(engines.binaryHash()).thenThrow(new EngineException("Stockfish is not installed"));
        mvc.perform(post("/api/me/games/{id}/analysis", sourced).header("Authorization", token(owner)))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.message").value("Stockfish is not installed"));
        assertTrue(jobs.recent(owner).isEmpty());
    }

    @Test
    void workerClosesItsEngineWhenTheOwnerCancels() throws Exception {
        var fixture = fixture();
        var job = jobs.enqueue(fixture.owner, fixture.game);
        var started = new CountDownLatch(1);
        var closed = new CountDownLatch(1);
        var engine = mock(ChessEngine.class);
        when(engine.name()).thenReturn("Stockfish blocking fixture");
        when(engine.evaluate(any(), any())).thenAnswer(call -> {
            started.countDown();
            try { new CountDownLatch(1).await(10, TimeUnit.SECONDS); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new EngineException("Interrupted", interrupted); }
            throw new EngineException("Unexpected fixture timeout");
        });
        doAnswer(call -> { closed.countDown(); return null; }).when(engine).close();
        when(engines.open(anyString(), any())).thenReturn(engine);
        var worker = new AnalysisWorker(jobs, engines, new GameAnalyzer());
        try {
            worker.tick();
            assertTrue(started.await(5, TimeUnit.SECONDS));
            jobs.cancel(fixture.owner, job.id());
            worker.tick();
            assertTrue(closed.await(5, TimeUnit.SECONDS));
            assertEquals(AnalysisJob.Status.CANCELLED, jobs.get(fixture.owner, job.id()).status());
            assertEquals(0, jobs.get(fixture.owner, job.id()).processedMoves());
        } finally { worker.stop(); }
    }
}
