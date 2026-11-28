package com.autotests.lichessbackend.dto;

import com.autotests.lichessbackend.entity.Player;
import java.time.Instant;

public record PlayerResponseDto(Long id, String username, long storedGames,
                                Instant createdAt, Instant updatedAt) {
    public static PlayerResponseDto from(Player player, long storedGames) {
        return new PlayerResponseDto(player.getId(), player.getUsername(), storedGames,
                player.getCreatedAt(), player.getUpdatedAt());
    }
}
