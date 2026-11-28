package com.autotests.lichessbackend.analysis.engine;

/** UCI scores are relative to the side to move in the search root, including a searchmoves search. */
public record EngineScore(Type type, int value) {
    public enum Type { CP, MATE }
    public EngineScore {
        if (type == null || Math.abs((long) value) > 1_000_000) throw new IllegalArgumentException("Invalid UCI score");
    }
}
