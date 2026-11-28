package com.autotests.lichessbackend.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
public class RegistrationGate {
    public enum Mode { FIRST_USER, OPEN, CLOSED }

    private final JdbcTemplate jdbc;
    private final Mode mode;

    public RegistrationGate(JdbcTemplate jdbc,
            @Value("${application.registration.mode:FIRST_USER}") Mode mode) {
        this.jdbc = jdbc;
        this.mode = mode;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void check() {
        if (mode == Mode.OPEN) return;
        if (mode == Mode.CLOSED) throw new AccessDeniedException("Registration is closed");
        jdbc.queryForObject("SELECT id FROM registration_gate WHERE id = 1 FOR UPDATE", Integer.class);
        if (jdbc.queryForObject("SELECT count(*) FROM _user", Long.class) != 0) {
            throw new AccessDeniedException("Registration is closed after the first account");
        }
    }
}
