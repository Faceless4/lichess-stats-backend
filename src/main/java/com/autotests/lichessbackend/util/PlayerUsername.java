package com.autotests.lichessbackend.util;

import java.util.Locale;

public final class PlayerUsername {
    // Existing Lichess accounts include historical usernames of 2–30 characters.
    public static final String PATTERN = "[A-Za-z0-9_-]{2,30}";

    private PlayerUsername() {}

    public static String canonical(String username) {
        return username.toLowerCase(Locale.ROOT);
    }
}
