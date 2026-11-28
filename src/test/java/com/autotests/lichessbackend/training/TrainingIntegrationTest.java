package com.autotests.lichessbackend.training;

import com.autotests.lichessbackend.analysis.*;
import com.autotests.lichessbackend.analysis.engine.*;
import com.autotests.lichessbackend.dto.LichessGameDto;
import com.autotests.lichessbackend.entity.User;
import com.autotests.lichessbackend.integration.lichess.LichessGamePayload;
import com.autotests.lichessbackend.repository.*;
import com.autotests.lichessbackend.service.*;
import com.autotests.lichessbackend.support.PostgresIntegrationSupport;
import com.autotests.lichessbackend.util.*;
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
    @MockitoBean StockfishEngineFactory engines;
    record Fixture(long owner, UUID analysis) {}

    @BeforeEach
    void configure() {
        when(engines.binaryHash()).thenReturn("c".repeat(64));
        when(engines.limits()).thenReturn(new EngineLimits(1000, 1, 128));
    }

    Fixture fixture() {
        var user = new User();
        user.setUsername("training-test-" + UUID.randomUUID()); user.setPassword("hash"); user.setRole(Role.USER);
        long owner = users.save(user).getId();
        String name = "train-" + owner;
        profiles.link(owner, name);
        String gameId = "training-game-" + UUID.randomUUID();
        var payload = new LichessGamePayload(gameId, true, "standard", "blitz", 1704067200000L, LichessGamePayload.Status.DRAW,
                new LichessGamePayload.Players(new LichessGamePayload.Side(new LichessGamePayload.User(name), null),
                new LichessGamePayload.Side(new LichessGamePayload.User("opponent"), null)), null, null, "e4 e5 Nf3 Nc6", null, null);
        var source = new ChessReplay().source(payload);
        importer.storeGames(name, List.of(new LichessGameDto(gameId, "opponent", GameResult.DRAW, null, "blitz", true,
                source.playedAt(), source, PlayerColor.WHITE)));
        var game = games.findByPlayerAndLichessGameIdIn(players.findByUsernameIgnoreCase(name).orElseThrow(), List.of(gameId)).getFirst();
        var job = analyses.enqueue(owner, game.getId());
        var claim = analyses.claim().orElseThrow();
        analyses.engineStarted(claim, "Stockfish fixture");
        for (int ply : List.of(1, 3)) {
            String actual = ply == 1 ? "e2e4" : "g1f3";
            String bestMove = ply == 1 ? actual : "d2d4";
            var best = eval(bestMove, 20);
            var played = eval(actual, ply == 1 ? 20 : -100);
            var history = ply == 1 ? List.<String>of() : List.of("e2e4", "e7e5");
            analyses.save(claim, new MoveAssessment(ply, new EnginePosition(ChessReplay.START_FEN, history).board().getFen(),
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
        jdbc.update("UPDATE stockfish_slots SET holder = NULL, lease_until = NULL WHERE id = 1");
        jdbc.update("""
                UPDATE training_attempts SET status = 'FAILED', token = NULL, lease_until = NULL
                WHERE owner_id IN (SELECT id FROM _user WHERE username LIKE 'training-test-%') AND status = 'CHECKING'
                """);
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
