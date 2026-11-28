package com.autotests.lichessbackend.analysis.engine;

import java.util.List;

public record EngineEvaluation(String bestMove, EngineScore score, int depth, List<String> pv) {
    public EngineEvaluation { pv = List.copyOf(pv); }
}
