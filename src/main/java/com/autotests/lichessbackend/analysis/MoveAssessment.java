package com.autotests.lichessbackend.analysis;

import com.autotests.lichessbackend.analysis.engine.EngineEvaluation;

public record MoveAssessment(int ply, String fen, String playedMove, EngineEvaluation best,
                             EngineEvaluation played, Integer lossCp, MoveQuality quality) {}
