package com.autotests.lichessbackend.service;

import com.autotests.lichessbackend.dto.LichessGameDto;
import com.autotests.lichessbackend.dto.SyncResponseDto;
import com.autotests.lichessbackend.entity.Game;
import com.autotests.lichessbackend.entity.Player;
import com.autotests.lichessbackend.repository.GameRepository;
import com.autotests.lichessbackend.repository.PlayerRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.HashSet;

@Service
@Slf4j
@RequiredArgsConstructor
public class PlayerGameImportService {
    private final PlayerRepository playerRepository;
    private final GameRepository gameRepository;
    private final PlayerWriteLock writeLock;

    @Transactional
    public SyncResponseDto storeGames(String username, List<LichessGameDto> fetchedGames) {
        log.info("Starting sync for player: {}", username);

        writeLock.acquire(username);
        Player player = playerRepository.findByUsernameIgnoreCase(username)
                .orElseGet(() -> {
                    log.debug("Player not found. Creating new player: {}", username);
                    Player newPlayer = new Player();
                    newPlayer.setUsername(username);
                    return playerRepository.save(newPlayer);
                });
        log.debug("Fetched {} games from Lichess for player: {}", fetchedGames.size(), username);
        var ids = fetchedGames.stream().map(LichessGameDto::getGameId).distinct().toList();
        var existingIds = ids.isEmpty() ? new HashSet<String>()
                : new HashSet<>(gameRepository.findExistingIds(player, ids));
        int importedCount = 0;
        for (LichessGameDto dto : fetchedGames) {
            if (!existingIds.add(dto.getGameId())) {
                log.trace("Game already exists, skipping: {}", dto.getGameId());
                continue;
            }
            Game game = GameMapper.toEntity(dto, player);
            gameRepository.save(game);
            importedCount++;
            log.trace("Imported game: {}", dto.getGameId());
        }
        long totalStoredGames = gameRepository.countByPlayer(player);
        log.info(
                "Sync completed for player: {}. Imported: {}, total stored: {}",
                username,
                importedCount,
                totalStoredGames
        );
        return new SyncResponseDto(player.getUsername(), importedCount, totalStoredGames);
    }

}
