package com.autotests.lichessbackend.service;

import com.autotests.lichessbackend.dto.GameResponseDto;
import com.autotests.lichessbackend.exception.NotFoundException;
import com.autotests.lichessbackend.repository.GameRepository;
import com.autotests.lichessbackend.util.PageRequests;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PersonalGameService {
    private final UserProfileService profiles;
    private final GameRepository games;
    private final GameReplayService replay;

    public Page<GameResponseDto> games(long userId, Pageable pageable) {
        return games.findByPlayerId(profiles.get(userId).playerId(), PageRequests.validated(pageable,
                Set.of("id", "playedAt", "lichessGameId"))).map(GameResponseDto::from);
    }

    public GameReplayService.ReplayPage positions(long userId, Long id, int fromPly, int limit) {
        if (!games.existsByIdAndPlayerId(id, profiles.get(userId).playerId())) {
            throw new NotFoundException("Game not found in your profile");
        }
        return replay.positions(id, fromPly, limit);
    }
}
