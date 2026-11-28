package com.autotests.lichessbackend.service;

import com.autotests.lichessbackend.dto.AddGameDto;
import com.autotests.lichessbackend.entity.Game;
import com.autotests.lichessbackend.entity.Player;
import com.autotests.lichessbackend.exception.NotFoundException;
import com.autotests.lichessbackend.repository.GameRepository;
import com.autotests.lichessbackend.repository.PlayerRepository;
import com.autotests.lichessbackend.util.GameResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class GameServiceTest {
    @Mock GameRepository games;
    @Mock PlayerRepository players;
    @Mock PlayerWriteLock writeLock;
    @InjectMocks GameService service;

    @Test
    void returnsExistingGame() {
        Game game = new Game();
        Player player = new Player();
        player.setId(2L);
        game.setPlayer(player);
        game.setId(1L);
        when(games.findById(1L)).thenReturn(Optional.of(game));
        assertEquals(1L, service.getGameById(1L).id());
        assertEquals(2L, service.getGameById(1L).playerId());
    }

    @Test
    void rejectsUnknownGame() {
        assertThrows(NotFoundException.class, () -> service.getGameById(1L));
    }

    @Test
    void savesGameWithItsPlayerAndResult() {
        Player player = new Player();
        player.setId(1L);
        player.setUsername("alice");
        AddGameDto dto = new AddGameDto();
        dto.setPlayerId(1L);
        dto.setLichessGameId("game1234");
        dto.setOpponentUsername("opponent");
        dto.setResult(GameResult.WIN);
        dto.setOpeningName("Italian");
        dto.setSpeed("blitz");
        dto.setRated(true);
        dto.setPlayedAt(java.time.Instant.parse("2026-01-02T12:30:00Z"));
        when(players.findById(1L)).thenReturn(Optional.of(player));
        when(games.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        var result = service.addGame(dto);
        assertAll(() -> assertEquals(player.getId(), result.playerId()),
                () -> assertEquals(GameResult.WIN, result.result()),
                () -> assertEquals("game1234", result.lichessGameId()),
                () -> assertEquals("opponent", result.opponentUsername()),
                () -> assertEquals("Italian", result.openingName()),
                () -> assertEquals("blitz", result.speed()),
                () -> assertEquals(true, result.rated()),
                () -> assertEquals(dto.getPlayedAt(), result.playedAt()));
    }

    @Test
    void doesNotSaveGameForUnknownPlayer() {
        AddGameDto dto = new AddGameDto();
        dto.setPlayerId(9L);
        assertThrows(NotFoundException.class, () -> service.addGame(dto));
        verifyNoInteractions(games);
    }
}
