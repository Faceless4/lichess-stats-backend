package com.autotests.lichessbackend.service;

import com.autotests.lichessbackend.exception.SyncException;
import com.autotests.lichessbackend.integration.lichess.LichessGamePayload;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ChessReplayTest {
    private final ChessReplay replay = new ChessReplay();

    static LichessGamePayload payload(String id, String moves, String fen) {
        var players = new LichessGamePayload.Players(
                new LichessGamePayload.Side(new LichessGamePayload.User("alice"), null),
                new LichessGamePayload.Side(new LichessGamePayload.User("bob"), null));
        return new LichessGamePayload(id, true, "standard", "blitz", 1704067200000L,
                LichessGamePayload.Status.DRAW, players, null, null, moves, fen, "[Event \"Test\"]\n\n" + moves);
    }

    @Test
    void convertsLegalSanToUciAndKeepsItsSource() {
        var source = replay.source(payload("legal", "e4 e5 Nf3", null));
        assertEquals("e2e4 e7e5 g1f3", source.uciMoves());
        assertEquals(ChessReplay.START_FEN, source.initialFen());
        assertTrue(source.replayable());
        assertNotNull(source.pgn());
        assertEquals(64, source.contentHash().length());
    }

    @Test
    void validatesCastlingPromotionAndEnPassant() {
        assertTrue(replay.source(payload("castle", "e4 e5 Nf3 Nc6 Bc4 Nf6 O-O", null)).uciMoves().endsWith("e1g1"));
        assertEquals("a7a8q", replay.source(payload("promote", "a8=Q+", "4k3/P7/8/8/8/8/8/4K3 w - - 0 1")).uciMoves());
        assertEquals("e5d6", replay.source(payload("ep", "exd6", "4k3/8/8/3pP3/8/8/8/4K3 w - d6 0 1")).uciMoves());
    }

    @Test
    void rejectsIllegalMovesAndMissingRequestedMoves() {
        assertThrows(SyncException.class, () -> replay.source(payload("illegal", "e4 e4", null)));
        assertThrows(SyncException.class, () -> replay.source(payload("missing", null, null)));
    }
}
