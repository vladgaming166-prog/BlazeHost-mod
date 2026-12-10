package com.blazehost.core.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UsernamesTest {
    @Test
    void acceptsLegalUsernames() {
        assertNull(Usernames.validate("Alex"));
        assertNull(Usernames.validate("Player_01"));
        assertNull(Usernames.validate("BlazeFan"));
    }

    @Test
    void rejectsIllegalUsernames() {
        assertNotNull(Usernames.validate("ab"));
        assertNotNull(Usernames.validate("1steve"));
        assertNotNull(Usernames.validate("bad name"));
        assertNotNull(Usernames.validate("admin"));
        assertNotNull(Usernames.validate("Minecraft"));
        assertTrue(Usernames.validate("thisusernameistoolong").contains("3-16"));
    }
}
