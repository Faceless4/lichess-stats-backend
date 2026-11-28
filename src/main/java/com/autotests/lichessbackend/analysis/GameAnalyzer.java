package com.autotests.lichessbackend.analysis;

import com.autotests.lichessbackend.analysis.engine.ChessEngine;
import com.autotests.lichessbackend.analysis.engine.EngineException;
import com.autotests.lichessbackend.analysis.engine.EnginePosition;
import com.autotests.lichessbackend.util.PlayerColor;
import com.github.bhlangonijr.chesslib.Side;
import com.github.bhlangonijr.chesslib.move.Move;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.function.Consumer;

@Component
public class GameAnalyzer {
    public void analyze(AnalysisInput game, ChessEngine engine, Set<Integer> completedPlies,
                        Consumer<MoveAssessment> checkpoint) {
        var board = new EnginePosition(game.initialFen(), List.of()).board();
        var history = new ArrayList<String>();
        for (int index = 0; index < game.moves().size(); index++) {
            if (Thread.currentThread().isInterrupted()) throw new CancellationException("Analysis interrupted");
            String actual = game.moves().get(index);
            var move = new Move(actual, board.getSideToMove());
            if (!board.legalMoves().contains(move)) throw new EngineException("Stored source contains an illegal move");
            boolean ownMove = (board.getSideToMove() == Side.WHITE) == (game.playerColor() == PlayerColor.WHITE);
            int ply = index + 1;
            if (ownMove && !completedPlies.contains(ply)) {
                var position = new EnginePosition(game.initialFen(), history);
                var best = engine.evaluate(position, null);
                var played = actual.equals(best.bestMove()) ? best : engine.evaluate(position, actual);
                checkpoint.accept(new MoveAssessment(ply, board.getFen(), actual, best, played,
                        MoveQuality.centipawnLoss(best.score(), played.score()), MoveQuality.classify(actual, best, played)));
            }
            if (!board.doMove(move, true)) throw new EngineException("Stored source failed to replay");
            history.add(actual);
        }
    }
}
