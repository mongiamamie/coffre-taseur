package io.github.isaacbentura.coffretaseur;

import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.biometrics.BiometricManager;
import android.os.Build;
import android.os.SystemClock;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.security.keystore.StrongBoxUnavailableException;
import android.util.Base64;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Ce qui est propre à ce téléphone : clés matérielles, empreinte, réglages et limite d'essais. */
final class Device implements Vault.DeviceSeal {
    private static final String KEY = "coffre_appareil";
    private static final String BIO = "coffre_empreinte";
    private static final String STORE = "AndroidKeyStore";

    final SharedPreferences prefs;
    private final Context context;

    Device(Context c) {
        context = c.getApplicationContext();
        prefs = context.getSharedPreferences("reglages", Context.MODE_PRIVATE);
    }

    private static SecretKey find(String alias) throws GeneralSecurityException, IOException {
        KeyStore ks = KeyStore.getInstance(STORE);
        ks.load(null);
        return (SecretKey) ks.getKey(alias, null);
    }

    private static void remove(String alias) throws GeneralSecurityException, IOException {
        KeyStore ks = KeyStore.getInstance(STORE);
        ks.load(null);
        ks.deleteEntry(alias);
    }

    private static SecretKey make(String alias, boolean biometric) throws GeneralSecurityException {
        try {
            return make(alias, biometric, true);
        } catch (StrongBoxUnavailableException e) {
            return make(alias, biometric, false);
        }
    }

    private static SecretKey make(String alias, boolean biometric, boolean strongBox) throws GeneralSecurityException {
        KeyGenParameterSpec.Builder b = new KeyGenParameterSpec.Builder(alias,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setIsStrongBoxBacked(strongBox);
        if (biometric) {
            // Une nouvelle empreinte ajoutée au téléphone ne doit pas ouvrir le coffre.
            b.setUserAuthenticationRequired(true).setInvalidatedByBiometricEnrollment(true);
            if (Build.VERSION.SDK_INT >= 30) {
                b.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG);
            }
        }
        KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE);
        g.init(b.build());
        return g.generateKey();
    }

    private static byte[] join(byte[] iv, byte[] body) {
        byte[] out = Arrays.copyOf(iv, iv.length + body.length);
        System.arraycopy(body, 0, out, iv.length, body.length);
        return out;
    }

    private static Cipher decryptor(SecretKey k, byte[] sealed) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, k, new GCMParameterSpec(128, sealed, 0, 12));
        return c;
    }

    // --- Clé du téléphone, qui accompagne le code ---

    @Override
    public byte[] seal(byte[] data) throws GeneralSecurityException, IOException {
        SecretKey k = find(KEY);
        if (k == null) k = make(KEY, false);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, k);
        return join(c.getIV(), c.doFinal(data));
    }

    @Override
    public byte[] open(byte[] data) throws GeneralSecurityException, IOException {
        SecretKey k = find(KEY);
        if (k == null) throw new GeneralSecurityException("clé du téléphone absente");
        return decryptor(k, data).doFinal(data, 12, data.length - 12);
    }

    // --- Empreinte ---

    boolean bioAvailable() {
        BiometricManager m = context.getSystemService(BiometricManager.class);
        int r = Build.VERSION.SDK_INT >= 30
                ? m.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) : m.canAuthenticate();
        return r == BiometricManager.BIOMETRIC_SUCCESS;
    }

    boolean bioOn() { return prefs.contains("bio"); }

    /** À faire valider par l'empreinte avant de s'en servir. */
    Cipher bioEncryptor() throws GeneralSecurityException, IOException {
        remove(BIO);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, make(BIO, true));
        return c;
    }

    void bioSave(Cipher c, byte[] master) throws GeneralSecurityException {
        prefs.edit().putString("bio", Base64.encodeToString(join(c.getIV(), c.doFinal(master)), Base64.NO_WRAP)).commit();
    }

    private byte[] bioSealed() { return Base64.decode(prefs.getString("bio", ""), Base64.NO_WRAP); }

    /** Échoue si les empreintes du téléphone ont changé. */
    Cipher bioDecryptor() throws GeneralSecurityException, IOException {
        SecretKey k = find(BIO);
        if (k == null) throw new GeneralSecurityException("empreinte");
        return decryptor(k, bioSealed());
    }

    byte[] bioOpen(Cipher c) throws GeneralSecurityException {
        byte[] s = bioSealed();
        return c.doFinal(s, 12, s.length - 12);
    }

    void bioOff() {
        prefs.edit().remove("bio").commit();
        try {
            remove(BIO);
        } catch (GeneralSecurityException | IOException ignored) {
            // La copie protégée est déjà effacée : la clé restante ne sert à rien.
        }
    }

    // --- Limite d'essais : 5 libres, puis une attente de plus en plus longue ---

    /** Secondes à attendre. L'horloge utilisée ne dépend pas de la date réglée par l'utilisateur. */
    synchronized int waitSeconds() {
        long hold = prefs.getLong("attente", 0);
        if (hold == 0) return 0;
        long now = SystemClock.elapsedRealtime();
        long since = prefs.getLong("depuis", 0);
        if (now < since) { // téléphone redémarré : l'attente reprend du début
            since = now;
            prefs.edit().putLong("depuis", now).commit();
        }
        long left = hold - (now - since);
        return left <= 0 ? 0 : (int) ((left + 999) / 1000);
    }

    /** Compté avant la vérification : fermer l'application ne fait pas gagner d'essai. */
    synchronized void countTry() {
        int n = prefs.getInt("essais", 0) + 1;
        int[] steps = {30, 60, 300, 900, 3600};
        long hold = n < 5 ? 0 : steps[Math.min(n - 5, steps.length - 1)] * 1000L;
        prefs.edit().putInt("essais", n).putLong("attente", hold)
                .putLong("depuis", SystemClock.elapsedRealtime()).commit();
    }

    synchronized void clearTries() {
        prefs.edit().remove("essais").remove("attente").remove("depuis").commit();
    }

    int triesLeft() { return Math.max(0, 5 - prefs.getInt("essais", 0)); }
}
