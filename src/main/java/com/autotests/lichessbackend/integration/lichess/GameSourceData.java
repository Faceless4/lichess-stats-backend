package com.autotests.lichessbackend.integration.lichess;

import java.time.Instant;

public record GameSourceData(String lichessGameId, String contentHash, String whiteName, String blackName,
                             String variant, String initialFen, String sanMoves, String uciMoves,
                             String pgn, String status, String winner, Instant playedAt, boolean replayable) {
    public String key() { return lichessGameId + ":" + contentHash; }
}
