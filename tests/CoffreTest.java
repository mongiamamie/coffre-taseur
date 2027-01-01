package io.github.isaacbentura.coffretaseur;

import java.io.*;
import java.nio.file.Files;
import java.util.*;

/** Vérifie le chiffrement sans téléphone : bash tests/coffre.sh */
public class CoffreTest {
    static int bad;
    static void ok(boolean c, String m) { System.out.println((c ? "ok    " : "RATÉ  ") + m); if (!c) bad++; }
    interface Act { void run() throws Exception; }
    static boolean fails(Act a) { try { a.run(); return false; } catch (Exception e) { return true; } }

    static Vault.DeviceSeal phone() {
        byte[] k = Crypto.random(32);
        return new Vault.DeviceSeal() {
            public byte[] seal(byte[] d) throws java.security.GeneralSecurityException { return Crypto.seal(k, "tel", d); }
            public byte[] open(byte[] d) throws java.security.GeneralSecurityException { return Crypto.open(k, "tel", d); }
        };
    }
    static void flip(File f, long at) throws IOException {
        try (RandomAccessFile r = new RandomAccessFile(f, "rw")) { r.seek(at); int b = r.read(); r.seek(at); r.write(b ^ 1); }
    }
    static boolean contains(byte[] big, byte[] small) {
        outer: for (int i = 0; i <= big.length - small.length; i++) {
            for (int j = 0; j < small.length; j++) if (big[i + j] != small[j]) continue outer;
            return true;
        }
        return false;
    }

    public static void main(String[] x) throws Exception {
        File tmp = Files.createTempDirectory("coffre").toFile(), dir = new File(tmp, "coffre");
        Vault.DeviceSeal tel = phone();
        String rec = Crypto.newRecoveryKey();
        ok(rec.matches("([0-9A-Z]{4}-){5}[0-9A-Z]{4}"), "clé de secours en 6 groupes de 4");
        ok(Crypto.normalizeRecovery(rec.toLowerCase().replace("-", " ")).equals(rec.replace("-", "")), "saisie en minuscules avec espaces acceptée");
        Vault v = new Vault(dir, tel);
        v.create("482915", rec, "{\"secret\":\"Passeport Sarah\"}");

        int c = Blob.CHUNK; Random rnd = new Random(1);
        Map<String, byte[]> docs = new LinkedHashMap<>();
        for (int n : new int[]{0, 1, c - 1, c, c + 1, 3 * c, 3 * c + 777}) {
            byte[] d = new byte[n]; rnd.nextBytes(d); String id = Vault.newId(); docs.put(id, d);
            boolean good = v.write(id, new ByteArrayInputStream(d), 1L << 30) == n;
            try (Blob.Reader r = v.read(id)) { good &= Arrays.equals(r.bytes(), d) && r.size == n;
                for (int i = 0; i < 50 && n > 0; i++) { int p = rnd.nextInt(n), l = rnd.nextInt(Math.min(n - p, c + 50) + 1); byte[] o = new byte[l]; r.read(p, o, 0, l); good &= Arrays.equals(o, Arrays.copyOfRange(d, p, p + l)); } }
            ok(good, "document de " + n + " octets relu à l'identique");
        }
        String text = Vault.newId(); byte[] marker = "FICHE DE PAYE CONFIDENTIELLE".getBytes();
        v.write(text, new ByteArrayInputStream(marker), 1000); docs.put(text, marker);
        boolean leak = false;
        for (File f : dir.listFiles()) { byte[] b = Files.readAllBytes(f.toPath()); leak |= contains(b, marker) || contains(b, "Sarah".getBytes()) || contains(b, "482915".getBytes()) || contains(b, rec.getBytes()); }
        ok(!leak, "rien de lisible dans les fichiers du coffre");
        ok(fails(() -> v.write(Vault.newId(), new ByteArrayInputStream(new byte[100]), 99)), "document trop gros refusé");

        Vault w = new Vault(dir, tel);
        ok(!w.isOpen() && fails(() -> w.readIndex()), "coffre fermé : lecture refusée");
        ok(!w.unlock("482916") && !w.isOpen(), "mauvais code refusé");
        ok(w.unlock("482915") && w.readIndex().contains("Sarah"), "bon code accepté");
        ok(fails(() -> new Vault(dir, phone()).unlock("482915")), "bon code sur un autre téléphone : refusé");
        ok(new Vault(dir, phone()).unlockWithRecovery(rec), "clé de secours : acceptée");
        ok(!new Vault(dir, tel).unlockWithRecovery(Crypto.newRecoveryKey()), "autre clé de secours : refusée");

        Vault f = new Vault(dir, tel); f.unlockWithRecovery(rec); f.setCode("7391528");
        ok(!new Vault(dir, tel).unlock("482915") && new Vault(dir, tel).unlock("7391528"), "code oublié puis remplacé");

        ByteArrayOutputStream bk = new ByteArrayOutputStream(); w.export(bk); byte[] zip = bk.toByteArray();
        ok(w.checkExport(new ByteArrayInputStream(zip)), "sauvegarde relue et vérifiée");
        ok(!contains(zip, "code.cle".getBytes()) && !contains(zip, marker), "la sauvegarde ne contient ni code ni document lisible");
        Vault.DeviceSeal tel2 = phone(); File dir2 = new File(tmp, "nouveau");
        Vault s = Vault.stage(new ByteArrayInputStream(zip), new File(tmp, "attente"), tel2);
        ok(!s.unlockWithRecovery(Crypto.newRecoveryKey()), "sauvegarde : mauvaise clé refusée");
        ok(s.unlockWithRecovery(rec), "sauvegarde : bonne clé acceptée"); s.verifyAll(); s.install("111222", dir2);
        Vault n = new Vault(dir2, tel2); boolean same = n.unlock("111222") && n.readIndex().contains("Sarah");
        for (Map.Entry<String, byte[]> e : docs.entrySet()) try (Blob.Reader r = n.read(e.getKey())) { same &= Arrays.equals(r.bytes(), e.getValue()); }
        ok(same, "restauration complète sur un nouveau téléphone");
        ok(fails(() -> Vault.stage(new ByteArrayInputStream("pas une sauvegarde".getBytes()), new File(tmp, "x"), tel2)), "fichier quelconque refusé");

        String rec2 = Crypto.newRecoveryKey(); w.setRecovery(rec2);
        ok(!new Vault(dir, tel).unlockWithRecovery(rec) && new Vault(dir, tel).unlockWithRecovery(rec2), "nouvelle clé de secours : l'ancienne n'ouvre plus le coffre");

        List<String> ids = new ArrayList<>(docs.keySet()); String big = ids.get(6), mid = ids.get(5);
        File bf = new File(dir, big); byte[] orig = Files.readAllBytes(bf.toPath());
        flip(bf, 5000); ok(fails(() -> { try (Blob.Reader r = w.read(big)) { r.verify(); } }), "un octet modifié : détecté");
        Files.write(bf.toPath(), Arrays.copyOf(orig, 20 + 2 * (c + 16))); ok(fails(() -> w.read(big)), "fichier tronqué : détecté");
        Files.copy(new File(dir, mid).toPath(), bf.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING); ok(fails(() -> w.read(big)), "fichiers échangés : détecté");
        ok(fails(() -> w.read("../coffre/index")), "chemin piégé refusé");
        w.clean(Collections.singleton(text)); ok(w.has(text) && !w.has(mid) && w.readIndex() != null, "nettoyage des restes d'import");
        byte[] mk = w.exportKey(); w.lock(); ok(w.unlockWithKey(mk) && !new Vault(dir, tel).unlockWithKey(new byte[32]), "ouverture par empreinte");
        System.out.println(bad == 0 ? "Tout est bon" : bad + " échec(s)"); System.exit(bad == 0 ? 0 : 1);
    }
}
