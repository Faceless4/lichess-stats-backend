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
        service = new PlayerSyncService(client, importer, 30);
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
}
