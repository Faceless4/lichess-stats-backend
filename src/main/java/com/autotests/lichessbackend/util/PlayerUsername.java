package com.autotests.lichessbackend.util;

import java.util.Locale;

public final class PlayerUsername {
    private PlayerUsername() {}

    public static String canonical(String username) {
        return username.toLowerCase(Locale.ROOT);
    }
}
