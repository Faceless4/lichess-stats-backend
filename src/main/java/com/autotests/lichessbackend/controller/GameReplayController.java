package com.autotests.lichessbackend.controller;

import com.autotests.lichessbackend.service.GameReplayService;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/games")
public class GameReplayController {
    private final GameReplayService replay;

    public GameReplayController(GameReplayService replay) { this.replay = replay; }

    @GetMapping("/{id}/positions")
    public GameReplayService.ReplayPage positions(@PathVariable Long id,
            @RequestParam(defaultValue = "0") int fromPly, @RequestParam(defaultValue = "100") int limit) {
        return replay.positions(id, fromPly, limit);
    }
}
