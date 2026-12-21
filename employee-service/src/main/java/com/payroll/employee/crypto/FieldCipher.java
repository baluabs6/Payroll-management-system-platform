package com.payroll.employee.crypto;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

public final class FieldCipher {

    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final String active;
    private final Map<String, SecretKey> keys = new HashMap<>();
    private final SecureRandom random = new SecureRandom();

    public FieldCipher(String active, Map<String, String> base64Keys) {
        if (base64Keys == null || !base64Keys.containsKey(active)) {
            throw new IllegalArgumentException("no key configured for active version '" + active + "'");
        }
        base64Keys.forEach((v, k) -> {
            byte[] raw = Base64.getDecoder().decode(k.trim());
            if (raw.length != 32) {
                throw new IllegalArgumentException("key '" + v + "' must be 32 bytes (Base64 of 32 random bytes)");
            }
            keys.put(v, new SecretKeySpec(raw, "AES"));
        });
        this.active = active;
    }

    public String encrypt(String plain) {
        if (plain == null) {
            return null;
        }
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, keys.get(active), new GCMParameterSpec(TAG_BITS, iv));
            c.updateAAD(active.getBytes(StandardCharsets.UTF_8));
            byte[] ct = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            ByteBuffer buf = ByteBuffer.allocate(iv.length + ct.length).put(iv).put(ct);
            return active + ":" + Base64.getEncoder().encodeToString(buf.array());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("encryption failed", e);
        }
    }

    public String decrypt(String token) {
        if (token == null) {
            return null;
        }
        int i = token.indexOf(':');
        if (i < 1) {
            throw new IllegalArgumentException("not an encrypted value");
        }
        String version = token.substring(0, i);
        SecretKey key = keys.get(version);
        if (key == null) {
            throw new IllegalStateException("no key configured for version '" + version + "'");
        }
        try {
            byte[] all = Base64.getDecoder().decode(token.substring(i + 1));
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, all, 0, IV_BYTES));
            c.updateAAD(version.getBytes(StandardCharsets.UTF_8));
            return new String(c.doFinal(all, IV_BYTES, all.length - IV_BYTES), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("decryption failed (wrong key or tampered data)", e);
        }
    }

    public boolean needsRotation(String token) {
        return token != null && !token.startsWith(active + ":");
    }

    public String rotate(String token) {
        return encrypt(decrypt(token));
    }

    public static String last4(String plain) {
        if (plain == null || plain.isEmpty()) {
            return null;
        }
        return plain.length() <= 4 ? plain : "****" + plain.substring(plain.length() - 4);
    }
}
