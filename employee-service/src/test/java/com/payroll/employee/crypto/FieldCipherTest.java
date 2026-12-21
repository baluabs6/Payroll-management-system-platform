package com.payroll.employee.crypto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Base64;
import java.util.Map;
import org.junit.jupiter.api.Test;

class FieldCipherTest {

    private static String key(int fill) {
        byte[] b = new byte[32];
        Arrays.fill(b, (byte) fill);
        return Base64.getEncoder().encodeToString(b);
    }

    @Test
    void roundTripUsesRandomIv() {
        var c = new FieldCipher("v1", Map.of("v1", key(1)));
        String a = c.encrypt("123456789012");
        assertTrue(a.startsWith("v1:"));
        assertFalse(a.contains("123456789012"));
        assertEquals("123456789012", c.decrypt(a));
        assertFalse(a.equals(c.encrypt("123456789012")));
    }

    @Test
    void rotationReEncryptsUnderTheActiveKey() {
        var oldCipher = new FieldCipher("v1", Map.of("v1", key(1)));
        String token = oldCipher.encrypt("999");
        var rotated = new FieldCipher("v2", Map.of("v1", key(1), "v2", key(2)));
        assertTrue(rotated.needsRotation(token));
        String fresh = rotated.rotate(token);
        assertTrue(fresh.startsWith("v2:"));
        assertEquals("999", rotated.decrypt(fresh));
        assertFalse(rotated.needsRotation(fresh));
    }

    @Test
    void tamperedOrUnknownKeyFails() {
        var c = new FieldCipher("v1", Map.of("v1", key(1)));
        String t = c.encrypt("abc");
        String bad = t.substring(0, t.length() - 4) + "AAAA";
        assertThrows(IllegalStateException.class, () -> c.decrypt(bad));
        var other = new FieldCipher("v9", Map.of("v9", key(9)));
        assertThrows(IllegalStateException.class, () -> other.decrypt(t));
    }

    @Test
    void shortKeysAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new FieldCipher("v1", Map.of("v1", Base64.getEncoder().encodeToString(new byte[16]))));
    }
}
