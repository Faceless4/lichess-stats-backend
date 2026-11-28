package com.autotests.lichessbackend.service;

import com.autotests.lichessbackend.dto.GameData;
import com.autotests.lichessbackend.entity.Game;
import com.autotests.lichessbackend.entity.Player;

import java.time.temporal.ChronoUnit;

final class GameMapper {
    private GameMapper() {}

    static Game toEntity(GameData data, Player player) {
        Game game = new Game();
        game.setLichessGameId(data.getLichessGameId());
        game.setOpponentUsername(data.getOpponentUsername());
        game.setResult(data.getResult());
        game.setOpeningName(data.getOpeningName());
        game.setSpeed(data.getSpeed());
        game.setRated(data.getRated());
        game.setPlayedAt(data.getPlayedAt() == null ? null : data.getPlayedAt().truncatedTo(ChronoUnit.MICROS));
        game.setPlayer(player);
        return game;
    }
}
