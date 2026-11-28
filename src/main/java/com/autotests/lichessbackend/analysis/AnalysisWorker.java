package com.autotests.lichessbackend.analysis;

import com.autotests.lichessbackend.analysis.engine.StockfishEngineFactory;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

@Component
@ConditionalOnProperty(name = "analysis.worker-enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
@Slf4j
public class AnalysisWorker {
    private record Running(AnalysisJobService.Claim claim, Future<?> future, AtomicBoolean entered, AtomicBoolean completed) {}
    private final AnalysisJobService jobs;
    private final StockfishEngineFactory engines;
    private final GameAnalyzer analyzer;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private Running running;

    @Scheduled(fixedDelay = 1000)
    public synchronized void tick() {
        if (running != null && running.completed().get()) running = null;
        if (running != null) {
            if (!jobs.renew(running.claim())) {
                // An expired lease must remain recoverable; only a true task deadline is terminal.
                jobs.expireDeadline(running.claim());
                if (running.entered().get()) running.future().cancel(true);
            }
            return;
        }
        jobs.claim().ifPresent(claim -> {
            var entered = new AtomicBoolean();
            var completed = new AtomicBoolean();
            var future = executor.submit(() -> {
                entered.set(true);
                try {
                    var work = jobs.work(claim);
                    if (!MoveQuality.RULE_VERSION.equals(work.job().ruleVersion())) {
                        throw new IllegalStateException("Analysis rules changed after submission; submit a new job");
                    }
                    try (var engine = engines.open(work.job().binaryHash(), work.job().limits())) {
                        if (!jobs.engineStarted(claim, engine.name())) return;
                        analyzer.analyze(work.input(), engine, work.completedPlies(), result -> {
                            if (!jobs.save(claim, result)) throw new CancellationException("Analysis lease was lost");
                        });
                        jobs.complete(claim);
                    }
                } catch (com.autotests.lichessbackend.analysis.engine.EngineBusyException busy) {
                    jobs.deferForTraining(claim);
                } catch (CancellationException cancelled) {
                    log.debug("Analysis job {} stopped", claim.id());
                } catch (RuntimeException failure) {
                    if (!Thread.currentThread().isInterrupted()) {
                        log.error("Analysis job {} failed", claim.id(), failure);
                        jobs.fail(claim, "Stockfish analysis failed; see application log and verify engine configuration");
                    }
                } finally { completed.set(true); }
            });
            running = new Running(claim, future, entered, completed);
        });
    }

    @PreDestroy
    public synchronized void stop() {
        if (running != null) running.future().cancel(true);
        executor.shutdownNow();
        // Saved moves remain durable; the next worker resumes after this attempt's lease expires.
    }
}
