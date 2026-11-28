package com.autotests.lichessbackend.service;

import com.autotests.lichessbackend.support.PostgresTestDatabase;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class RegistrationGateTest {
    @Test
    void firstAccountPolicySerializesConcurrentRegistrations() throws Exception {
        var db = PostgresTestDatabase.isolatedSchema();
        db.flyway().placeholders(java.util.Map.of("legacyPlayerTimeZone", "Europe/Vilnius",
                "legacyGameTimeZone", "Europe/Vilnius", "legacyTimestampOffsets", "")).load().migrate();
        var dataSource = new DriverManagerDataSource(db.url() + "?currentSchema=" + db.schema(), db.username(), db.password());
        var jdbc = new JdbcTemplate(dataSource);
        var transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        var gate = new RegistrationGate(jdbc, RegistrationGate.Mode.FIRST_USER);
        var start = new CountDownLatch(1);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var attempts = java.util.stream.IntStream.range(0, 2).mapToObj(i -> executor.submit(() -> {
                assertTrue(start.await(5, TimeUnit.SECONDS));
                try {
                    transaction.executeWithoutResult(status -> {
                        gate.check();
                        jdbc.update("INSERT INTO _user(username, password, role) VALUES (?, 'hash', 'USER')", "first-" + i);
                    });
                    return true;
                } catch (AccessDeniedException closed) {
                    return false;
                }
            })).toList();
            start.countDown();
            int successful = 0;
            for (var attempt : attempts) if (attempt.get(10, TimeUnit.SECONDS)) successful++;
            assertEquals(1, successful);
        }
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM _user", Integer.class));
        assertThrows(AccessDeniedException.class, () -> new RegistrationGate(jdbc, RegistrationGate.Mode.CLOSED).check());
    }
}
