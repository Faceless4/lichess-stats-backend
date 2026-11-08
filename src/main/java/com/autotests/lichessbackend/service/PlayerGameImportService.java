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
        int importedCount = 0;
        for (LichessGameDto dto : fetchedGames) {
            if (gameRepository.existsByPlayerAndLichessGameId(player, dto.getGameId())) {
                log.trace("Game already exists, skipping: {}", dto.getGameId());
                continue;
            }
            Game game = new Game();
            game.setLichessGameId(dto.getGameId());
            game.setOpponentUsername(dto.getOpponentUsername());
            game.setResult(dto.getResult());
            game.setOpeningName(dto.getOpeningName());
            game.setSpeed(dto.getSpeed());
            game.setRated(dto.getRated());
            game.setPlayedAt(dto.getPlayedAt());
            game.setPlayer(player);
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
        return new SyncResponseDto(player.getUsername(), importedCount, (int) totalStoredGames);
    }

}
