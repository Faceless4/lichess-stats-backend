package com.autotests.lichessbackend.analysis;

import com.autotests.lichessbackend.analysis.engine.EngineEvaluation;
import com.autotests.lichessbackend.analysis.engine.EngineScore;

public enum MoveQuality {
    BEST, GOOD, INACCURACY, MISTAKE, BLUNDER, MISSED_MATE, ALLOWS_MATE, UNASSESSED;

    public static final String RULE_VERSION = "cp-loss-v1";

    public boolean weak() { return this != BEST && this != GOOD && this != UNASSESSED; }

    public static MoveQuality classify(String actualMove, EngineEvaluation best, EngineEvaluation played) {
        if (best.score().type() == EngineScore.Type.CP && played.score().type() == EngineScore.Type.CP &&
                Math.min(best.depth(), played.depth()) < 8) return UNASSESSED;
        if (actualMove.equals(best.bestMove())) return BEST;
        boolean bestMate = best.score().type() == EngineScore.Type.MATE;
        boolean playedMate = played.score().type() == EngineScore.Type.MATE;
        if (playedMate && played.score().value() < 0 && !(bestMate && best.score().value() < 0)) return ALLOWS_MATE;
        if (bestMate && best.score().value() > 0 && !(playedMate && played.score().value() > 0)) return MISSED_MATE;
        if (bestMate || playedMate) return GOOD;
        int loss = centipawnLoss(best.score(), played.score());
        if (loss >= 200) return BLUNDER;
        if (loss >= 100) return MISTAKE;
        if (loss >= 50) return INACCURACY;
        return GOOD;
    }

    public static Integer centipawnLoss(EngineScore best, EngineScore played) {
        if (best.type() != EngineScore.Type.CP || played.type() != EngineScore.Type.CP) return null;
        return Math.max(0, best.value() - played.value());
    }
}
