package com.autotests.lichessbackend.integration.lichess;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record LichessGamePayload(String id, Boolean rated, String variant, String speed, Long createdAt,
                                 Status status, Players players, Color winner, Opening opening,
                                 String moves, String initialFen, String pgn) {
    public LichessGamePayload {
        requireText(id, 255, "id");
        requireText(variant, 32, "variant");
        requireText(speed, 32, "speed");
        if (rated == null || createdAt == null || createdAt <= 0 || status == null || players == null) {
            throw new IllegalArgumentException("Missing or invalid required Lichess game fields");
        }
        if (status.requiresWinner && winner == null) {
            throw new IllegalArgumentException("Decisive Lichess status requires a winner");
        }
        if (status.drawOnly && winner != null) {
            throw new IllegalArgumentException("Drawn Lichess game cannot have a winner");
        }
    }

    public boolean hasResult() {
        return status.finished && (winner != null || status.drawAllowed);
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Players(Side white, Side black) {
        public Players {
            if (white == null || black == null) throw new IllegalArgumentException("Both game sides are required");
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Side(User user, Integer aiLevel) {
        public Side {
            if (aiLevel != null && (aiLevel < 1 || aiLevel > 8 || user != null)) {
                throw new IllegalArgumentException("Invalid Lichess AI side");
            }
        }
        public String username() { return user == null ? null : user.name(); }
        public String displayName() {
            return user != null ? user.name() : aiLevel != null ? "Stockfish level " + aiLevel : "Anonymous";
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record User(String name) {
        public User { requireText(name, 255, "player name"); }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Opening(String name) {
        public Opening { requireText(name, 255, "opening name"); }
    }

    public enum Color {
        @JsonProperty("white") WHITE,
        @JsonProperty("black") BLACK
    }

    public enum Status {
        @JsonProperty("created") CREATED(false, false, false, false),
        @JsonProperty("started") STARTED(false, false, false, false),
        @JsonProperty("aborted") ABORTED(false, false, false, false),
        @JsonProperty("mate") MATE(true, true, false, false),
        @JsonProperty("resign") RESIGN(true, true, false, false),
        @JsonProperty("stalemate") STALEMATE(true, false, true, true),
        @JsonProperty("draw") DRAW(true, false, true, true),
        @JsonProperty("insufficientMaterialClaim") INSUFFICIENT_MATERIAL(true, false, true, true),
        @JsonProperty("timeout") TIMEOUT(true, false, true, false),
        @JsonProperty("outoftime") OUT_OF_TIME(true, false, true, false),
        @JsonProperty("variantEnd") VARIANT_END(true, false, true, false),
        @JsonProperty("cheat") CHEAT(true, true, false, false),
        @JsonProperty("noStart") NO_START(true, false, false, false),
        @JsonProperty("unknownFinish") UNKNOWN_FINISH(true, false, false, false);

        final boolean finished;
        final boolean requiresWinner;
        final boolean drawAllowed;
        final boolean drawOnly;

        Status(boolean finished, boolean requiresWinner, boolean drawAllowed, boolean drawOnly) {
            this.finished = finished;
            this.requiresWinner = requiresWinner;
            this.drawAllowed = drawAllowed;
            this.drawOnly = drawOnly;
        }
    }

    private static void requireText(String value, int max, String field) {
        if (value == null || value.isBlank() || value.length() > max) {
            throw new IllegalArgumentException("Invalid Lichess " + field);
        }
    }
}
