package com.autotests.lichessbackend.repository;


import com.autotests.lichessbackend.entity.Player;
import com.autotests.lichessbackend.dto.PlayerResponseDto;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import com.autotests.lichessbackend.util.PlayerUsername;

public interface PlayerRepository extends JpaRepository<Player, Long> {
    @Query(value = """
            select new com.autotests.lichessbackend.dto.PlayerResponseDto(
                p.id, p.username, count(g), p.createdAt, p.updatedAt)
            from Player p left join p.games g
            group by p.id, p.username, p.createdAt, p.updatedAt
            """, countQuery = "select count(p) from Player p")
    Page<PlayerResponseDto> findResponses(Pageable pageable);

    Optional<Player> findByCanonicalUsername(String canonicalUsername);

    default Optional<Player> findByUsernameIgnoreCase(String username) {
        return findByCanonicalUsername(PlayerUsername.canonical(username));
    }
}
