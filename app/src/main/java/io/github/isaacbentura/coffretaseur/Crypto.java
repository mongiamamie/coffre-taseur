package io.github.isaacbentura.coffretaseur;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/** Briques de chiffrement : AES-256-GCM, PBKDF2 et HMAC-SHA256, fournis par le système. */
final class Crypto {
    /** Sans I, L, O ni U, faciles à confondre sur papier. */
    private static final String ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
    private static final int RECOVERY_CHARS = 24; // 120 bits
    private static final SecureRandom RANDOM = new SecureRandom();

    private Crypto() {}

    static byte[] random(int n) {
        byte[] b = new byte[n];
        RANDOM.nextBytes(b);
        return b;
    }

    static byte[] pbkdf2(char[] secret, byte[] salt, int rounds) throws GeneralSecurityException {
        PBEKeySpec spec = new PBEKeySpec(secret, salt, rounds, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } finally {
            spec.clearPassword();
        }
    }

    static byte[] hmac(byte[] key, String label, byte[] data) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        mac.update(label.getBytes(StandardCharsets.UTF_8));
        mac.update((byte) 0);
        return mac.doFinal(data);
    }

    static Cipher gcm(int mode, byte[] key, byte[] nonce) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
        return c;
    }

    static byte[] seal(byte[] key, String label, byte[] plain) throws GeneralSecurityException {
        byte[] nonce = random(12);
        Cipher c = gcm(Cipher.ENCRYPT_MODE, key, nonce);
        c.updateAAD(label.getBytes(StandardCharsets.UTF_8));
        byte[] body = c.doFinal(plain);
        byte[] out = Arrays.copyOf(nonce, 12 + body.length);
        System.arraycopy(body, 0, out, 12, body.length);
        return out;
    }

    static byte[] open(byte[] key, String label, byte[] sealed) throws GeneralSecurityException {
        if (sealed.length < 28) throw new GeneralSecurityException("court");
        Cipher c = gcm(Cipher.DECRYPT_MODE, key, Arrays.copyOf(sealed, 12));
        c.updateAAD(label.getBytes(StandardCharsets.UTF_8));
        return c.doFinal(sealed, 12, sealed.length - 12);
    }

    /** Clé de secours : 6 groupes de 4 caractères. */
    static String newRecoveryKey() {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < RECOVERY_CHARS; i++) {
            if (i > 0 && i % 4 == 0) s.append('-');
            s.append(ALPHABET.charAt(RANDOM.nextInt(32)));
        }
        return s.toString();
    }

    /** Forme unique de la clé, quelle que soit la façon de la saisir ; null si elle est incomplète. */
    static String normalizeRecovery(String typed) {
        StringBuilder s = new StringBuilder();
        for (char c : typed.toUpperCase(java.util.Locale.ROOT).toCharArray()) {
            if (c == 'O') c = '0';
            if (c == 'I' || c == 'L') c = '1';
            if (ALPHABET.indexOf(c) >= 0) s.append(c);
            else if (c != '-' && !Character.isWhitespace(c)) return null;
        }
        return s.length() == RECOVERY_CHARS ? s.toString() : null;
    }
}
