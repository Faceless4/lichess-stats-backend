package com.autotests.lichessbackend.service;

import com.autotests.lichessbackend.dto.*;
import com.autotests.lichessbackend.entity.User;
import com.autotests.lichessbackend.exception.ConflictException;
import com.autotests.lichessbackend.repository.UserRepository;
import com.autotests.lichessbackend.util.Role;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {
    @Mock UserRepository users;
    @Mock PasswordEncoder encoder;
    @Mock JwtService jwt;
    @Mock AuthenticationManager authenticationManager;
    @Mock RegistrationGate registrationGate;
    @InjectMocks AuthService service;

    @Test
    void registersOnlyRegularUsersWithEncodedPasswords() {
        when(encoder.encode("password")).thenReturn("hash");
        when(users.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(jwt.generateToken(any())).thenReturn("token");
        assertEquals("token", service.register(new RegisterRequest("alice", "password")).token());
        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(users).saveAndFlush(saved.capture());
        assertAll(() -> assertEquals(Role.USER, saved.getValue().getRole()),
                () -> assertEquals("hash", saved.getValue().getPassword()),
                () -> assertEquals("alice", saved.getValue().getUsername()));
    }

    @Test
    void rejectsDuplicateUsernameBeforeSavingOrIssuingToken() {
        when(users.findByUsername("alice")).thenReturn(Optional.of(new User()));
        assertThrows(ConflictException.class,
                () -> service.register(new RegisterRequest("alice", "password")));
        verify(users, never()).saveAndFlush(any());
        verifyNoInteractions(encoder, jwt);
    }

    @Test
    void concurrentDuplicateRegistrationDoesNotIssueToken() {
        when(encoder.encode("password")).thenReturn("hash");
        when(users.saveAndFlush(any())).thenThrow(new org.springframework.dao.DataIntegrityViolationException("duplicate"));
        assertThrows(ConflictException.class,
                () -> service.register(new RegisterRequest("alice", "password")));
        verifyNoInteractions(jwt);
    }

    @Test
    void issuesTokenForAuthenticatedPrincipal() {
        User user = new User();
        user.setUsername("alice");
        when(authenticationManager.authenticate(any())).thenReturn(
                new UsernamePasswordAuthenticationToken(user, null, java.util.List.of()));
        when(jwt.generateToken(user)).thenReturn("token");
        assertEquals("token", service.login(new LoginRequest("alice", "password")).token());
        verifyNoInteractions(users);
    }

    @Test
    void doesNotIssueTokenForInvalidCredentials() {
        when(authenticationManager.authenticate(any())).thenThrow(new BadCredentialsException("bad"));
        assertThrows(BadCredentialsException.class,
                () -> service.login(new LoginRequest("alice", "wrong")));
        verifyNoInteractions(jwt, users);
    }
}
