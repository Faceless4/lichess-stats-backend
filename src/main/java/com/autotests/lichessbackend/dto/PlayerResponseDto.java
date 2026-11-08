package com.autotests.lichessbackend.dto;

import com.autotests.lichessbackend.entity.Player;
import java.time.LocalDateTime;

public record PlayerResponseDto(Long id, String username, long storedGames,
                                LocalDateTime createdAt, LocalDateTime updatedAt) {
    public static PlayerResponseDto from(Player player, long storedGames) {
        return new PlayerResponseDto(player.getId(), player.getUsername(), storedGames,
                player.getCreatedAt(), player.getUpdatedAt());
    }
}
