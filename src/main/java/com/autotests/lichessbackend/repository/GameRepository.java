package com.autotests.lichessbackend.repository;


import com.autotests.lichessbackend.entity.Game;
import com.autotests.lichessbackend.entity.Player;
import com.autotests.lichessbackend.repository.projection.GameResultCount;
import com.autotests.lichessbackend.repository.projection.OpeningCount;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Set;

public interface GameRepository extends JpaRepository<Game, Long> {
    org.springframework.data.domain.Page<Game> findByPlayerId(Long playerId, Pageable pageable);
    boolean existsByIdAndPlayerId(Long id, Long playerId);
    boolean existsByPlayerAndLichessGameId(Player player, String lichessGameId);
    boolean existsByLichessGameId(String lichessGameId);
    List<Game> findAllByPlayer(Player player);
    long countByPlayer(Player player);
    List<Game> findByPlayerAndLichessGameIdIn(Player player, Collection<String> ids);

    @Query("select g.lichessGameId from Game g where g.player = :player and g.lichessGameId in :ids")
    Set<String> findExistingIds(@Param("player") Player player, @Param("ids") Collection<String> ids);

    @Query("""
            select new com.autotests.lichessbackend.repository.projection.GameResultCount(g.result, count(g))
            from Game g where g.player = :player group by g.result
            """)
    List<GameResultCount> countResults(@Param("player") Player player);

    @Query(value = """
            select normalized.name as name, count(*) as total
            from (
                select case when opening_name is null or regexp_replace(opening_name, :blankPattern, '') = ''
                            then 'Unknown opening' else opening_name end as name
                from games where player_id = :playerId
            ) normalized
            group by normalized.name
            order by count(*) desc, normalized.name asc
            """, nativeQuery = true)
    List<OpeningCount> findTopOpenings(@Param("playerId") Long playerId,
                                      @Param("blankPattern") String blankPattern, Pageable pageable);
}
