package com.autotests.lichessbackend.analysis;

import com.autotests.lichessbackend.analysis.engine.*;
import com.autotests.lichessbackend.service.ChessReplay;
import com.autotests.lichessbackend.util.PlayerColor;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class GameAnalyzerTest {
    private EngineEvaluation score(String move, EngineScore.Type type, int value, int depth) {
        return new EngineEvaluation(move, new EngineScore(type, value), depth, List.of(move));
    }

    @Test
    void analyzesOnlyBlackMovesWithTheirFullHistoryAndCanResumeCheckpoints() {
        var input = new AnalysisInput(ChessReplay.START_FEN, List.of("e2e4", "e7e5", "g1f3", "b8c6"), PlayerColor.BLACK);
        var engine = mock(ChessEngine.class);
        when(engine.evaluate(any(), isNull())).thenAnswer(call -> {
            var position = call.getArgument(0, EnginePosition.class);
            assertEquals(List.of("e2e4", "e7e5", "g1f3"), position.history());
            return score("g8f6", EngineScore.Type.CP, 30, 15);
        });
        doReturn(score("b8c6", EngineScore.Type.CP, -100, 15)).when(engine).evaluate(any(), eq("b8c6"));
        var results = new ArrayList<MoveAssessment>();
        new GameAnalyzer().analyze(input, engine, Set.of(2), results::add);
        assertEquals(2, input.totalPlayerMoves());
        assertEquals(1, results.size());
        assertEquals(4, results.getFirst().ply());
        assertEquals(130, results.getFirst().lossCp());
        assertEquals(MoveQuality.MISTAKE, results.getFirst().quality());
        assertTrue(results.getFirst().fen().contains(" b "));
        verify(engine, times(2)).evaluate(any(), any());
    }

    @Test
    void avoidsSecondSearchWhenThePlayedMoveIsBest() {
        var engine = mock(ChessEngine.class);
        when(engine.evaluate(any(), isNull())).thenReturn(score("e2e4", EngineScore.Type.CP, 20, 15));
        var results = new ArrayList<MoveAssessment>();
        new GameAnalyzer().analyze(new AnalysisInput(ChessReplay.START_FEN, List.of("e2e4", "e7e5"), PlayerColor.WHITE),
                engine, Set.of(), results::add);
        assertEquals(MoveQuality.BEST, results.getFirst().quality());
        verify(engine).evaluate(any(), isNull());
        verifyNoMoreInteractions(engine);
    }

    @Test
    void handlesBlackToMoveInitialFenWithoutAssumingWhiteMovesFirst() {
        var input = new AnalysisInput("8/8/8/8/8/6k1/5q2/7K b - - 0 1", List.of("f2g2"), PlayerColor.BLACK);
        assertEquals(1, input.totalPlayerMoves());
        assertEquals(0, new AnalysisInput(input.initialFen(), input.moves(), PlayerColor.WHITE).totalPlayerMoves());
    }

    @Test
    void classifiesCentipawnLossConservativelyAndMarksShallowComparisons() {
        var best = score("e2e4", EngineScore.Type.CP, 20, 15);
        assertEquals(MoveQuality.GOOD, MoveQuality.classify("d2d4", best, score("d2d4", EngineScore.Type.CP, 40, 15)));
        assertEquals(MoveQuality.INACCURACY, MoveQuality.classify("d2d4", best, score("d2d4", EngineScore.Type.CP, -30, 15)));
        assertEquals(MoveQuality.MISTAKE, MoveQuality.classify("d2d4", best, score("d2d4", EngineScore.Type.CP, -80, 15)));
        assertEquals(MoveQuality.BLUNDER, MoveQuality.classify("d2d4", best, score("d2d4", EngineScore.Type.CP, -180, 15)));
        assertEquals(MoveQuality.UNASSESSED, MoveQuality.classify("d2d4", best, score("d2d4", EngineScore.Type.CP, -180, 4)));
        assertEquals(MoveQuality.UNASSESSED, MoveQuality.classify("e2e4", score("e2e4", EngineScore.Type.CP, 20, 4),
                score("e2e4", EngineScore.Type.CP, 20, 4)));
    }

    @Test
    void distinguishesMissedAndAllowedMateWithoutInventingCentipawnValues() {
        var winning = score("e2e4", EngineScore.Type.MATE, 2, 12);
        var losing = score("d2d4", EngineScore.Type.MATE, -3, 12);
        var neutral = score("e2e4", EngineScore.Type.CP, 0, 12);
        assertEquals(MoveQuality.ALLOWS_MATE, MoveQuality.classify("d2d4", neutral, losing));
        assertEquals(MoveQuality.MISSED_MATE, MoveQuality.classify("d2d4", winning, neutral));
        assertEquals(MoveQuality.GOOD, MoveQuality.classify("d2d4", score("e2e4", EngineScore.Type.MATE, -3, 12),
                score("d2d4", EngineScore.Type.MATE, -1, 12)));
        assertEquals(MoveQuality.GOOD, MoveQuality.classify("d2d4", winning, score("d2d4", EngineScore.Type.MATE, 8, 12)));
        assertNull(MoveQuality.centipawnLoss(winning.score(), losing.score()));
    }
}
