package com.autotests.lichessbackend.service;

import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.util.Locale;

/** Database locks also coordinate writers in different application instances. */
@Component
public class PlayerWriteLock {
    private final EntityManager entityManager;
    public PlayerWriteLock(EntityManager entityManager) { this.entityManager = entityManager; }

    @Transactional(propagation = Propagation.MANDATORY)
    public void acquire(String username) {
        int bucket = Math.floorMod(username.toLowerCase(Locale.ROOT).hashCode(), 64);
        entityManager.createNativeQuery("SELECT id FROM player_write_locks WHERE id = :id FOR UPDATE")
                .setParameter("id", bucket).getSingleResult();
    }
}
