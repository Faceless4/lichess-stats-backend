package com.autotests.lichessbackend.training;

import com.autotests.lichessbackend.analysis.MoveQuality;
import com.autotests.lichessbackend.analysis.engine.StockfishEngineFactory;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TrainingService {
    private final TrainingStore store;
    private final StockfishEngineFactory engines;

    /** Engine execution deliberately occurs outside all database transactions. */
    public TrainingStore.Attempt submit(long owner, UUID exerciseId, UUID requestId, String move) {
        var reservation = store.reserve(owner, exerciseId, requestId, move);
        if (reservation.token() == null) return reservation.attempt();
        try {
            var position = store.position(owner, exerciseId);
            try (var engine = engines.open(position.job().binaryHash(), position.job().limits())) {
                var best = engine.evaluate(position.position(), null);
                var chosen = move.equals(best.bestMove()) ? best : engine.evaluate(position.position(), move);
                var chosenLine = TrainingResult.line(position.original().fen(), chosen.pv());
                var result = new TrainingResult(TrainingResult.verdict(best, chosen), engine.name(), position.job().binaryHash(),
                        position.job().limits(), move, chosenLine.getFirst().san(), best, chosen,
                        MoveQuality.centipawnLoss(best.score(), chosen.score()), position.original(),
                        TrainingResult.line(position.original().fen(), best.pv()), chosenLine);
                return store.complete(owner, requestId, reservation.token(), result);
            }
        } catch (RuntimeException failure) {
            store.fail(owner, requestId, reservation.token(), "Move check failed. Wait for active analysis to finish and retry, or verify Stockfish configuration.");
            throw failure;
        }
    }
}
