package com.autotests.lichessbackend.dto;

import com.autotests.lichessbackend.util.GameResult;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AddGameDtoTest {
    @Test
    void validatesRequiredFieldsAndPositivePlayerId() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            var dto = new AddGameDto();
            assertEquals(4, validator.validate(dto).size());
            dto.setLichessGameId("game1234");
            dto.setOpponentUsername("opponent");
            dto.setResult(GameResult.DRAW);
            dto.setPlayerId(-1L);
            assertEquals(1, validator.validate(dto).size());
            dto.setPlayerId(1L);
            assertTrue(validator.validate(dto).isEmpty());
            dto.setOpeningName("x".repeat(256));
            dto.setSpeed("x".repeat(256));
            assertEquals(2, validator.validate(dto).size());
        }
    }
}
