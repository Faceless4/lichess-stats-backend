package com.autotests.lichessbackend.analysis.engine;

public interface ChessEngine extends AutoCloseable {
    String name();
    EngineEvaluation evaluate(EnginePosition position, String restrictedMove);
    @Override void close();
}
