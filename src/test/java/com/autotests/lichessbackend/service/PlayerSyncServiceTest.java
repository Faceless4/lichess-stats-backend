package com.autotests.lichessbackend.service;

import com.autotests.lichessbackend.dto.*;
import com.autotests.lichessbackend.exception.SyncException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PlayerSyncServiceTest {
    @Mock LichessClient client;
    @Mock PlayerGameImportService importer;
    PlayerSyncService service;

    @org.junit.jupiter.api.BeforeEach
    void setUp() {
        service = new PlayerSyncService(client, importer,
                new LichessRequestGate(java.time.Clock.systemUTC(), 0, java.time.Duration.ZERO),
                30, java.time.Duration.ofSeconds(90));
    }

    @Test
    void fetchesBeforeImporting() {
        List<LichessGameDto> games = List.of();
        SyncResponseDto response = new SyncResponseDto("alice", 0, 0);
        when(client.fetchGamesByUsername("alice", 30)).thenReturn(games);
        when(importer.storeGames("alice", games)).thenReturn(response);
        assertSame(response, service.syncPlayerGames("alice"));
        var order = inOrder(client, importer);
        order.verify(client).fetchGamesByUsername("alice", 30);
        order.verify(importer).storeGames("alice", games);
    }

    @Test
    void doesNotWriteWhenRemoteRequestFails() {
        when(client.fetchGamesByUsername("alice", 30)).thenThrow(new SyncException("failed", new RuntimeException()));
        assertThrows(SyncException.class, () -> service.syncPlayerGames("alice"));
        verifyNoInteractions(importer);
    }

    @Test
    void simultaneousCaseVariantsShareTheSameFetchAndImport() throws Exception {
        var entered = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        var followerThread = new java.util.concurrent.atomic.AtomicReference<Thread>();
        var response = new SyncResponseDto("Alice", 1, 1);
        when(client.fetchGamesByUsername("Alice", 30)).thenAnswer(invocation -> {
            entered.countDown();
            assertTrue(release.await(5, java.util.concurrent.TimeUnit.SECONDS));
            return List.of();
        });
        when(importer.storeGames("Alice", List.of())).thenReturn(response);
        try (var executor = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> service.syncPlayerGames("Alice"));
            try {
                assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS));
                var second = executor.submit(() -> {
                    followerThread.set(Thread.currentThread());
                    return service.syncPlayerGames("ALICE");
                });
                org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(3)).until(() ->
                        followerThread.get() != null && followerThread.get().getState() == Thread.State.TIMED_WAITING);
                release.countDown();
                assertSame(response, first.get(5, java.util.concurrent.TimeUnit.SECONDS));
                assertSame(response, second.get(5, java.util.concurrent.TimeUnit.SECONDS));
            } finally {
                release.countDown();
            }
        }
        verify(client, times(1)).fetchGamesByUsername(anyString(), anyInt());
        verify(importer, times(1)).storeGames(anyString(), anyList());
    }

    @Test
    void timedOutWaiterDoesNotCancelTheRunningSynchronization() throws Exception {
        service = new PlayerSyncService(client, importer,
                new LichessRequestGate(java.time.Clock.systemUTC(), 0, java.time.Duration.ZERO),
                30, java.time.Duration.ofMillis(10));
        var entered = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        var response = new SyncResponseDto("alice", 0, 0);
        when(client.fetchGamesByUsername("alice", 30)).thenAnswer(invocation -> {
            entered.countDown();
            assertTrue(release.await(5, java.util.concurrent.TimeUnit.SECONDS));
            return List.of();
        });
        when(importer.storeGames("alice", List.of())).thenReturn(response);
        try (var executor = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            var first = executor.submit(() -> service.syncPlayerGames("alice"));
            try {
                assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS));
                assertThrows(com.autotests.lichessbackend.exception.SyncUnavailableException.class,
                        () -> service.syncPlayerGames("ALICE"));
            } finally {
                release.countDown();
            }
            assertSame(response, first.get(5, java.util.concurrent.TimeUnit.SECONDS));
        }
        verify(client, times(1)).fetchGamesByUsername(anyString(), anyInt());
    }

    @Test
    void failedSynchronizationCanBeRetriedByALaterRequest() {
        when(client.fetchGamesByUsername("alice", 30)).thenThrow(new SyncException("failed")).thenReturn(List.of());
        var response = new SyncResponseDto("alice", 0, 0);
        when(importer.storeGames("alice", List.of())).thenReturn(response);
        assertThrows(SyncException.class, () -> service.syncPlayerGames("alice"));
        assertSame(response, service.syncPlayerGames("alice"));
    }
}
