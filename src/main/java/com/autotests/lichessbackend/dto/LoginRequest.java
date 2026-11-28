package com.autotests.lichessbackend.dto;

import jakarta.validation.constraints.NotBlank;
import com.autotests.lichessbackend.validation.Utf8Size;

public record LoginRequest(@NotBlank String username, @NotBlank @Utf8Size(max = 72) String password) {}
