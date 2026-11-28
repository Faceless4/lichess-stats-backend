package com.autotests.lichessbackend.entity;


import com.autotests.lichessbackend.util.PlayerUsername;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "players")
@Getter
@Setter
public class Player {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String username;

    @Column(nullable = false, unique = true)
    private String canonicalUsername;

    private Instant createdAt;
    private Instant updatedAt;

    @OneToMany(mappedBy = "player", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<Game> games = new ArrayList<>();

    @PrePersist
    public void onCreate() {
        canonicalUsername = PlayerUsername.canonical(username);
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    public void onUpdate() {
        canonicalUsername = PlayerUsername.canonical(username);
        updatedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    }
}
