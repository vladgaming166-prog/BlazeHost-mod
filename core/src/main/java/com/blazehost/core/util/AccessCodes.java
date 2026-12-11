package com.blazehost.core.util;

import java.security.SecureRandom;
import java.util.Locale;

/**
 * 6-character access codes using an unambiguous alphabet (no 0/O, 1/I/L).
 */
public final class AccessCodes {
    public static final int LENGTH = 6;
    private static final char[] ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".toCharArray();
    private static final SecureRandom RANDOM = new SecureRandom();

    private AccessCodes() {
    }

    public static String generate() {
        char[] chars = new char[LENGTH];
        for (int i = 0; i < LENGTH; i++) {
            chars[i] = ALPHABET[RANDOM.nextInt(ALPHABET.length)];
        }
        return new String(chars);
    }

    public static String normalize(String code) {
        if (code == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(LENGTH);
        for (int i = 0; i < code.length(); i++) {
            char c = Character.toUpperCase(code.charAt(i));
            if (c == '0') {
                c = 'O';
            } else if (c == '1' || c == 'I') {
                c = 'L';
            }
            if (isAlphabetChar(c) || c == 'O' || c == 'L') {
                // O and L are not in the generator alphabet; reject after mapping digits only
                if (c == 'O' || c == 'L') {
                    continue;
                }
                out.append(c);
            }
        }
        return out.toString();
    }

    public static boolean isValid(String code) {
        if (code == null || code.length() != LENGTH) {
            return false;
        }
        String normalized = code.toUpperCase(Locale.ROOT);
        for (int i = 0; i < normalized.length(); i++) {
            if (!isAlphabetChar(normalized.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    private static boolean isAlphabetChar(char c) {
        for (char a : ALPHABET) {
            if (a == c) {
                return true;
            }
        }
        return false;
    }
}
