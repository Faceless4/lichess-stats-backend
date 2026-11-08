package com.autotests.lichessbackend.controller;
import com.autotests.lichessbackend.dto.AuthResponse;
import com.autotests.lichessbackend.dto.LoginRequest;
import com.autotests.lichessbackend.dto.RegisterRequest;
import com.autotests.lichessbackend.service.AuthService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/register")
    public AuthResponse register(@Valid @RequestBody RegisterRequest request) {
        return authService.register(request);
    }

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest request) {
        return authService.login(request);
    }
}
