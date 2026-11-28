package com.autotests.lichessbackend.sync;

import com.autotests.lichessbackend.entity.User;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/me/sync-jobs")
@RequiredArgsConstructor
public class SyncJobController {
    private final SyncJobService jobs;

    @PostMapping
    public ResponseEntity<SyncJob> enqueue(@AuthenticationPrincipal User user) {
        return accepted(jobs.enqueue(user.getId(), null));
    }

    @GetMapping
    public List<SyncJob> recent(@AuthenticationPrincipal User user) { return jobs.recent(user.getId()); }

    @GetMapping("/{id}")
    public SyncJob get(@AuthenticationPrincipal User user, @PathVariable UUID id) { return jobs.get(user.getId(), id); }

    @DeleteMapping("/{id}")
    public SyncJob cancel(@AuthenticationPrincipal User user, @PathVariable UUID id) { return jobs.cancel(user.getId(), id); }

    public static ResponseEntity<SyncJob> accepted(SyncJob job) {
        return ResponseEntity.accepted().location(URI.create("/api/me/sync-jobs/" + job.id())).body(job);
    }
}
