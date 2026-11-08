package com.autotests.lichessbackend.service;

import com.autotests.lichessbackend.dto.SyncResponseDto;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class PlayerSyncService {
    private final LichessClient lichessClient;
    private final PlayerGameImportService importService;
    private final int maxGames;

    public PlayerSyncService(LichessClient lichessClient, PlayerGameImportService importService,
                             @Value("${lichess.sync.max-games:30}") int maxGames) {
        if (maxGames <= 0) {
            throw new IllegalArgumentException("Maximum number of games must be positive");
        }
        this.lichessClient = lichessClient;
        this.importService = importService;
        this.maxGames = maxGames;
    }

    public SyncResponseDto syncPlayerGames(String username) {
        var games = lichessClient.fetchGamesByUsername(username, maxGames);
        return importService.storeGames(username, games);
    }
}
