package com.autotests.lichessbackend.dto;


import com.autotests.lichessbackend.util.GameResult;
import lombok.AllArgsConstructor;
import lombok.Getter;
import com.autotests.lichessbackend.integration.lichess.GameSourceData;
import com.autotests.lichessbackend.util.PlayerColor;

import java.time.Instant;

@Getter
@AllArgsConstructor
public class LichessGameDto implements GameData {
    @Override
    public String getLichessGameId() {
        return gameId;
    }

    private String gameId;
    private String opponentUsername;
    private GameResult result;
    private String openingName;
    private String speed;
    private Boolean rated;
    private Instant playedAt;
    private GameSourceData source;
    private PlayerColor playerColor;

    public LichessGameDto(String gameId, String opponentUsername, GameResult result, String openingName,
                          String speed, Boolean rated, Instant playedAt) {
        this(gameId, opponentUsername, result, openingName, speed, rated, playedAt, null, null);
    }
}
