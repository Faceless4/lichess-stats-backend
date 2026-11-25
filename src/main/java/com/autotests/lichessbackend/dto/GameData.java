package com.autotests.lichessbackend.dto;

import com.autotests.lichessbackend.util.GameResult;
import java.time.LocalDateTime;

/** Fields shared by a manual request and an imported game, independent of persistence. */
public interface GameData {
    String getLichessGameId();
    String getOpponentUsername();
    GameResult getResult();
    String getOpeningName();
    String getSpeed();
    Boolean getRated();
    LocalDateTime getPlayedAt();
}
