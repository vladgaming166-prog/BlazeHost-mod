package com.blazehost.core.util;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AccessCodesTest {
    @Test
    void generatesUniqueSixCharacterCodes() {
        Set<String> codes = new HashSet<>();
        for (int i = 0; i < 200; i++) {
            String code = AccessCodes.generate();
            assertEquals(6, code.length());
            assertTrue(AccessCodes.isValid(code), code);
            codes.add(code);
        }
        assertTrue(codes.size() > 190);
    }

    @Test
    void rejectsInvalidCodes() {
        assertFalse(AccessCodes.isValid("ABC"));
        assertFalse(AccessCodes.isValid("ABCDEFG"));
        assertFalse(AccessCodes.isValid("ABC1OI"));
        assertFalse(AccessCodes.isValid(null));
        assertTrue(AccessCodes.isValid("AB23XY"));
    }
}
