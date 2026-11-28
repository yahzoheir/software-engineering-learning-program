package com.yahia.securetasks;

import java.util.Locale;

/** The single username normalization rule, shared by registration and login. */
final class Usernames {

    private Usernames() {
    }

    static String normalize(String username) {
        return username.toLowerCase(Locale.ROOT);
    }
}
