package com.autotests.lichessbackend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Pattern;
import com.autotests.lichessbackend.util.PlayerUsername;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class AddPlayerDto {

    @NotBlank(message = "Username is required")
    @Size(min = 2, max = 30,
            message = "Username must be between 2 and 30 characters")
    @Pattern(regexp = PlayerUsername.PATTERN, message = "Invalid Lichess username")
    private String username;
}
