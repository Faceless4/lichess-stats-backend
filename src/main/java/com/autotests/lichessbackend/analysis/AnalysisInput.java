package com.autotests.lichessbackend.analysis;

import com.autotests.lichessbackend.analysis.engine.EnginePosition;
import com.autotests.lichessbackend.util.PlayerColor;
import com.github.bhlangonijr.chesslib.Side;

import java.util.List;
import java.util.Objects;

public record AnalysisInput(String initialFen, List<String> moves, PlayerColor playerColor) {
    public AnalysisInput {
        moves = List.copyOf(moves);
        Objects.requireNonNull(playerColor, "Player color is required for analysis");
        new EnginePosition(initialFen, moves);
    }

    public int totalPlayerMoves() {
        var first = new EnginePosition(initialFen, List.of()).board().getSideToMove();
        boolean starts = (first == Side.WHITE) == (playerColor == PlayerColor.WHITE);
        return (moves.size() + (starts ? 1 : 0)) / 2;
    }
}
