package com.autotests.lichessbackend.entity;

import com.autotests.lichessbackend.util.GameResult;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

@Entity
@Table(name = "games", uniqueConstraints = @UniqueConstraint(
        name = "uq_games_player_lichess", columnNames = {"player_id", "lichess_game_id"}))
@Getter
@Setter
public class Game {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String lichessGameId;

    @Column(nullable = false)
    private String opponentUsername;

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    private GameResult result;

    private String openingName;
    private String speed;
    private Boolean rated;
    private Instant playedAt;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "source_id")
    private GameSource source;
    @Enumerated(EnumType.STRING)
    private com.autotests.lichessbackend.util.PlayerColor playerColor;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "player_id", nullable = false)
    private Player player;
}
