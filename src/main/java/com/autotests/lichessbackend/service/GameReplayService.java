package com.autotests.lichessbackend.service;

import com.autotests.lichessbackend.exception.BadRequestException;
import com.autotests.lichessbackend.exception.ConflictException;
import com.autotests.lichessbackend.exception.NotFoundException;
import com.autotests.lichessbackend.repository.GameRepository;
import com.autotests.lichessbackend.util.PlayerColor;
import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.move.Move;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

@Service
public class GameReplayService {
    public record Position(int ply, String fen, String sideToMove, String precedingMoveUci) {}
    public record ReplayPage(Long gameId, String variant, PlayerColor playerColor, int totalPlies,
                             int fromPly, List<Position> positions) {}

    private final GameRepository games;

    public GameReplayService(GameRepository games) { this.games = games; }

    @Transactional(readOnly = true)
    public ReplayPage positions(Long gameId, int fromPly, int limit) {
        if (fromPly < 0 || limit < 1 || limit > 200) throw new BadRequestException("Invalid replay page range");
        var game = games.findById(gameId).orElseThrow(() -> new NotFoundException("Game not found"));
        var source = game.getSource();
        if (source == null) throw new NotFoundException("Game source is unavailable; synchronize the player again");
        if (!source.isReplayable()) throw new ConflictException("Replay currently supports standard chess only");
        String[] moves = source.getUciMoves().isBlank() ? new String[0] : source.getUciMoves().split(" ");
        var board = new Board();
        board.loadFromFen(source.getInitialFen());
        var positions = new ArrayList<Position>();
        for (int ply = 0; ply <= moves.length; ply++) {
            if (ply >= fromPly && positions.size() < limit) {
                positions.add(new Position(ply, board.getFen(), board.getSideToMove().name(), ply == 0 ? null : moves[ply - 1]));
            }
            if (ply == moves.length || positions.size() == limit) break;
            if (!board.doMove(new Move(moves[ply], board.getSideToMove()), true)) {
                throw new IllegalStateException("Stored game source failed replay");
            }
        }
        return new ReplayPage(gameId, source.getVariant(), game.getPlayerColor(), moves.length, fromPly, List.copyOf(positions));
    }
}
