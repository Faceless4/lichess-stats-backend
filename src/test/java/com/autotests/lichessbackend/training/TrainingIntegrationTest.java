package com.autotests.lichessbackend.training;

import com.autotests.lichessbackend.analysis.*;
import com.autotests.lichessbackend.analysis.engine.*;
import com.autotests.lichessbackend.coach.*;
import com.autotests.lichessbackend.dto.LichessGameDto;
import com.autotests.lichessbackend.entity.User;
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
import org.springframework.http.MediaType;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TrainingIntegrationTest extends PostgresIntegrationSupport {
    @Autowired TrainingStore store;
    @Autowired TrainingService service;
    @Autowired AnalysisJobService analyses;
    @Autowired EngineAdmission admission;
    @Autowired UserRepository users;
    @Autowired UserProfileService profiles;
    @Autowired PlayerGameImportService importer;
    @Autowired GameRepository games;
    @Autowired PlayerRepository players;
    @Autowired JwtService jwt;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @MockitoBean StockfishEngineFactory engines;
    @MockitoBean CoachGateway gateway;
    @Autowired CoachService coach;
    record Fixture(long owner, UUID analysis) {}

    @BeforeEach
    void configure() {
        when(engines.binaryHash()).thenReturn("c".repeat(64));
        when(engines.limits()).thenReturn(new EngineLimits(1000, 1, 128));
    }

    Fixture fixture() {
        return fixture("e4 e5 Nf3 Nc6", false);
    }

    Fixture fixture(String moves, boolean allWeak) {
        var user = new User();
        user.setUsername("training-test-" + UUID.randomUUID()); user.setPassword("hash"); user.setRole(Role.USER);
        long owner = users.save(user).getId();
        String name = "train-" + owner;
        profiles.link(owner, name);
        String gameId = "training-game-" + UUID.randomUUID();
        var payload = new LichessGamePayload(gameId, true, "standard", "blitz", 1704067200000L, LichessGamePayload.Status.DRAW,
                new LichessGamePayload.Players(new LichessGamePayload.Side(new LichessGamePayload.User(name), null),
                new LichessGamePayload.Side(new LichessGamePayload.User("opponent"), null)), null, null, moves, null, null);
        var source = new ChessReplay().source(payload);
        importer.storeGames(name, List.of(new LichessGameDto(gameId, "opponent", GameResult.DRAW, null, "blitz", true,
                source.playedAt(), source, PlayerColor.WHITE)));
        var game = games.findByPlayerAndLichessGameIdIn(players.findByUsernameIgnoreCase(name).orElseThrow(), List.of(gameId)).getFirst();
        var job = analyses.enqueue(owner, game.getId());
        var claim = analyses.claim().orElseThrow();
        analyses.engineStarted(claim, "Stockfish fixture");
        var history = List.of(source.uciMoves().split(" "));
        for (int ply = 1; ply <= history.size(); ply += 2) {
            String actual = history.get(ply - 1);
            var position = new EnginePosition(ChessReplay.START_FEN, history.subList(0, ply - 1));
            boolean weak = allWeak || ply == 3;
            String bestMove = !weak ? actual : ply == 3 ? "d2d4" : position.board().legalMoves().stream()
                    .map(Object::toString).filter(move -> !move.equals(actual)).findFirst().orElseThrow();
            var best = eval(bestMove, 20);
            var played = eval(actual, weak ? -100 : 20);
            analyses.save(claim, new MoveAssessment(ply, position.board().getFen(),
                    actual, best, played, MoveQuality.centipawnLoss(best.score(), played.score()), MoveQuality.classify(actual, best, played)));
        }
        analyses.complete(claim);
        return new Fixture(owner, job.id());
    }

    private EngineEvaluation eval(String move, int cp) {
        return new EngineEvaluation(move, new EngineScore(EngineScore.Type.CP, cp), 15, List.of(move));
    }

    @AfterEach
    void release() {
        jdbc.update("""
                UPDATE coach_explanations SET status = 'FAILED', token = NULL, lease_until = NULL
                WHERE owner_id IN (SELECT id FROM _user WHERE username LIKE 'training-test-%') AND status IN ('PENDING','RUNNING')
                """);
        jdbc.update("DELETE FROM coach_daily_usage");
        jdbc.update("UPDATE stockfish_slots SET holder = NULL, lease_until = NULL WHERE id = 1");
        jdbc.update("""
                UPDATE training_attempts SET status = 'FAILED', token = NULL, lease_until = NULL
                WHERE owner_id IN (SELECT id FROM _user WHERE username LIKE 'training-test-%') AND status = 'CHECKING'
                """);
    }

    private TrainingStore.Attempt accepted(Fixture fixture, UUID exercise) {
        var engine = mock(ChessEngine.class);
        when(engine.name()).thenReturn("Stockfish fixture");
        when(engine.evaluate(any(), isNull())).thenReturn(eval("d2d4", 20));
        doReturn(eval("b1c3", 10)).when(engine).evaluate(any(), eq("b1c3"));
        when(engines.open(anyString(), any())).thenReturn(engine);
        return service.submit(fixture.owner, exercise, UUID.randomUUID(), "b1c3");
    }

    private CoachGateway.Generated explanation() {
        return new CoachGateway.Generated(new CoachText("Развитие фигур", "Этот ход развивает коня и сохраняет хорошую оценку позиции. Исходный ход был заметно слабее.",
                "Перед ходом сравнивайте активность своих фигур."), "fixture-model", 123L, 45L);
    }

    @Test
    void explanationsRunAfterAnAttemptAreCachedAndOwnerScoped() throws Exception {
        var fixture = fixture(); var other = fixture();
        var exercise = store.start(fixture.owner, fixture.analysis, 3);
        var attempt = accepted(fixture, exercise.id());
        var requested = coach.request(fixture.owner, attempt.id());
        assertEquals("PENDING", requested.status());
        assertEquals(requested.id(), coach.request(fixture.owner, attempt.id()).id());
        when(gateway.explain(anyString())).thenReturn(explanation());
        var worker = new CoachWorker(coach, gateway);
        try {
            worker.tick();
            long deadline = System.nanoTime() + java.time.Duration.ofSeconds(5).toNanos();
            while (!coach.get(fixture.owner, requested.id()).status().equals("SUCCEEDED") && System.nanoTime() < deadline) Thread.sleep(10);
        } finally { worker.stop(); }
        var complete = coach.get(fixture.owner, requested.id());
        assertEquals("SUCCEEDED", complete.status());
        assertEquals(explanation().text(), complete.text());
        assertEquals(1, complete.launches());
        assertEquals(123L, complete.inputTokens());
        assertEquals(requested.id(), coach.request(fixture.owner, attempt.id()).id());
        String otherToken = "Bearer " + jwt.generateToken(users.findById(other.owner).orElseThrow());
        mvc.perform(get("/api/me/training/explanations/{id}", requested.id()).header("Authorization", otherToken)).andExpect(status().isNotFound());
        mvc.perform(post("/api/me/training/attempts/{id}/explanation", attempt.id()).header("Authorization", otherToken)).andExpect(status().isNotFound());
        verify(gateway, times(1)).explain(anyString());
    }

    @Test
    void equivalentRepeatedAttemptsReuseTheExplanationWithoutAnotherLaunch() {
        var fixture = fixture(); var exercise = store.start(fixture.owner, fixture.analysis, 3);
        var first = accepted(fixture, exercise.id());
        var explanation = coach.request(fixture.owner, first.id());
        var claim = coach.claim().orElseThrow();
        coach.complete(claim, explanation());
        var second = accepted(fixture, exercise.id());
        var reused = coach.request(fixture.owner, second.id());
        assertEquals("SUCCEEDED", reused.status());
        assertEquals(0, reused.launches());
        assertEquals(coach.get(fixture.owner, explanation.id()).text(), reused.text());
        assertEquals(1, jdbc.queryForObject("SELECT sum(launches) FROM coach_daily_usage", Integer.class));
        assertTrue(coach.claim().isEmpty());
    }

    @Test
    void dailyLimitBlocksTheProcessAndRetriesAreExplicitAndBounded() {
        var fixture = fixture(); var exercise = store.start(fixture.owner, fixture.analysis, 3);
        var attempt = accepted(fixture, exercise.id());
        var explanation = coach.request(fixture.owner, attempt.id());
        jdbc.update("INSERT INTO coach_daily_usage(day, launches) VALUES ((clock_timestamp() AT TIME ZONE 'UTC')::date, 10)");
        assertTrue(coach.claim().isEmpty());
        assertEquals("FAILED", coach.get(fixture.owner, explanation.id()).status());
        assertEquals(0, coach.get(fixture.owner, explanation.id()).launches());
        verifyNoInteractions(gateway);
        jdbc.update("UPDATE coach_daily_usage SET launches = 0");
        for (int attemptNumber = 0; attemptNumber < 3; attemptNumber++) {
            coach.retry(fixture.owner, explanation.id());
            var claim = coach.claim().orElseThrow();
            coach.fail(claim, "Test interruption");
        }
        assertThrows(com.autotests.lichessbackend.exception.ConflictException.class, () -> coach.retry(fixture.owner, explanation.id()));
        assertEquals(3, jdbc.queryForObject("SELECT sum(launches) FROM coach_daily_usage", Integer.class));
    }

    @Test
    void expiredExplanationCannotOverwriteANewerGenerationAndNoAutomaticRetrySpendsUsage() {
        var fixture = fixture(); var exercise = store.start(fixture.owner, fixture.analysis, 3);
        var attempt = accepted(fixture, exercise.id());
        var explanation = coach.request(fixture.owner, attempt.id());
        var stale = coach.claim().orElseThrow();
        jdbc.update("UPDATE coach_explanations SET lease_until = clock_timestamp() - INTERVAL '1 second' WHERE id = ?", explanation.id());
        assertTrue(coach.claim().isEmpty());
        assertEquals("FAILED", coach.get(fixture.owner, explanation.id()).status());
        coach.retry(fixture.owner, explanation.id());
        var current = coach.claim().orElseThrow();
        coach.complete(stale, explanation());
        assertEquals("RUNNING", coach.get(fixture.owner, explanation.id()).status());
        coach.complete(current, explanation());
        assertEquals("SUCCEEDED", coach.get(fixture.owner, explanation.id()).status());
        assertEquals(2, coach.get(fixture.owner, explanation.id()).launches());
    }

    @Test
    void nextPositionCyclesAllSixWeakMovesWithoutSolvingOrLaunchingAnalysis() throws Exception {
        var fixture = fixture("e4 e5 Nf3 Nc6 Bc4 Bc5 d3 d6 Nc3 Nf6 O-O O-O", true);
        String token = "Bearer " + jwt.generateToken(users.findById(fixture.owner).orElseThrow());
        var current = store.start(fixture.owner, fixture.analysis, null);
        UUID first = current.id();
        var visited = new HashSet<UUID>();
        var positions = new HashSet<String>();
        for (int number = 1; number <= 6; number++) {
            assertEquals(number * 2 - 1, current.ply());
            assertTrue(visited.add(current.id()), "Next must not reopen a position before completing the cycle");
            assertTrue(positions.add(current.fen()));
            mvc.perform(get("/api/me/training/exercises/{id}", current.id()).header("Authorization", token))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.positionNumber").value(number))
                    .andExpect(jsonPath("$.totalPositions").value(6)).andExpect(jsonPath("$.solved").value(false))
                    .andExpect(jsonPath("$.attempts").value(0)).andExpect(jsonPath("$.best").doesNotExist());
            var response = mvc.perform(post("/api/me/training/exercises/{id}/next", current.id()).header("Authorization", token))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            current = json.readValue(response, TrainingStore.Exercise.class);
        }
        assertEquals(first, current.id());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM training_attempts WHERE owner_id = ?", Integer.class, fixture.owner));
        verify(engines, never()).open(anyString(), any());
        verifyNoInteractions(gateway);
    }

    @Test
    void nextIncludesSolvedPositionsAndPreservesProgressAfterReload() {
        var fixture = fixture("e4 e5 Nf3 Nc6 Bc4 Bc5 d3 d6 Nc3 Nf6 O-O O-O", true);
        var solved = store.start(fixture.owner, fixture.analysis, 3);
        var accepted = accepted(fixture, solved.id());
        var firstUnsolved = store.start(fixture.owner, fixture.analysis, null);
        assertEquals(1, firstUnsolved.ply());

        var next = store.next(fixture.owner, firstUnsolved.id());
        assertEquals(solved.id(), next.id());
        assertTrue(next.solved());
        assertEquals(1, next.attempts());
        assertEquals(accepted.id(), next.latestAttemptId());
        assertEquals(next, store.exercise(fixture.owner, next.id()));
        assertEquals(2, next.positionNumber());
        assertEquals(6, next.totalPositions());
        assertEquals(fixture.analysis, next.analysisJobId());
        assertEquals(5, store.next(fixture.owner, next.id()).ply());
        assertEquals(firstUnsolved.id(), store.start(fixture.owner, fixture.analysis, null).id());
    }

    @Test
    void singleWeakPositionReportsItsCountAndExplainsWhyThereIsNoNext() throws Exception {
        var fixture = fixture();
        var exercise = store.start(fixture.owner, fixture.analysis, null);
        assertEquals(1, exercise.positionNumber());
        assertEquals(1, exercise.totalPositions());
        String token = "Bearer " + jwt.generateToken(users.findById(fixture.owner).orElseThrow());
        mvc.perform(post("/api/me/training/exercises/{id}/next", exercise.id()).header("Authorization", token))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("В этой партии только одна слабая позиция."));
    }

    @Test
    void exerciseHidesTheAnswerAndAnotherUserCannotReadOrSubmitIt() throws Exception {
        var first = fixture(); var second = fixture();
        var exercise = store.start(first.owner, first.analysis, 3);
        String firstToken = "Bearer " + jwt.generateToken(users.findById(first.owner).orElseThrow());
        String secondToken = "Bearer " + jwt.generateToken(users.findById(second.owner).orElseThrow());
        mvc.perform(get("/api/me/training/exercises/{id}", exercise.id()).header("Authorization", firstToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.best").doesNotExist())
                .andExpect(jsonPath("$.original").doesNotExist()).andExpect(jsonPath("$.legalMoves").isArray());
        mvc.perform(get("/api/me/training/exercises/{id}", exercise.id()).header("Authorization", secondToken)).andExpect(status().isNotFound());
        mvc.perform(post("/api/me/training/exercises/{id}/next", exercise.id()).header("Authorization", secondToken)).andExpect(status().isNotFound());
        mvc.perform(post("/api/me/training/exercises/{id}/attempts", exercise.id()).header("Authorization", secondToken)
                .contentType(MediaType.APPLICATION_JSON).content("{\"requestId\":\"" + UUID.randomUUID() + "\",\"move\":\"b1c3\"}"))
                .andExpect(status().isNotFound());
        assertFalse(exercise.solved());
        assertEquals(exercise.id(), store.start(first.owner, first.analysis, null).id());
    }

    @Test
    void acceptsAnEquivalentAlternativeAndStoresAnIdempotentAttempt() {
        var fixture = fixture();
        var exercise = store.start(fixture.owner, fixture.analysis, 3);
        var engine = mock(ChessEngine.class);
        when(engine.name()).thenReturn("Stockfish fixture");
        when(engine.evaluate(any(), isNull())).thenReturn(eval("d2d4", 20));
        doReturn(eval("b1c3", 10)).when(engine).evaluate(any(), eq("b1c3"));
        when(engines.open(anyString(), any())).thenReturn(engine);
        UUID id = UUID.randomUUID();
        var result = service.submit(fixture.owner, exercise.id(), id, "b1c3");
        assertEquals(TrainingResult.Verdict.ACCEPTED, result.result().verdict());
        assertEquals("Nc3", result.result().chosenSan());
        assertEquals(10, result.result().lossCp());
        assertEquals(result, service.submit(fixture.owner, exercise.id(), id, "b1c3"));
        assertTrue(store.exercise(fixture.owner, exercise.id()).solved());
        assertEquals(1, store.exercise(fixture.owner, exercise.id()).attempts());
        verify(engines, times(1)).open(anyString(), any());
        verify(engine).close();
    }

    @Test
    void rejectsIllegalMovesAndRetainsFailedChecksForRetry() {
        var fixture = fixture(); var exercise = store.start(fixture.owner, fixture.analysis, 3);
        assertThrows(com.autotests.lichessbackend.exception.BadRequestException.class,
                () -> service.submit(fixture.owner, exercise.id(), UUID.randomUUID(), "e1e8"));
        UUID id = UUID.randomUUID();
        when(engines.open(anyString(), any())).thenThrow(new EngineBusyException());
        assertThrows(EngineBusyException.class, () -> service.submit(fixture.owner, exercise.id(), id, "b1c3"));
        assertEquals("FAILED", store.attempt(fixture.owner, id).status());
        assertEquals(0, store.exercise(fixture.owner, exercise.id()).attempts());
        assertFalse(store.exercise(fixture.owner, exercise.id()).solved());
    }

    @Test
    void expiredChecksCannotBeCommittedAndEngineSlotIsFenced() {
        var fixture = fixture(); var exercise = store.start(fixture.owner, fixture.analysis, 3);
        UUID id = UUID.randomUUID();
        var reserved = store.reserve(fixture.owner, exercise.id(), id, "b1c3");
        jdbc.update("UPDATE training_attempts SET lease_until = clock_timestamp() - INTERVAL '1 second' WHERE id = ?", id);
        assertEquals("FAILED", store.attempt(fixture.owner, id).status());
        var first = admission.acquire();
        assertThrows(EngineBusyException.class, admission::acquire);
        jdbc.update("UPDATE stockfish_slots SET lease_until = clock_timestamp() - INTERVAL '1 second' WHERE id = 1");
        var second = admission.acquire();
        admission.release(first);
        assertThrows(EngineException.class, () -> admission.renew(first));
        admission.renew(second);
        admission.release(second);
        assertNotNull(reserved.token());
    }

    @Test
    void specialMovesHaveCorrectPreviewsAndShallowSearchesAreUncertain() {
        assertEquals("O-O", TrainingResult.line("r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1", List.of("e1g1")).getFirst().san());
        assertEquals("a8=Q+", TrainingResult.line("4k3/P7/8/8/8/8/8/4K3 w - - 0 1", List.of("a7a8q")).getFirst().san());
        assertTrue(TrainingResult.line("4k3/8/8/3pP3/8/8/8/4K3 w - d6 0 1", List.of("e5d6")).getFirst().fen().contains("3P4"));
        var shallow = new EngineEvaluation("b1c3", new EngineScore(EngineScore.Type.CP, 20), 2, List.of("b1c3"));
        assertEquals(TrainingResult.Verdict.UNCERTAIN, TrainingResult.verdict(eval("d2d4", 20), shallow));
    }
}
