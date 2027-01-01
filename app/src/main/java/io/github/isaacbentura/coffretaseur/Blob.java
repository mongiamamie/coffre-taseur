package io.github.isaacbentura.coffretaseur;

import java.io.Closeable;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import javax.crypto.Cipher;

/**
 * Fichier chiffré par blocs : « CFT1 », sel de 16 octets, puis des blocs AES-256-GCM.
 * Chaque fichier a sa propre clé. L'ordre des blocs, leur nombre et l'identifiant du fichier sont
 * authentifiés : un fichier modifié, tronqué ou échangé avec un autre est refusé.
 */
final class Blob {
    static final int CHUNK = 256 * 1024;
    private static final byte[] MAGIC = {'C', 'F', 'T', '1'};
    private static final int HEADER = 20;
    private static final int TAG = 16;

    private Blob() {}

    static final class TooBig extends IOException {}

    private static byte[] nonce(long index, boolean last) {
        return ByteBuffer.allocate(12).putLong(index).putInt(last ? 1 : 0).array();
    }

    private static int fill(InputStream in, byte[] buffer) throws IOException {
        int n = 0;
        while (n < buffer.length) {
            int r = in.read(buffer, n, buffer.length - n);
            if (r < 0) break;
            n += r;
        }
        return n;
    }

    /** Écrit dans un fichier temporaire puis le renomme ; renvoie la taille d'origine. */
    static long write(File file, byte[] master, String id, InputStream in, long max)
            throws IOException, GeneralSecurityException {
        File tmp = new File(file.getPath() + ".tmp");
        byte[] salt = Crypto.random(16);
        byte[] key = Crypto.hmac(master, "fichier:" + id, salt);
        long total = 0;
        try {
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(MAGIC);
                out.write(salt);
                byte[] now = new byte[CHUNK];
                byte[] next = new byte[CHUNK];
                int n = fill(in, now);
                for (long i = 0; ; i++) {
                    int m = n < CHUNK ? 0 : fill(in, next);
                    boolean last = m == 0;
                    total += n;
                    if (total > max) throw new TooBig();
                    out.write(Crypto.gcm(Cipher.ENCRYPT_MODE, key, nonce(i, last)).doFinal(now, 0, n));
                    if (last) break;
                    byte[] swap = now;
                    now = next;
                    next = swap;
                    n = m;
                }
                Arrays.fill(now, (byte) 0);
                Arrays.fill(next, (byte) 0);
                out.getFD().sync();
            }
            if (!tmp.renameTo(file)) throw new IOException("rename");
        } finally {
            tmp.delete();
        }
        return total;
    }

    /** Lecture à n'importe quelle position, en déchiffrant seulement les blocs utiles, en mémoire. */
    static final class Reader implements Closeable {
        private final File path;
        private final RandomAccessFile file;
        private final byte[] key;
        private final long chunks;
        private final long body;
        final long size;
        private long cachedIndex = -1;
        private byte[] cached;

        Reader(File f, byte[] master, String id) throws IOException, GeneralSecurityException {
            this(f, master, id, null);
        }

        private Reader(File f, byte[] master, String id, byte[] fileKey) throws IOException, GeneralSecurityException {
            path = f;
            file = new RandomAccessFile(f, "r");
            try {
                byte[] head = new byte[HEADER];
                file.readFully(head);
                if (!Arrays.equals(Arrays.copyOf(head, 4), MAGIC)) throw new IOException("format");
                key = fileKey != null ? fileKey : Crypto.hmac(master, "fichier:" + id, Arrays.copyOfRange(head, 4, HEADER));
                body = file.length() - HEADER;
                chunks = (body + CHUNK + TAG - 1) / (CHUNK + TAG);
                size = body - chunks * TAG;
                if (chunks == 0 || size < 0) throw new IOException("format");
                chunk(chunks - 1); // vérifie tout de suite la clé et la fin du fichier
            } catch (IOException | GeneralSecurityException | RuntimeException e) {
                file.close();
                throw e;
            }
        }

        /** Autre lecteur du même document, sans passer par la clé maîtresse. */
        synchronized Reader fork() throws IOException, GeneralSecurityException {
            return new Reader(path, null, null, key.clone());
        }

        private byte[] chunk(long i) throws IOException, GeneralSecurityException {
            if (i == cachedIndex) return cached;
            long at = i * (CHUNK + TAG);
            byte[] data = new byte[(int) Math.min(CHUNK + TAG, body - at)];
            file.seek(HEADER + at);
            file.readFully(data);
            cached = Crypto.gcm(Cipher.DECRYPT_MODE, key, nonce(i, i == chunks - 1)).doFinal(data);
            cachedIndex = i;
            return cached;
        }

        synchronized int read(long pos, byte[] out, int off, int len) throws IOException {
            int done = 0;
            try {
                while (done < len && pos < size) {
                    byte[] c = chunk(pos / CHUNK);
                    int from = (int) (pos % CHUNK);
                    int n = Math.min(len - done, c.length - from);
                    System.arraycopy(c, from, out, off + done, n);
                    done += n;
                    pos += n;
                }
            } catch (GeneralSecurityException e) {
                throw new IOException(e);
            }
            return done;
        }

        void copyTo(OutputStream out) throws IOException {
            byte[] b = new byte[CHUNK];
            for (long p = 0; p < size; ) {
                int n = read(p, b, 0, b.length);
                out.write(b, 0, n);
                p += n;
            }
        }

        byte[] bytes() throws IOException {
            byte[] b = new byte[Math.toIntExact(size)];
            read(0, b, 0, b.length);
            return b;
        }

        /** Déchiffre tout sans rien garder : échoue si un seul octet a changé. */
        void verify() throws IOException {
            byte[] b = new byte[CHUNK];
            for (long p = 0; p < size; p += CHUNK) read(p, b, 0, b.length);
        }

        @Override
        public synchronized void close() throws IOException {
            file.close();
            if (cached != null) Arrays.fill(cached, (byte) 0);
            Arrays.fill(key, (byte) 0);
            cached = null;
            cachedIndex = -1;
        }
    }
}
