package com.autotests.lichessbackend.sync;

import com.autotests.lichessbackend.exception.NotFoundException;
import com.autotests.lichessbackend.exception.SyncException;
import com.autotests.lichessbackend.exception.SyncUnavailableException;
import com.autotests.lichessbackend.service.LichessClient;
import com.autotests.lichessbackend.service.LichessRequestGate;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

@Component
@ConditionalOnProperty(name = "lichess.sync.worker-enabled", havingValue = "true", matchIfMissing = true)
@Slf4j
public class SyncJobWorker {
    private record Running(SyncJobService.Claim claim, Future<?> future, AtomicBoolean entered,
                           AtomicBoolean completed, long startedNanos) {}

    private final SyncJobService jobs;
    private final LichessClient client;
    private final LichessRequestGate gate;
    private final int maxGames;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private Running running;

    public SyncJobWorker(SyncJobService jobs, LichessClient client, LichessRequestGate gate,
                         @Value("${lichess.sync.max-games:30}") int maxGames) {
        if (maxGames < 1 || maxGames > 500) throw new IllegalArgumentException("Sync limit must be between 1 and 500");
        this.jobs = jobs;
        this.client = client;
        this.gate = gate;
        this.maxGames = maxGames;
    }

    @Scheduled(fixedDelay = 1000)
    public synchronized void tick() {
        if (running != null && running.completed().get()) running = null;
        if (running != null) {
            if (!jobs.isCurrent(running.claim()) && running.entered().get()) running.future().cancel(true);
            else if (System.nanoTime() - running.startedNanos() > java.time.Duration.ofSeconds(90).toNanos()) {
                jobs.fail(running.claim(), "Synchronization exceeded its 90-second execution limit", null);
                running.future().cancel(true);
            }
            return;
        }
        jobs.claim().ifPresent(claim -> {
            var completed = new AtomicBoolean();
            var entered = new AtomicBoolean();
            var future = executor.submit(() -> {
                entered.set(true);
                try {
                    if (!jobs.isCurrent(claim)) return;
                    var games = gate.execute(() -> client.fetchGamesByUsername(claim.username(), maxGames));
                    jobs.complete(claim, games);
                } catch (SyncUnavailableException retry) {
                    jobs.fail(claim, "Lichess temporarily unavailable; waiting before retry", retry.retryAt());
                } catch (NotFoundException missing) {
                    jobs.fail(claim, "Lichess account does not exist", null);
                } catch (SyncException invalid) {
                    log.warn("Sync job {} rejected upstream data", claim.id(), invalid);
                    jobs.fail(claim, "Could not import valid Lichess games; see application log", null);
                } catch (RuntimeException failure) {
                    log.error("Sync job {} failed", claim.id(), failure);
                    jobs.fail(claim, "Synchronization failed; see application log", null);
                } finally {
                    completed.set(true);
                }
            });
            running = new Running(claim, future, entered, completed, System.nanoTime());
        });
    }

    @PreDestroy
    public synchronized void stop() {
        if (running != null) running.future().cancel(true);
        executor.shutdownNow();
        // An interrupted process leaves its lease in PostgreSQL for bounded recovery on restart.
    }
}
