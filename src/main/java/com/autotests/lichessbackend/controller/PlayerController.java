package com.autotests.lichessbackend.controller;

import com.autotests.lichessbackend.dto.AddPlayerDto;
import com.autotests.lichessbackend.dto.PlayerResponseDto;
import com.autotests.lichessbackend.dto.PlayerStatsDto;
import com.autotests.lichessbackend.service.PlayerService;
import com.autotests.lichessbackend.service.StatsService;
import com.autotests.lichessbackend.sync.SyncJob;
import com.autotests.lichessbackend.sync.SyncJobService;
import com.autotests.lichessbackend.entity.User;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.http.ResponseEntity;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import com.autotests.lichessbackend.util.PlayerUsername;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.web.bind.annotation.*;

@Slf4j
@RestController
@RequestMapping("/api/players")
public class PlayerController {

    private final PlayerService playerService;
    private final SyncJobService jobs;
    private final StatsService statsService;

    public PlayerController(PlayerService playerService, StatsService statsService, SyncJobService jobs) {
        this.playerService = playerService;
        this.jobs = jobs;
        this.statsService = statsService;
    }

    @PostMapping("/{username}/sync")
    public ResponseEntity<SyncJob> sync(@AuthenticationPrincipal User user,
            @PathVariable @Pattern(regexp = PlayerUsername.PATTERN) String username) {
        log.info("REST sync request for player: {}", username);
        var job = jobs.enqueue(user.getId(), username);
        return ResponseEntity.accepted().location(java.net.URI.create("/api/me/sync-jobs/" + job.id())).body(job);
    }

    @GetMapping("/{username}")
    public PlayerResponseDto getPlayer(@PathVariable String username) {
        log.trace("REST get player by username: {}", username);
        return playerService.getPlayer(username);
    }

    @GetMapping("/{username}/stats")
    public PlayerStatsDto getStats(@PathVariable String username) {
        log.trace("REST get stats for player: {}", username);
        return statsService.getStats(username);
    }

    @GetMapping
    public Page<PlayerResponseDto> getAllPlayers(Pageable pageable) {
        log.trace("REST get all players with pageable: {}", pageable);
        return playerService.getAllPlayers(pageable);
    }

    @GetMapping("/id/{id}")
    public PlayerResponseDto getPlayerById(@PathVariable Long id) {
        log.trace("REST get player by id: {}", id);
        return playerService.getPlayerById(id);
    }

    @PostMapping
    public PlayerResponseDto addPlayer(@Valid @RequestBody AddPlayerDto dto) {
        log.info("REST add player request: {}", dto.getUsername());
        return playerService.addPlayer(dto);
    }
}
