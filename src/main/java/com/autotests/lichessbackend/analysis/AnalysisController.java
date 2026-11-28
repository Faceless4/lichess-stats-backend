package com.autotests.lichessbackend.analysis;

import com.autotests.lichessbackend.entity.User;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/me")
@RequiredArgsConstructor
public class AnalysisController {
    private final AnalysisJobService jobs;

    @PostMapping("/games/{gameId}/analysis")
    public ResponseEntity<AnalysisJob> enqueue(@AuthenticationPrincipal User user, @PathVariable long gameId) {
        var job = jobs.enqueue(user.getId(), gameId);
        var response = job.status() == AnalysisJob.Status.SUCCEEDED ? ResponseEntity.ok() : ResponseEntity.accepted();
        return response.location(URI.create("/api/me/analysis-jobs/" + job.id())).body(job);
    }

    @GetMapping("/analysis-jobs")
    public List<AnalysisJob> recent(@AuthenticationPrincipal User user) { return jobs.recent(user.getId()); }

    @GetMapping("/analysis-jobs/{id}")
    public AnalysisJob get(@AuthenticationPrincipal User user, @PathVariable UUID id) { return jobs.get(user.getId(), id); }

    @DeleteMapping("/analysis-jobs/{id}")
    public AnalysisJob cancel(@AuthenticationPrincipal User user, @PathVariable UUID id) { return jobs.cancel(user.getId(), id); }

    @GetMapping("/analysis-jobs/{id}/moves")
    public AnalysisJobService.MovePage moves(@AuthenticationPrincipal User user, @PathVariable UUID id,
            @RequestParam(defaultValue = "true") boolean weakOnly, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        return jobs.moves(user.getId(), id, weakOnly, page, size);
    }
}
