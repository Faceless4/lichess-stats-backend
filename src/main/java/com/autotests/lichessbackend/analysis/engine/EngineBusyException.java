package com.autotests.lichessbackend.analysis.engine;

public class EngineBusyException extends EngineException {
    public EngineBusyException() { super("Stockfish is checking another position. Please try again shortly."); }
}
