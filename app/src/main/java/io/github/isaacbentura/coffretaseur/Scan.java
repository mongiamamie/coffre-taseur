package io.github.isaacbentura.coffretaseur;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/** Pages photographiées, gardées uniquement en mémoire jusqu'à leur chiffrement. */
final class Scan {
    private static final int SIDE = 2400;
    static final List<Scan> PAGES = new ArrayList<>();

    private byte[] jpeg;
    private int w, h;
    float[] corners;
    boolean clean;

    /** rotation : degrés à appliquer pour remettre la photo à l'endroit. */
    static Scan of(byte[] photo, int rotation) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(photo, 0, photo.length, o);
        int side = Math.max(o.outWidth, o.outHeight);
        o.inJustDecodeBounds = false;
        o.inSampleSize = 1;
        while (side / (o.inSampleSize * 2) >= SIDE) o.inSampleSize *= 2;
        Bitmap b = BitmapFactory.decodeByteArray(photo, 0, photo.length, o);
        Scan s = new Scan();
        s.set(b, rotation, Math.min(1f, (float) SIDE / Math.max(b.getWidth(), b.getHeight())));
        return s;
    }

    private void set(Bitmap b, int rotation, float scale) {
        Matrix m = new Matrix();
        m.postScale(scale, scale);
        m.postRotate(rotation);
        Bitmap r = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
        w = r.getWidth();
        h = r.getHeight();
        jpeg = jpeg(r, 93);
        float k = 240f / Math.max(w, h);
        Bitmap small = Bitmap.createScaledBitmap(r, Math.max(1, Math.round(w * k)), Math.max(1, Math.round(h * k)), true);
        int[] px = new int[small.getWidth() * small.getHeight()];
        small.getPixels(px, 0, small.getWidth(), 0, 0, small.getWidth(), small.getHeight());
        float[] found = Imaging.findPage(px, small.getWidth(), small.getHeight());
        corners = found != null ? found : new float[]{0, 0, 1, 0, 1, 1, 0, 1};
    }

    void turn() {
        float[] q = corners;
        set(BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length), 90, 1);
        // Un quart de tour à droite : (x, y) devient (1 - y, x), et le coin bas gauche passe en haut à gauche.
        corners = new float[]{1 - q[7], q[6], 1 - q[1], q[0], 1 - q[3], q[2], 1 - q[5], q[4]};
    }

    byte[] original() { return jpeg; }

    private float length(int a, int b) {
        return (float) Math.hypot((corners[2 * a] - corners[2 * b]) * w, (corners[2 * a + 1] - corners[2 * b + 1]) * h);
    }

    /** Page redressée, recadrée et éventuellement blanchie. */
    Bitmap flat(int side) {
        float fw = Math.max(length(0, 1), length(3, 2));
        float fh = Math.max(length(0, 3), length(1, 2));
        float k = Math.min(1f, side / Math.max(fw, fh));
        int tw = Math.max(1, Math.round(fw * k));
        int th = Math.max(1, Math.round(fh * k));
        float[] from = new float[8];
        for (int i = 0; i < 8; i++) from[i] = corners[i] * (i % 2 == 0 ? w : h);
        Matrix m = new Matrix();
        m.setPolyToPoly(from, 0, new float[]{0, 0, tw, 0, tw, th, 0, th}, 0, 4);
        Bitmap out = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888);
        out.eraseColor(Color.WHITE);
        new Canvas(out).drawBitmap(BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length), m,
                new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG));
        if (clean) {
            int[] px = new int[tw * th];
            out.getPixels(px, 0, tw, 0, 0, tw, th);
            Imaging.clean(px, tw, th);
            out.setPixels(px, 0, tw, 0, 0, tw, th);
        }
        return out;
    }

    static byte[] jpeg(Bitmap b, int quality) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.JPEG, quality, out);
        return out.toByteArray();
    }

    static byte[] pdf() {
        List<byte[]> images = new ArrayList<>();
        List<int[]> sizes = new ArrayList<>();
        for (Scan s : copy()) {
            Bitmap b = s.flat(2200);
            sizes.add(new int[]{b.getWidth(), b.getHeight()});
            images.add(jpeg(b, 82));
            b.recycle();
        }
        return Imaging.pdf(images, sizes);
    }

    static List<Scan> copy() { synchronized (PAGES) { return new ArrayList<>(PAGES); } }
    static void add(Scan s) { synchronized (PAGES) { PAGES.add(s); } }
    static void clear() { synchronized (PAGES) { PAGES.clear(); } }
}
