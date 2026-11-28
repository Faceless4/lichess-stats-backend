package com.autotests.lichessbackend.analysis.engine;

import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.move.Move;

import java.util.List;
import java.util.regex.Pattern;

/** Keep the initial position and all previous moves: FEN alone loses repetition history. */
public record EnginePosition(String initialFen, List<String> history) {
    public static final Pattern UCI_MOVE = Pattern.compile("[a-h][1-8][a-h][1-8][qrbn]?");

    public EnginePosition {
        if (initialFen == null || initialFen.length() > 255 ||
                !initialFen.matches("[prnbqkPRNBQK1-8/]+ [wb] (?:-|[KQkq]+) (?:-|[a-h][36]) [0-9]{1,5} [0-9]{1,5}")) {
            throw new IllegalArgumentException("Invalid engine FEN");
        }
        history = List.copyOf(history);
        if (history.size() > 2048 || history.stream().anyMatch(move -> !UCI_MOVE.matcher(move).matches())) {
            throw new IllegalArgumentException("Invalid engine move history");
        }
    }

    public Board board() {
        var board = new Board();
        board.loadFromFen(initialFen);
        for (String uci : history) {
            var move = new Move(uci, board.getSideToMove());
            if (!board.legalMoves().contains(move) || !board.doMove(move, true)) {
                throw new EngineException("Game history contains an illegal move");
            }
        }
        return board;
    }

    String command() {
        return "position fen " + initialFen + (history.isEmpty() ? "" : " moves " + String.join(" ", history));
    }
}
