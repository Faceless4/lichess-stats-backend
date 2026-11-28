package com.autotests.lichessbackend.dto;

import com.autotests.lichessbackend.entity.Game;
import com.autotests.lichessbackend.util.GameResult;
import java.time.Instant;

public record GameResponseDto(Long id, String lichessGameId, String opponentUsername,
                              GameResult result, String openingName, String speed,
                              Boolean rated, Instant playedAt, Long playerId,
                              com.autotests.lichessbackend.util.PlayerColor playerColor, boolean sourceAvailable, Long sourceId) {
    public static GameResponseDto from(Game game) {
        return new GameResponseDto(game.getId(), game.getLichessGameId(), game.getOpponentUsername(),
                game.getResult(), game.getOpeningName(), game.getSpeed(), game.getRated(),
                game.getPlayedAt(), game.getPlayer().getId(), game.getPlayerColor(), game.getSource() != null,
                game.getSource() == null ? null : game.getSource().getId());
    }
}
