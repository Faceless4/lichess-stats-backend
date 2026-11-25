package com.autotests.lichessbackend.service;

import com.autotests.lichessbackend.util.PlayerUsername;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Database locks also coordinate writers in different application instances. */
@Component
public class PlayerWriteLock {
    private final EntityManager entityManager;
    public PlayerWriteLock(EntityManager entityManager) { this.entityManager = entityManager; }

    @Transactional(propagation = Propagation.MANDATORY)
    public void acquire(String username) {
        int bucket = Math.floorMod(PlayerUsername.canonical(username).hashCode(), 64);
        entityManager.createNativeQuery("SELECT id FROM player_write_locks WHERE id = :id FOR UPDATE")
                .setParameter("id", bucket).getSingleResult();
    }
}
