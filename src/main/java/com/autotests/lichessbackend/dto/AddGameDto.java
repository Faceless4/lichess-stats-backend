package com.autotests.lichessbackend.dto;

import com.autotests.lichessbackend.util.GameResult;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
public class AddGameDto implements GameData {
    @NotBlank
    @Size(max = 255)
    private String lichessGameId;
    @NotBlank
    @Size(max = 255)
    private String opponentUsername;
    @NotNull
    private GameResult result;
    @Size(max = 255)
    private String openingName;
    @Size(max = 255)
    private String speed;
    private Boolean rated;
    private LocalDateTime playedAt;
    @NotNull
    @Positive
    private Long playerId;
}
