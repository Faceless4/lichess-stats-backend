package com.autotests.lichessbackend.controller;

import com.autotests.lichessbackend.service.PlayerService;
import com.autotests.lichessbackend.service.StatsService;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

@Controller
public class PageController {
    private final PlayerService playerService;
    private final StatsService statsService;

    public PageController(PlayerService playerService, StatsService statsService) {
        this.playerService = playerService;
        this.statsService = statsService;
    }

    @GetMapping("/players-page")
    public String playersPage(Model model, Pageable pageable) {
        model.addAttribute("players", playerService.getAllPlayers(pageable));
        return "players";
    }

    @GetMapping("/players-page/{username}/stats")
    public String playerStats(@PathVariable String username, Model model) {
        model.addAttribute("stats", statsService.getStats(username));
        return "player-stats";
    }
}
