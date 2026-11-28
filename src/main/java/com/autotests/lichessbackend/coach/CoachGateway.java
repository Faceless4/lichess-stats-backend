package com.autotests.lichessbackend.coach;

public interface CoachGateway {
    record Generated(CoachText text, String model, Long inputTokens, Long outputTokens) {}
    Generated explain(String verifiedFactsJson);
}
