package com.autotests.lichessbackend.service;

import com.autotests.lichessbackend.exception.SyncException;
import com.autotests.lichessbackend.integration.lichess.GameSourceData;
import com.autotests.lichessbackend.integration.lichess.LichessGamePayload;
import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.move.MoveList;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;

@Component
public class ChessReplay {
    public static final String START_FEN = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1";
    public static final int MAX_PLIES = 2048;

    public GameSourceData source(LichessGamePayload game) {
        if (game.moves() == null) throw new SyncException("Lichess response omitted requested game moves");
        String initial = game.initialFen() == null ? START_FEN : game.initialFen();
        if (initial.length() > 255 || initial.indexOf('\n') >= 0 || initial.indexOf('\0') >= 0) {
            throw new SyncException("Invalid initial game position");
        }
        String san = game.moves().strip().replaceAll("\\s+", " ");
        boolean replayable = "standard".equals(game.variant());
        String uci = "";
        if (replayable) {
            try {
                int expectedMoves = san.isEmpty() ? 0 : san.split(" ").length;
                if (expectedMoves > MAX_PLIES) throw new IllegalArgumentException("Game contains too many moves");
                var moves = new MoveList(initial);
                moves.loadFromSan(san);
                if (moves.size() != expectedMoves) throw new IllegalArgumentException("Incomplete move sequence");
                var board = new Board();
                board.loadFromFen(initial);
                for (var move : moves) {
                    if (!board.legalMoves().contains(move) || !board.doMove(move, true)) {
                        throw new IllegalArgumentException("Illegal game move");
                    }
                }
                if (game.status() == LichessGamePayload.Status.MATE) {
                    boolean winnerWhite = game.winner() == LichessGamePayload.Color.WHITE;
                    if (!board.isMated() || winnerWhite == (board.getSideToMove() == com.github.bhlangonijr.chesslib.Side.WHITE)) {
                        throw new IllegalArgumentException("Checkmate result does not match the replayed position");
                    }
                }
                if (game.status() == LichessGamePayload.Status.STALEMATE && !board.isStaleMate()) {
                    throw new IllegalArgumentException("Stalemate result does not match the replayed position");
                }
                uci = moves.toString().strip();
            } catch (RuntimeException exception) {
                throw new SyncException("Invalid chess move sequence in Lichess game: " + game.id(), exception);
            }
        }
        String white = game.players().white().displayName();
        String black = game.players().black().displayName();
        String winner = game.winner() == null ? null : game.winner().name();
        String hash = hash(String.join("\0", game.variant(), initial, replayable ? uci : san,
                white.toLowerCase(Locale.ROOT), black.toLowerCase(Locale.ROOT), game.status().name(), winner == null ? "" : winner));
        return new GameSourceData(game.id(), hash, white, black, game.variant(), initial, san, uci,
                game.pgn(), game.status().name(), winner, Instant.ofEpochMilli(game.createdAt()), replayable);
    }

    private String hash(String input) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }
}
