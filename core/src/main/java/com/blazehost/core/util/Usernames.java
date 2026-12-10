package com.blazehost.core.util;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

public final class Usernames {
    public static final int MIN_LENGTH = 3;
    public static final int MAX_LENGTH = 16;
    private static final Pattern PATTERN = Pattern.compile("^[A-Za-z][A-Za-z0-9_]{2,15}$");
    private static final Set<String> RESERVED = Set.of(
            "admin", "administrator", "blazehost", "minecraft", "mojang", "notch",
            "server", "owner", "system", "root", "null", "undefined", "console",
            "rcon", "host", "official", "support", "moderator", "staff"
    );

    private Usernames() {
    }

    public static String normalize(String username) {
        return username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
    }

    public static String validate(String username) {
        if (username == null || username.isBlank()) {
            return "Enter a username.";
        }
        String trimmed = username.trim();
        if (trimmed.length() < MIN_LENGTH || trimmed.length() > MAX_LENGTH) {
            return "Username must be " + MIN_LENGTH + "-" + MAX_LENGTH + " characters.";
        }
        if (!PATTERN.matcher(trimmed).matches()) {
            return "Username must start with a letter and use only letters, numbers and underscores.";
        }
        if (RESERVED.contains(normalize(trimmed))) {
            return "That username is reserved.";
        }
        return null;
    }

    public static boolean isValid(String username) {
        return validate(username) == null;
    }
}
