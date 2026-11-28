package com.autotests.lichessbackend.service;

import com.autotests.lichessbackend.dto.PlayerStatsDto;
import com.autotests.lichessbackend.repository.GameRepository;
import com.autotests.lichessbackend.repository.projection.GameResultCount;
import com.autotests.lichessbackend.util.GameResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

import java.util.EnumMap;
import java.util.LinkedHashMap;

@Slf4j
@Service
public class StatsService {
    // Matches Java String.isBlank, including tabs and Unicode whitespace, on H2 and PostgreSQL.
    private static final String BLANK_OPENING_PATTERN = "^[" + "\t-\r"
            + "\u001C-\u0020\u1680\u2000-\u2006\u2008-\u200A\u2028\u2029\u205F\u3000" + "]*$";
    private static final PageRequest TOP_FIVE = PageRequest.of(0, 5);

    private final PlayerService playerService;
    private final GameRepository gameRepository;

    public StatsService(PlayerService playerService, GameRepository gameRepository) {
        this.playerService = playerService;
        this.gameRepository = gameRepository;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PlayerStatsDto getStats(String username) {
        var player = playerService.getPlayerEntity(username);
        var resultCounts = gameRepository.countResults(player);
        var results = new EnumMap<GameResult, Long>(GameResult.class);
        resultCounts.forEach(count -> results.put(count.result(), count.total()));
        long total = resultCounts.stream().mapToLong(GameResultCount::total).sum();
        var openings = new LinkedHashMap<String, Long>();
        gameRepository.findTopOpenings(player.getId(), BLANK_OPENING_PATTERN, TOP_FIVE)
                .forEach(opening -> openings.put(opening.getName(), opening.getTotal()));
        log.debug("Calculated statistics for player {}: {} games", username, total);
        return new PlayerStatsDto(player.getUsername(), total,
                results.getOrDefault(GameResult.WIN, 0L), results.getOrDefault(GameResult.LOSS, 0L),
                results.getOrDefault(GameResult.DRAW, 0L), openings);
    }
}
