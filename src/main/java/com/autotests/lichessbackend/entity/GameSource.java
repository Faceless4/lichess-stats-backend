package com.autotests.lichessbackend.entity;

import jakarta.persistence.*;
import lombok.Getter;

import java.time.Instant;

@Entity
@Table(name = "game_sources")
@Getter
public class GameSource {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    private String lichessGameId;
    private String contentHash;
    private String whiteName;
    private String blackName;
    private String variant;
    private String initialFen;
    @Column(columnDefinition = "text") private String sanMoves;
    @Column(columnDefinition = "text") private String uciMoves;
    @Column(columnDefinition = "text") private String pgn;
    private String status;
    private String winner;
    private Instant playedAt;
    private Instant importedAt;
    private boolean replayable;

    public String key() { return lichessGameId + ":" + contentHash; }
}
