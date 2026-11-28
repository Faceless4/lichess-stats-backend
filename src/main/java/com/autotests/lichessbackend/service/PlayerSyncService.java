package com.autotests.lichessbackend.service;

import com.autotests.lichessbackend.dto.SyncResponseDto;
import com.autotests.lichessbackend.exception.SyncException;
import com.autotests.lichessbackend.exception.SyncUnavailableException;
import com.autotests.lichessbackend.util.PlayerUsername;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Service
public class PlayerSyncService {
    private final LichessClient lichessClient;
    private final PlayerGameImportService importService;
    private final int maxGames;
    private final LichessRequestGate requestGate;
    private final Duration joinTimeout;
    private final ConcurrentMap<String, CompletableFuture<SyncResponseDto>> inFlight = new ConcurrentHashMap<>();

    public PlayerSyncService(LichessClient lichessClient, PlayerGameImportService importService,
                             LichessRequestGate requestGate,
                             @Value("${lichess.sync.max-games:30}") int maxGames,
                             @Value("${lichess.sync.join-timeout:90s}") Duration joinTimeout) {
        if (maxGames <= 0 || maxGames > 500 || joinTimeout.isNegative() || joinTimeout.isZero()) {
            throw new IllegalArgumentException("Maximum number of games and sync join timeout must be positive");
        }
        this.lichessClient = lichessClient;
        this.importService = importService;
        this.maxGames = maxGames;
        this.requestGate = requestGate;
        this.joinTimeout = joinTimeout;
    }

    public SyncResponseDto syncPlayerGames(String username) {
        String canonical = PlayerUsername.canonical(username);
        var completion = new CompletableFuture<SyncResponseDto>();
        var existing = inFlight.putIfAbsent(canonical, completion);
        if (existing != null) {
            return await(existing);
        }
        try {
            var games = requestGate.execute(() -> lichessClient.fetchGamesByUsername(username, maxGames));
            var result = importService.storeGames(username, games);
            completion.complete(result);
            return result;
        } catch (RuntimeException | Error exception) {
            completion.completeExceptionally(exception);
            throw exception;
        } finally {
            inFlight.remove(canonical, completion);
        }
    }

    private SyncResponseDto await(CompletableFuture<SyncResponseDto> completion) {
        try {
            return completion.get(joinTimeout.toNanos(), TimeUnit.NANOSECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new SyncUnavailableException("Waiting for synchronization was interrupted.", Instant.now().plusSeconds(1));
        } catch (TimeoutException timeout) {
            throw new SyncUnavailableException("Synchronization is still running. Please retry shortly.", Instant.now().plusSeconds(1));
        } catch (ExecutionException failed) {
            if (failed.getCause() instanceof RuntimeException exception) {
                throw exception;
            }
            if (failed.getCause() instanceof Error error) {
                throw error;
            }
            throw new SyncException("Synchronization failed", failed.getCause());
        }
    }
}
