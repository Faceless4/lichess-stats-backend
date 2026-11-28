package com.autotests.lichessbackend.training;

import com.autotests.lichessbackend.analysis.MoveAssessment;
import com.autotests.lichessbackend.analysis.engine.*;
import com.github.bhlangonijr.chesslib.move.Move;
import com.github.bhlangonijr.chesslib.move.MoveList;

import java.util.ArrayList;
import java.util.List;

public record TrainingResult(Verdict verdict, String engineName, String binaryHash, EngineLimits limits,
                             String chosenMove, String chosenSan, EngineEvaluation best, EngineEvaluation chosen,
                             Integer lossCp, MoveAssessment original, List<Step> bestLine, List<Step> chosenLine) {
    public enum Verdict { ACCEPTED, TRY_AGAIN, UNCERTAIN }
    public record Step(String uci, String san, String fen) {}

    public static Verdict verdict(EngineEvaluation best, EngineEvaluation chosen) {
        boolean bestMate = best.score().type() == EngineScore.Type.MATE;
        boolean chosenMate = chosen.score().type() == EngineScore.Type.MATE;
        if (!bestMate && !chosenMate) {
            if (Math.min(best.depth(), chosen.depth()) < 8) return Verdict.UNCERTAIN;
            return best.score().value() - chosen.score().value() <= 30 ? Verdict.ACCEPTED : Verdict.TRY_AGAIN;
        }
        if (chosenMate && chosen.score().value() > 0) return Verdict.ACCEPTED;
        if (bestMate && best.score().value() < 0) return Verdict.ACCEPTED;
        return Verdict.TRY_AGAIN;
    }

    public static List<Step> line(String fen, List<String> variation) {
        var board = new EnginePosition(fen, List.of()).board();
        var moves = new MoveList(fen);
        var result = new ArrayList<Step>();
        // A concise, legally replayable line is enough for the exercise and the explanation.
        for (String uci : variation.stream().limit(16).toList()) {
            var move = new Move(uci, board.getSideToMove());
            if (!board.legalMoves().contains(move)) throw new EngineException("Training variation contains an illegal move");
            moves.add(move);
            String san = moves.toSanArray()[moves.size() - 1];
            if (!board.doMove(move, true)) throw new EngineException("Training variation failed replay");
            result.add(new Step(uci, san, board.getFen()));
        }
        return List.copyOf(result);
    }
}
