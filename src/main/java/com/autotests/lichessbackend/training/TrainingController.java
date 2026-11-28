package com.autotests.lichessbackend.training;

import com.autotests.lichessbackend.entity.User;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/me/training")
@RequiredArgsConstructor
public class TrainingController {
    public record Start(@NotNull UUID analysisJobId, Integer ply) {}
    public record Submit(@NotNull UUID requestId, @NotNull @Pattern(regexp = "[a-h][1-8][a-h][1-8][qrbn]?") String move) {}
    private final TrainingStore store;
    private final TrainingService training;

    @PostMapping("/exercises")
    public TrainingStore.Exercise start(@AuthenticationPrincipal User user, @Valid @RequestBody Start request) {
        return store.start(user.getId(), request.analysisJobId(), request.ply());
    }

    @GetMapping("/exercises/{id}")
    public TrainingStore.Exercise get(@AuthenticationPrincipal User user, @PathVariable UUID id) { return store.exercise(user.getId(), id); }

    @PostMapping("/exercises/{id}/next")
    public TrainingStore.Exercise next(@AuthenticationPrincipal User user, @PathVariable UUID id) { return store.next(user.getId(), id); }

    @PostMapping("/exercises/{id}/attempts")
    public ResponseEntity<TrainingStore.Attempt> submit(@AuthenticationPrincipal User user, @PathVariable UUID id, @Valid @RequestBody Submit request) {
        var attempt = training.submit(user.getId(), id, request.requestId(), request.move());
        return attempt.status().equals("CHECKING") ? ResponseEntity.accepted().body(attempt) : ResponseEntity.ok(attempt);
    }

    @GetMapping("/attempts/{id}")
    public TrainingStore.Attempt attempt(@AuthenticationPrincipal User user, @PathVariable UUID id) { return store.attempt(user.getId(), id); }
}
