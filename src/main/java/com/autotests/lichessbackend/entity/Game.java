package com.autotests.lichessbackend.entity;

import com.autotests.lichessbackend.util.GameResult;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Entity
@Table(name = "games")
@Getter
@Setter
public class Game {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String lichessGameId;

    @Column(nullable = false)
    private String opponentUsername;

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    private GameResult result;

    private String openingName;
    private String speed;
    private Boolean rated;
    private LocalDateTime playedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "player_id", nullable = false)
    private Player player;
}
