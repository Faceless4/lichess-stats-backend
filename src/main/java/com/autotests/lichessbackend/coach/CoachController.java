package com.autotests.lichessbackend.coach;

import com.autotests.lichessbackend.entity.User;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.UUID;

@RestController
@RequestMapping("/api/me/training")
@RequiredArgsConstructor
public class CoachController {
    private final CoachService coach;

    @PostMapping("/attempts/{id}/explanation")
    public ResponseEntity<CoachService.Explanation> request(@AuthenticationPrincipal User user, @PathVariable UUID id) {
        var explanation = coach.request(user.getId(), id);
        var response = explanation.status().equals("PENDING") || explanation.status().equals("RUNNING")
                ? ResponseEntity.accepted() : ResponseEntity.ok();
        return response.location(URI.create("/api/me/training/explanations/" + explanation.id())).body(explanation);
    }
    @GetMapping("/explanations/{id}")
    public CoachService.Explanation get(@AuthenticationPrincipal User user, @PathVariable UUID id) { return coach.get(user.getId(), id); }
    @PostMapping("/explanations/{id}/retry")
    public CoachService.Explanation retry(@AuthenticationPrincipal User user, @PathVariable UUID id) { return coach.retry(user.getId(), id); }
}
