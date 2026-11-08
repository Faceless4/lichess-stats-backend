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
    @InjectMocks GameService service;

    @Test
    void returnsExistingGame() {
        Game game = new Game();
        when(games.findById(1L)).thenReturn(Optional.of(game));
        assertSame(game, service.getGameById(1L));
    }

    @Test
    void rejectsUnknownGame() {
        assertThrows(NotFoundException.class, () -> service.getGameById(1L));
    }

    @Test
    void savesGameWithItsPlayerAndResult() {
        Player player = new Player();
        AddGameDto dto = new AddGameDto();
        dto.setPlayerId(1L);
        dto.setLichessGameId("game1234");
        dto.setOpponentUsername("opponent");
        dto.setResult(GameResult.WIN);
        when(players.findById(1L)).thenReturn(Optional.of(player));
        when(games.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        Game result = service.addGame(dto);
        assertAll(() -> assertSame(player, result.getPlayer()),
                () -> assertEquals(GameResult.WIN, result.getResult()),
                () -> assertEquals("game1234", result.getLichessGameId()));
    }

    @Test
    void doesNotSaveGameForUnknownPlayer() {
        AddGameDto dto = new AddGameDto();
        dto.setPlayerId(9L);
        assertThrows(NotFoundException.class, () -> service.addGame(dto));
        verifyNoInteractions(games);
    }
}
