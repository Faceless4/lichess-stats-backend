package com.autotests.lichessbackend.analysis.engine;

import java.util.Arrays;
import java.util.Optional;

final class UciInfo {
    private UciInfo() {}

    static Optional<EngineEvaluation> parse(String line) {
        if (!line.startsWith("info depth ") || line.contains(" lowerbound") || line.contains(" upperbound")) return Optional.empty();
        var tokens = line.split("\\s+");
        Integer depth = null;
        EngineScore score = null;
        int pvIndex = -1;
        try {
            for (int i = 1; i < tokens.length; i++) {
                switch (tokens[i]) {
                    case "depth" -> depth = Integer.parseInt(tokens[++i]);
                    case "multipv" -> { if (!tokens[++i].equals("1")) return Optional.empty(); }
                    case "score" -> {
                        var type = switch (tokens[++i]) {
                            case "cp" -> EngineScore.Type.CP;
                            case "mate" -> EngineScore.Type.MATE;
                            default -> throw new IllegalArgumentException("Unknown UCI score type");
                        };
                        score = new EngineScore(type, Integer.parseInt(tokens[++i]));
                    }
                    case "pv" -> { pvIndex = i + 1; i = tokens.length; }
                    default -> { }
                }
            }
            if (depth == null || depth < 1 || depth > 512 || score == null || pvIndex < 0 || pvIndex >= tokens.length) {
                return Optional.empty();
            }
            var pv = Arrays.asList(Arrays.copyOfRange(tokens, pvIndex, tokens.length));
            if (pv.stream().anyMatch(move -> !EnginePosition.UCI_MOVE.matcher(move).matches())) {
                throw new IllegalArgumentException("Invalid UCI variation");
            }
            return Optional.of(new EngineEvaluation(pv.getFirst(), score, depth, pv));
        } catch (IllegalArgumentException | IndexOutOfBoundsException invalid) {
            throw new EngineException("Stockfish returned malformed search information", invalid);
        }
    }
}
