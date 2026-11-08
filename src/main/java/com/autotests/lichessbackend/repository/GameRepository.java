package com.autotests.lichessbackend.repository;


import com.autotests.lichessbackend.entity.Game;
import com.autotests.lichessbackend.entity.Player;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface GameRepository extends JpaRepository<Game, Long> {
    boolean existsByPlayerAndLichessGameId(Player player, String lichessGameId);
    boolean existsByLichessGameId(String lichessGameId);
    List<Game> findAllByPlayer(Player player);
    long countByPlayer(Player player);
}
