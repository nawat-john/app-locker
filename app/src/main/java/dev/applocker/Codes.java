package dev.applocker;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** Code hashing. Stored form: "type:iterations:saltHex:hashHex". Pure Java so it runs in JVM tests. */
final class Codes {
    static final char PIN = 'n', PATTERN = 'p';
    static final int MIN_LENGTH = 4;
    private static final int ITERATIONS = 10_000;

    private Codes() {}

    static String encode(char type, String code) {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        return type + ":" + ITERATIONS + ":" + hex(salt) + ":" + hex(hash(code, salt, ITERATIONS));
    }

    static char type(String stored) {
        return stored.charAt(0);
    }

    static boolean verify(String stored, String code) {
        try {
            String[] p = stored.split(":");
            if (p.length != 4) return false;
            return MessageDigest.isEqual(unhex(p[3]), hash(code, unhex(p[2]), Integer.parseInt(p[1])));
        } catch (RuntimeException e) { // corrupt data never unlocks
            return false;
        }
    }

    private static byte[] hash(String code, byte[] salt, int iterations) {
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1")
                    .generateSecret(new PBEKeySpec(code.toCharArray(), salt, iterations, 256))
                    .getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String hex(byte[] b) {
        StringBuilder s = new StringBuilder(b.length * 2);
        for (byte x : b) s.append(Character.forDigit((x >> 4) & 15, 16)).append(Character.forDigit(x & 15, 16));
        return s.toString();
    }

    private static byte[] unhex(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        return b;
    }
}
