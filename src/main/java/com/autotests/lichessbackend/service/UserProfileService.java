package com.autotests.lichessbackend.service;

import com.autotests.lichessbackend.entity.Player;
import com.autotests.lichessbackend.exception.NotFoundException;
import com.autotests.lichessbackend.exception.ConflictException;
import com.autotests.lichessbackend.repository.PlayerRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;

@Service
@RequiredArgsConstructor
public class UserProfileService {
    public record Profile(Long playerId, String username, boolean ownershipVerified, Instant linkedAt) {}

    private final JdbcTemplate jdbc;
    private final PlayerRepository players;
    private final PlayerWriteLock writeLock;

    @Transactional(readOnly = true)
    public Profile get(long userId) {
        return jdbc.query("""
                SELECT p.id, p.username, up.created_at FROM user_profiles up
                JOIN players p ON p.id = up.player_id WHERE up.user_id = ?
                """, (rs, row) -> new Profile(rs.getLong("id"), rs.getString("username"), false,
                rs.getObject("created_at", OffsetDateTime.class).toInstant()), userId)
                .stream().findFirst().orElseThrow(() -> new NotFoundException("Link your Lichess profile first"));
    }

    @Transactional
    public Profile link(long userId, String username) {
        lockUser(userId);
        if (Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM sync_jobs WHERE owner_id = ? AND status IN ('PENDING','RUNNING','RETRY_WAIT'))
                  OR EXISTS(SELECT 1 FROM analysis_jobs WHERE owner_id = ? AND status IN ('PENDING','RUNNING'))
                """, Boolean.class, userId, userId))) {
            throw new ConflictException("Finish or cancel active jobs before changing your profile");
        }
        writeLock.acquire(username);
        Player player = players.findByUsernameIgnoreCase(username).orElseGet(() -> {
            var created = new Player();
            created.setUsername(username);
            return players.saveAndFlush(created);
        });
        jdbc.update("""
                INSERT INTO user_profiles(user_id, player_id) VALUES (?, ?)
                ON CONFLICT (user_id) DO UPDATE SET player_id = excluded.player_id, updated_at = CURRENT_TIMESTAMP
                """, userId, player.getId());
        return get(userId);
    }

    /** Serialize profile changes with job submission for the same account. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockUser(long userId) {
        if (jdbc.query("SELECT id FROM _user WHERE id = ? FOR UPDATE", (rs, row) -> rs.getLong(1), userId).isEmpty()) {
            throw new NotFoundException("Account not found");
        }
    }
}
