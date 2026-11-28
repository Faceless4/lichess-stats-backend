package com.autotests.lichessbackend.repository.projection;

import com.autotests.lichessbackend.util.GameResult;

public record GameResultCount(GameResult result, long total) {}
