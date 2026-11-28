package com.autotests.lichessbackend.service;

import com.autotests.lichessbackend.entity.User;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;

import java.util.Date;

import static org.junit.jupiter.api.Assertions.*;

class JwtServiceTest {
    private static final String SECRET = "dGVzdC1vbmx5LWtleS1uZXZlci11c2UtaW4tcHJvZHVjdGlvbg==";

    private JwtService service() {
        return new JwtService(SECRET, 60_000L);
    }

    @Test
    void invalidSecurityConfigurationFailsAtStartup() {
        assertThrows(IllegalArgumentException.class, () -> new JwtService(SECRET, 0));
        assertThrows(io.jsonwebtoken.security.WeakKeyException.class, () -> new JwtService("d2Vhaw==", 60_000L));
    }

    @Test
    void rejectsSignedTokenWithoutSubject() {
        String token = Jwts.builder().expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(SECRET))).compact();
        assertThrows(JwtException.class, () -> service().extractUsername(token));
    }

    @Test
    void rejectsSignedTokenWithoutExpiration() {
        String token = Jwts.builder().subject("alice")
                .signWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(SECRET))).compact();
        var user = new User();
        user.setUsername("alice");
        assertThrows(JwtException.class, () -> service().isTokenValid(token, user));
    }
}
