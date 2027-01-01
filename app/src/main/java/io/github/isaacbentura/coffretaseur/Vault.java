package io.github.isaacbentura.coffretaseur;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Le coffre. Une clé maîtresse aléatoire de 256 bits chiffre les documents. Elle est rangée deux fois :
 * 1. protégée par le code ET par une clé matérielle du téléphone (le code ne sert à rien ailleurs) ;
 * 2. protégée par la clé de secours (120 bits), qui seule permet d'ouvrir une sauvegarde.
 * Cette classe n'utilise pas Android : elle est testée par tests/CoffreTest.java.
 */
final class Vault {
    static final int ROUNDS = 300_000;
    private static final String PARAMS = "coffre.properties";
    private static final String INDEX = "index";
    private static final String NAMES = "index|[a-f0-9]{32}(\\.[vt])?";

    /** Protection liée à l'appareil (Android Keystore). */
    interface DeviceSeal {
        byte[] seal(byte[] data) throws GeneralSecurityException, IOException;
        /** Lève une exception si la clé du téléphone a disparu. */
        byte[] open(byte[] data) throws GeneralSecurityException, IOException;
    }

    final File dir;
    private final DeviceSeal device;
    private byte[] master;

    Vault(File dir, DeviceSeal device) {
        this.dir = dir;
        this.device = device;
    }

    boolean exists() { return new File(dir, PARAMS).isFile(); }

    synchronized boolean isOpen() { return master != null; }

    synchronized void lock() {
        if (master != null) Arrays.fill(master, (byte) 0);
        master = null;
    }

    private synchronized byte[] key() throws IOException {
        if (master == null) throw new IOException("verrouillé");
        return master.clone();
    }

    byte[] exportKey() throws IOException { return key(); }

    void create(String code, String recovery, String index) throws IOException, GeneralSecurityException {
        if (exists()) throw new IOException("existe");
        wipe(dir);
        if (!dir.mkdirs() && !dir.isDirectory()) throw new IOException("dossier");
        synchronized (this) { master = Crypto.random(32); }
        writeIndex(index);
        Properties p = new Properties();
        p.setProperty("v", "1");
        putCode(p, code);
        putRecovery(p, recovery);
        save(p);
    }

    /** Vrai si le code est bon. Une exception signale un problème du téléphone, pas un mauvais code. */
    boolean unlock(String code) throws IOException, GeneralSecurityException {
        Properties p = load();
        byte[] inner = device.open(get(p, "code.cle"));
        byte[] kek = Crypto.pbkdf2(code.toCharArray(), get(p, "code.sel"), Integer.parseInt(p.getProperty("code.tours")));
        return accept(kek, "code", inner);
    }

    boolean unlockWithRecovery(String typed) throws IOException, GeneralSecurityException {
        String r = Crypto.normalizeRecovery(typed);
        if (r == null) return false;
        Properties p = load();
        return accept(recoveryKek(r, get(p, "secours.sel")), "secours", get(p, "secours.cle"));
    }

    /** Après l'empreinte : la clé a été rendue par le matériel sécurisé. */
    boolean unlockWithKey(byte[] key) {
        synchronized (this) { master = key.clone(); }
        try {
            readIndex();
            return true;
        } catch (IOException | GeneralSecurityException e) {
            lock();
            return false;
        }
    }

    private boolean accept(byte[] kek, String label, byte[] sealed) {
        try {
            byte[] m = Crypto.open(kek, label, sealed);
            synchronized (this) { master = m; }
            return true;
        } catch (GeneralSecurityException e) {
            return false;
        } finally {
            Arrays.fill(kek, (byte) 0);
        }
    }

    void setCode(String code) throws IOException, GeneralSecurityException {
        Properties p = load();
        putCode(p, code);
        save(p);
    }

    void setRecovery(String recovery) throws IOException, GeneralSecurityException {
        Properties p = load();
        putRecovery(p, recovery);
        save(p);
    }

    private void putCode(Properties p, String code) throws IOException, GeneralSecurityException {
        byte[] salt = Crypto.random(16);
        byte[] kek = Crypto.pbkdf2(code.toCharArray(), salt, ROUNDS);
        put(p, "code.sel", salt);
        p.setProperty("code.tours", String.valueOf(ROUNDS));
        put(p, "code.cle", device.seal(Crypto.seal(kek, "code", key())));
    }

    private void putRecovery(Properties p, String recovery) throws IOException, GeneralSecurityException {
        String r = Crypto.normalizeRecovery(recovery);
        if (r == null) throw new IOException("clé de secours");
        byte[] salt = Crypto.random(16);
        put(p, "secours.sel", salt);
        put(p, "secours.cle", Crypto.seal(recoveryKek(r, salt), "secours", key()));
    }

    /** 120 bits de hasard : pas besoin d'un calcul lent en plus. */
    private static byte[] recoveryKek(String r, byte[] salt) throws GeneralSecurityException {
        return Crypto.hmac(r.getBytes(StandardCharsets.US_ASCII), "secours", salt);
    }

    // --- Documents ---

    static String newId() {
        StringBuilder s = new StringBuilder();
        for (byte b : Crypto.random(16)) s.append(String.format("%02x", b));
        return s.toString();
    }

    private File file(String id) throws IOException {
        if (!id.matches(NAMES)) throw new IOException("nom");
        return new File(dir, id);
    }

    boolean has(String id) throws IOException { return file(id).isFile(); }

    long write(String id, InputStream in, long max) throws IOException, GeneralSecurityException {
        return Blob.write(file(id), key(), id, in, max);
    }

    Blob.Reader read(String id) throws IOException, GeneralSecurityException {
        return new Blob.Reader(file(id), key(), id);
    }

    void delete(String id) throws IOException {
        file(id).delete();
        file(id + ".v").delete();
        file(id + ".t").delete();
    }

    /** Écriture en une fois : en cas de coupure, l'index précédent reste intact. */
    void writeIndex(String json) throws IOException, GeneralSecurityException {
        write(INDEX, new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)), Long.MAX_VALUE);
    }

    String readIndex() throws IOException, GeneralSecurityException {
        try (Blob.Reader r = read(INDEX)) {
            return new String(r.bytes(), StandardCharsets.UTF_8);
        }
    }

    /** Efface les restes d'un import interrompu et les dossiers déjà partagés. À n'appeler qu'avec un index lu correctement. */
    void clean(Set<String> keep, long olderThanMs) {
        File[] all = dir.listFiles();
        if (all == null) return;
        for (File f : all) {
            String n = f.getName();
            boolean blob = n.matches("[a-f0-9]{32}(\\.[vt])?");
            if (n.endsWith(".tmp") || blob && !keep.contains(n.substring(0, 32))) {
                if (f.lastModified() <= System.currentTimeMillis() - olderThanMs) f.delete();
            }
        }
    }

    // --- Sauvegarde ---

    /** Les fichiers sont déjà chiffrés : la sauvegarde les regroupe, avec la clé protégée par la clé de secours. */
    void export(OutputStream to) throws IOException {
        Properties all = load();
        Properties p = new Properties();
        for (String k : new String[]{"v", "secours.sel", "secours.cle"}) p.setProperty(k, all.getProperty(k));
        ZipOutputStream zip = new ZipOutputStream(to);
        zip.setLevel(0);
        zip.putNextEntry(new ZipEntry(PARAMS));
        p.store(zip, null);
        zip.closeEntry();
        for (File f : blobs()) {
            zip.putNextEntry(new ZipEntry(f.getName()));
            try (InputStream in = new FileInputStream(f)) { copy(in, zip); }
            zip.closeEntry();
        }
        zip.finish();
        zip.flush();
    }

    private List<File> blobs() {
        List<File> out = new ArrayList<>();
        File[] all = dir.listFiles();
        if (all != null) for (File f : all) if (f.getName().matches(NAMES)) out.add(f);
        return out;
    }

    /** Relit une sauvegarde qui vient d'être écrite et compare son contenu avec le coffre. */
    boolean checkExport(InputStream from) throws IOException {
        int found = 0;
        try (ZipInputStream zip = new ZipInputStream(from)) {
            for (ZipEntry e; (e = zip.getNextEntry()) != null; ) {
                if (e.getName().equals(PARAMS)) continue;
                long n = copy(zip, null); // la somme de contrôle est vérifiée à la lecture
                if (n != file(e.getName()).length()) return false;
                found++;
            }
        }
        return found == blobs().size();
    }

    /** Déballe une sauvegarde dans un dossier à part. Rien n'est encore déchiffré. */
    static Vault stage(InputStream from, File to, DeviceSeal device) throws IOException {
        wipe(to);
        if (!to.mkdirs()) throw new IOException("dossier");
        try (ZipInputStream zip = new ZipInputStream(from)) {
            for (ZipEntry e; (e = zip.getNextEntry()) != null; ) {
                String n = e.getName();
                if (!n.equals(PARAMS) && !n.matches(NAMES)) throw new IOException("format");
                try (FileOutputStream out = new FileOutputStream(new File(to, n))) { copy(zip, out); }
            }
        }
        Vault v = new Vault(to, device);
        if (!v.exists() || !new File(to, INDEX).isFile()) throw new IOException("format");
        return v;
    }

    void verifyAll() throws IOException, GeneralSecurityException {
        for (File f : blobs()) try (Blob.Reader r = read(f.getName())) { r.verify(); }
    }

    /** Met le coffre restauré en place, avec un nouveau code. */
    void install(String code, File target) throws IOException, GeneralSecurityException {
        if (new File(target, PARAMS).exists()) throw new IOException("existe");
        setCode(code);
        wipe(target);
        if (!dir.renameTo(target)) throw new IOException("rename");
    }

    // --- Outils ---

    static void wipe(File d) {
        File[] all = d.listFiles();
        if (all != null) for (File f : all) f.delete();
        d.delete();
    }

    private static long copy(InputStream in, OutputStream out) throws IOException {
        byte[] b = new byte[65536];
        long total = 0;
        for (int n; (n = in.read(b)) > 0; total += n) if (out != null) out.write(b, 0, n);
        return total;
    }

    private Properties load() throws IOException {
        Properties p = new Properties();
        try (InputStream in = new FileInputStream(new File(dir, PARAMS))) { p.load(in); }
        return p;
    }

    private void save(Properties p) throws IOException {
        File tmp = new File(dir, PARAMS + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            p.store(out, null);
            out.getFD().sync();
        }
        if (!tmp.renameTo(new File(dir, PARAMS))) throw new IOException("rename");
    }

    private static void put(Properties p, String k, byte[] v) { p.setProperty(k, Base64.getEncoder().encodeToString(v)); }

    private static byte[] get(Properties p, String k) throws IOException {
        String v = p.getProperty(k);
        if (v == null) throw new IOException("format");
        return Base64.getDecoder().decode(v);
    }
}
