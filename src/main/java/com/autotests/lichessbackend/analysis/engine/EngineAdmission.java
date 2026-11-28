package com.autotests.lichessbackend.analysis.engine;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** Analysis and interactive training share one bounded engine slot, including across processes. */
@Component
@RequiredArgsConstructor
public class EngineAdmission {
    private final JdbcTemplate jdbc;

    @Transactional
    public UUID acquire() {
        UUID holder = UUID.randomUUID();
        int count = jdbc.update("""
                UPDATE stockfish_slots SET holder = ?, lease_until = clock_timestamp() + INTERVAL '30 seconds'
                WHERE id = 1 AND (holder IS NULL OR lease_until <= clock_timestamp())
                """, holder);
        if (count != 1) throw new EngineBusyException();
        return holder;
    }

    @Transactional
    public void renew(UUID holder) {
        if (jdbc.update("""
                UPDATE stockfish_slots SET lease_until = clock_timestamp() + INTERVAL '30 seconds'
                WHERE id = 1 AND holder = ? AND lease_until > clock_timestamp()
                """, holder) != 1) throw new EngineException("Stockfish resource lease was lost");
    }

    @Transactional
    public void release(UUID holder) {
        jdbc.update("UPDATE stockfish_slots SET holder = NULL, lease_until = NULL WHERE id = 1 AND holder = ?", holder);
    }
}
