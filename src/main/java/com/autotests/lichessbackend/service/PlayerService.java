package com.autotests.lichessbackend.service;

import com.autotests.lichessbackend.dto.AddPlayerDto;
import com.autotests.lichessbackend.dto.PlayerResponseDto;
import com.autotests.lichessbackend.entity.Player;
import com.autotests.lichessbackend.exception.NotFoundException;
import com.autotests.lichessbackend.repository.GameRepository;
import com.autotests.lichessbackend.repository.PlayerRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.autotests.lichessbackend.util.PageRequests;
import java.util.Set;

@Slf4j
@Service
public class PlayerService {

    private final PlayerRepository playerRepository;
    private final GameRepository gameRepository;
    private final PlayerWriteLock writeLock;

    public PlayerService(PlayerRepository playerRepository,
                         GameRepository gameRepository, PlayerWriteLock writeLock) {
        this.playerRepository = playerRepository;
        this.gameRepository = gameRepository;
        this.writeLock = writeLock;
    }

    @Transactional(readOnly = true)
    public Player getPlayerEntity(String username) {
        log.debug("Searching player entity by username: {}", username);
        return playerRepository.findByUsernameIgnoreCase(username)
                .orElseThrow(() -> new NotFoundException("Player not found: " + username));
    }

    @Transactional(readOnly = true)
    public PlayerResponseDto getPlayer(String username) {
        log.debug("Getting player response by username: {}", username);

        Player player = getPlayerEntity(username);
        long storedGames = gameRepository.countByPlayer(player);

        return PlayerResponseDto.from(player, storedGames);
    }

    @Transactional(readOnly = true)
    public Page<PlayerResponseDto> getAllPlayers(Pageable pageable) {
        log.debug("Getting all players with pageable: {}", pageable);
        return playerRepository.findResponses(PageRequests.validated(pageable,
                Set.of("id", "username", "createdAt", "updatedAt")));
    }

    @Transactional(readOnly = true)
    public PlayerResponseDto getPlayerById(Long id) {
        log.debug("Getting player by id: {}", id);
        Player player = playerRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Player not found with id: " + id));
        return PlayerResponseDto.from(player, gameRepository.countByPlayer(player));
    }

    @Transactional
    public PlayerResponseDto addPlayer(AddPlayerDto dto) {
        log.info("Adding player: {}", dto.getUsername());
        writeLock.acquire(dto.getUsername());
        if (playerRepository.findByUsernameIgnoreCase(dto.getUsername()).isPresent()) {
            throw new com.autotests.lichessbackend.exception.ConflictException("Player already exists");
        }
        Player player = new Player();
        player.setUsername(dto.getUsername());
        Player savedPlayer = playerRepository.save(player);
        log.info("Player saved with id: {}", savedPlayer.getId());
        return PlayerResponseDto.from(savedPlayer, 0);
    }
}
