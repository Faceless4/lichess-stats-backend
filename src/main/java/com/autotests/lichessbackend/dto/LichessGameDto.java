package com.autotests.lichessbackend.dto;


import com.autotests.lichessbackend.util.GameResult;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.time.LocalDateTime;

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
    private LocalDateTime playedAt;
}
