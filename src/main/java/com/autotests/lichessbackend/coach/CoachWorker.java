package com.autotests.lichessbackend.coach;

import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.*;

@Component
@ConditionalOnProperty(name = "coach.worker-enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
@Slf4j
public class CoachWorker {
    private final CoachService jobs;
    private final CoachGateway gateway;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private Future<?> running;

    @Scheduled(fixedDelay = 1000)
    public synchronized void tick() {
        if (running != null && !running.isDone()) return;
        jobs.claim().ifPresent(claim -> running = executor.submit(() -> {
            try { jobs.complete(claim, gateway.explain(claim.factsJson())); }
            catch (RuntimeException failure) {
                if (!Thread.currentThread().isInterrupted()) {
                    String message = failure instanceof CoachUnavailableException ? failure.getMessage() : "Не удалось сформировать объяснение Codex.";
                    log.warn("Coach explanation {} failed: {}", claim.id(), message);
                    jobs.fail(claim, message);
                }
            }
        }));
    }

    @PreDestroy public synchronized void stop() { if (running != null) running.cancel(true); executor.shutdownNow(); }
}
