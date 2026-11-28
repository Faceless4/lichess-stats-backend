package com.autotests.lichessbackend.controller;

import com.autotests.lichessbackend.dto.GameResponseDto;
import com.autotests.lichessbackend.entity.User;
import com.autotests.lichessbackend.exception.NotFoundException;
import com.autotests.lichessbackend.repository.GameRepository;
import com.autotests.lichessbackend.service.GameReplayService;
import com.autotests.lichessbackend.service.UserProfileService;
import com.autotests.lichessbackend.util.PageRequests;
import com.autotests.lichessbackend.util.PlayerUsername;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.Set;

@RestController
@RequestMapping("/api/me")
@RequiredArgsConstructor
public class PersonalProfileController {
    public record LinkProfile(@NotNull @Pattern(regexp = PlayerUsername.PATTERN) String username) {}

    private final UserProfileService profiles;
    private final GameRepository games;
    private final GameReplayService replay;

    @GetMapping("/lichess-profile")
    public UserProfileService.Profile get(@AuthenticationPrincipal User user) { return profiles.get(user.getId()); }

    @PutMapping("/lichess-profile")
    public UserProfileService.Profile link(@AuthenticationPrincipal User user, @Valid @RequestBody LinkProfile request) {
        return profiles.link(user.getId(), request.username());
    }

    @GetMapping("/games")
    @Transactional(readOnly = true)
    public Page<GameResponseDto> games(@AuthenticationPrincipal User user, Pageable pageable) {
        return games.findByPlayerId(profiles.get(user.getId()).playerId(), PageRequests.validated(pageable,
                Set.of("id", "playedAt", "lichessGameId"))).map(GameResponseDto::from);
    }

    @GetMapping("/games/{id}/positions")
    @Transactional(readOnly = true)
    public GameReplayService.ReplayPage positions(@AuthenticationPrincipal User user, @PathVariable Long id,
            @RequestParam(defaultValue = "0") int fromPly, @RequestParam(defaultValue = "100") int limit) {
        if (!games.existsByIdAndPlayerId(id, profiles.get(user.getId()).playerId())) {
            throw new NotFoundException("Game not found in your profile");
        }
        return replay.positions(id, fromPly, limit);
    }
}
