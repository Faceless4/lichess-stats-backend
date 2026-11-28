package com.autotests.lichessbackend.controller;

import com.autotests.lichessbackend.dto.GameResponseDto;
import com.autotests.lichessbackend.entity.User;
import com.autotests.lichessbackend.service.PersonalGameService;
import com.autotests.lichessbackend.service.GameReplayService;
import com.autotests.lichessbackend.service.UserProfileService;
import com.autotests.lichessbackend.util.PlayerUsername;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;


@RestController
@RequestMapping("/api/me")
@RequiredArgsConstructor
public class PersonalProfileController {
    public record LinkProfile(@NotNull @Pattern(regexp = PlayerUsername.PATTERN) String username) {}

    private final UserProfileService profiles;
    private final PersonalGameService personalGames;

    @GetMapping("/lichess-profile")
    public UserProfileService.Profile get(@AuthenticationPrincipal User user) { return profiles.get(user.getId()); }

    @PutMapping("/lichess-profile")
    public UserProfileService.Profile link(@AuthenticationPrincipal User user, @Valid @RequestBody LinkProfile request) {
        return profiles.link(user.getId(), request.username());
    }

    @GetMapping("/games")
    public Page<GameResponseDto> games(@AuthenticationPrincipal User user, Pageable pageable) {
        return personalGames.games(user.getId(), pageable);
    }

    @GetMapping("/games/{id}/positions")
    public GameReplayService.ReplayPage positions(@AuthenticationPrincipal User user, @PathVariable Long id,
            @RequestParam(defaultValue = "0") int fromPly, @RequestParam(defaultValue = "100") int limit) {
        return personalGames.positions(user.getId(), id, fromPly, limit);
    }
}
