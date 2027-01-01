package io.github.isaacbentura.coffretaseur;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.ParcelFileDescriptor;
import android.os.ProxyFileDescriptorCallback;
import android.os.SystemClock;
import android.os.storage.StorageManager;
import android.provider.OpenableColumns;
import android.system.ErrnoException;
import android.system.OsConstants;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Donne un document à l'application choisie par l'utilisateur, en lecture seule et pendant 10 minutes.
 * Il est déchiffré au fil de la lecture, en mémoire : aucune copie lisible n'est écrite sur le téléphone.
 */
public class ShareProvider extends ContentProvider {
    private static final long LIFE = 10 * 60_000;
    private static final Map<String, Item> ITEMS = new ConcurrentHashMap<>();
    private static Handler handler;

    private static final class Item {
        String name, mime;
        long until;
        Blob.Reader source; // ne connaît que la clé de ce document
    }

    static Uri offer(Context c, String name, String mime, Blob.Reader source) {
        Item i = new Item();
        i.name = name;
        i.mime = mime;
        i.source = source;
        i.until = SystemClock.elapsedRealtime() + LIFE;
        String token = Vault.newId();
        ITEMS.put(token, i);
        handler().postDelayed(() -> {
            ITEMS.remove(token);
            try { source.close(); } catch (IOException ignored) { }
        }, LIFE);
        return new Uri.Builder().scheme("content").authority(c.getPackageName() + ".share")
                .appendPath(token).appendPath(name).build();
    }

    private static synchronized Handler handler() {
        if (handler == null) {
            HandlerThread t = new HandlerThread("lecture");
            t.start();
            handler = new Handler(t.getLooper());
        }
        return handler;
    }

    /** Descripteur de fichier dont le contenu est déchiffré à la demande. Ferme le lecteur à la fin. */
    static ParcelFileDescriptor descriptor(Context c, Blob.Reader r) throws IOException {
        return c.getSystemService(StorageManager.class).openProxyFileDescriptor(
                ParcelFileDescriptor.MODE_READ_ONLY, new ProxyFileDescriptorCallback() {
                    @Override public long onGetSize() { return r.size; }

                    @Override public int onRead(long offset, int size, byte[] data) throws ErrnoException {
                        try {
                            return r.read(offset, data, 0, size);
                        } catch (IOException | RuntimeException e) {
                            throw new ErrnoException("read", OsConstants.EIO);
                        }
                    }

                    @Override public void onRelease() {
                        try { r.close(); } catch (IOException ignored) { }
                    }
                }, handler());
    }

    private static Item item(Uri uri) {
        String token = uri.getPathSegments().isEmpty() ? "" : uri.getPathSegments().get(0);
        Item i = ITEMS.get(token);
        return i == null || i.until < SystemClock.elapsedRealtime() ? null : i;
    }

    @Override public boolean onCreate() { return true; }

    @Override public String getType(Uri uri) {
        Item i = item(uri);
        return i == null ? null : i.mime;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        Item i = item(uri);
        if (i == null || !"r".equals(mode)) throw new FileNotFoundException();
        try {
            return descriptor(getContext(), i.source.fork());
        } catch (Exception e) {
            throw new FileNotFoundException();
        }
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String sel, String[] args, String order) {
        String[] cols = projection != null ? projection
                : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor out = new MatrixCursor(cols, 1);
        Item i = item(uri);
        if (i == null) return out;
        Object[] row = new Object[cols.length];
        for (int k = 0; k < cols.length; k++) {
            if (OpenableColumns.DISPLAY_NAME.equals(cols[k])) row[k] = i.name;
            else if (OpenableColumns.SIZE.equals(cols[k])) row[k] = i.source.size;
        }
        out.addRow(row);
        return out;
    }

    @Override public Uri insert(Uri uri, ContentValues v) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String s, String[] a) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues v, String s, String[] a) { throw new UnsupportedOperationException(); }
}
