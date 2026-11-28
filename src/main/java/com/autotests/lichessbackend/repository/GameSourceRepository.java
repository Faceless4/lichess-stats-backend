package com.autotests.lichessbackend.repository;

import com.autotests.lichessbackend.entity.GameSource;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface GameSourceRepository extends JpaRepository<GameSource, Long> {
    List<GameSource> findByLichessGameIdIn(Collection<String> ids);
}
