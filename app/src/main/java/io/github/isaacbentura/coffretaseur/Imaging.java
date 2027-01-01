package io.github.isaacbentura.coffretaseur;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Calculs sur les pages scannées. N'utilise pas Android : testé par tests/CoffreTest.java. */
final class Imaging {
    private Imaging() {}

    private static int lum(int p) { return ((p >> 16 & 255) * 77 + (p >> 8 & 255) * 150 + (p & 255) * 29) >> 8; }

    /**
     * Cherche une feuille claire sur un fond plus sombre, dans une petite image.
     * Renvoie ses 4 coins (haut gauche, haut droit, bas droit, bas gauche) entre 0 et 1, ou null.
     */
    static float[] findPage(int[] px, int w, int h) {
        int[] l = new int[w * h];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) { // léger flou, pour ignorer le texte
            int s = 0, n = 0;
            for (int j = Math.max(0, y - 2); j <= Math.min(h - 1, y + 2); j++)
                for (int i = Math.max(0, x - 2); i <= Math.min(w - 1, x + 2); i++) { s += lum(px[j * w + i]); n++; }
            l[y * w + x] = s / n;
        }
        int[] hist = new int[256];
        for (int v : l) hist[v]++;
        double total = 0, sumB = 0, best = -1;
        for (int i = 0; i < 256; i++) total += (double) i * hist[i];
        int cut = 0;
        long nB = 0;
        for (int i = 0; i < 255; i++) { // seuil d'Otsu
            nB += hist[i];
            sumB += (double) i * hist[i];
            long nF = l.length - nB;
            if (nB == 0 || nF == 0) continue;
            double d = sumB / nB - (total - sumB) / nF, v = d * d * nB * nF;
            if (v > best) { best = v; cut = i; }
        }
        int[] zone = new int[w * h], stack = new int[w * h];
        int id = 0, bigId = 0, big = 0;
        for (int s = 0; s < l.length; s++) {
            if (l[s] <= cut || zone[s] != 0) continue;
            int top = 0, n = 0;
            stack[top++] = s;
            zone[s] = ++id;
            while (top > 0) {
                int c = stack[--top], x = c % w;
                n++;
                int[] near = {x > 0 ? c - 1 : -1, x < w - 1 ? c + 1 : -1, c - w, c + w};
                for (int k : near) if (k >= 0 && k < l.length && zone[k] == 0 && l[k] > cut) { zone[k] = id; stack[top++] = k; }
            }
            if (n > big) { big = n; bigId = id; }
        }
        if (big < l.length * 0.12) return null;
        int[] a = {Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MAX_VALUE};
        float[] q = new float[8];
        long in = 0, out = 0;
        int nIn = 0, nOut = 0;
        for (int i = 0; i < l.length; i++) {
            if (zone[i] != bigId) { out += l[i]; nOut++; continue; }
            in += l[i];
            nIn++;
            int x = i % w, y = i / w;
            if (x + y < a[0]) { a[0] = x + y; put(q, 0, x, y, w, h); }
            if (x - y > a[1]) { a[1] = x - y; put(q, 1, x + 1, y, w, h); }
            if (x + y > a[2]) { a[2] = x + y; put(q, 2, x + 1, y + 1, w, h); }
            if (x - y < a[3]) { a[3] = x - y; put(q, 3, x, y + 1, w, h); }
        }
        double area = 0;
        for (int i = 0; i < 4; i++) { int j = (i + 1) % 4; area += q[2 * i] * q[2 * j + 1] - q[2 * j] * q[2 * i + 1]; }
        area = Math.abs(area) / 2;
        // La zone trouvée doit être nette et remplir à peu près ses 4 coins, sinon on garde toute la photo.
        if (nOut == 0 || in / nIn - out / nOut < 35 || area < 0.12 || area > 0.97) return null;
        double fill = (double) big / l.length / area;
        return fill > 0.75 && fill < 1.15 && convex(q) ? q : null;
    }

    private static void put(float[] q, int i, int x, int y, int w, int h) { q[2 * i] = (float) x / w; q[2 * i + 1] = (float) y / h; }

    static boolean convex(float[] q) {
        for (int i = 0; i < 4; i++) {
            int a = 2 * i, b = 2 * ((i + 1) % 4), c = 2 * ((i + 2) % 4);
            if ((q[b] - q[a]) * (q[c + 1] - q[b + 1]) - (q[b + 1] - q[a + 1]) * (q[c] - q[b]) <= 0.0005f) return false;
        }
        return true;
    }

    /** Blanchit le papier et efface les ombres. */
    static void clean(int[] px, int w, int h) {
        int cell = Math.max(8, Math.max(w, h) / 50), gw = (w + cell - 1) / cell, gh = (h + cell - 1) / cell;
        int[] bg = new int[gw * gh];
        int[] hist = new int[256];
        for (int gy = 0; gy < gh; gy++) for (int gx = 0; gx < gw; gx++) {
            Arrays.fill(hist, 0);
            int n = 0;
            for (int y = gy * cell; y < Math.min(h, (gy + 1) * cell); y += 2)
                for (int x = gx * cell; x < Math.min(w, (gx + 1) * cell); x += 2) { hist[lum(px[y * w + x])]++; n++; }
            int v = 255;
            for (int left = n / 5; v > 0 && left >= hist[v]; v--) left -= hist[v];
            bg[gy * gw + gx] = v;
        }
        float[] soft = new float[gw * gh];
        for (int y = 0; y < gh; y++) for (int x = 0; x < gw; x++) {
            int s = 0, n = 0;
            for (int j = Math.max(0, y - 1); j <= Math.min(gh - 1, y + 1); j++)
                for (int i = Math.max(0, x - 1); i <= Math.min(gw - 1, x + 1); i++) { s += bg[j * gw + i]; n++; }
            soft[y * gw + x] = Math.max((float) s / n, 100);
        }
        for (int y = 0; y < h; y++) {
            float fy = Math.max(0, Math.min(gh - 1, (y - cell / 2f) / cell));
            int y0 = (int) fy, y1 = Math.min(gh - 1, y0 + 1);
            for (int x = 0; x < w; x++) {
                float fx = Math.max(0, Math.min(gw - 1, (x - cell / 2f) / cell));
                int x0 = (int) fx, x1 = Math.min(gw - 1, x0 + 1);
                float ax = fx - x0, ay = fy - y0;
                float b = (soft[y0 * gw + x0] * (1 - ax) + soft[y0 * gw + x1] * ax) * (1 - ay)
                        + (soft[y1 * gw + x0] * (1 - ax) + soft[y1 * gw + x1] * ax) * ay;
                float k = 262f / b;
                int p = px[y * w + x];
                px[y * w + x] = 0xff000000 | Math.min(255, (int) ((p >> 16 & 255) * k)) << 16
                        | Math.min(255, (int) ((p >> 8 & 255) * k)) << 8 | Math.min(255, (int) ((p & 255) * k));
            }
        }
    }

    /** PDF contenant une image JPEG par page. sizes : largeur et hauteur de chaque image. */
    static byte[] pdf(List<byte[]> jpegs, List<int[]> sizes) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        List<Integer> at = new ArrayList<>();
        int n = jpegs.size();
        StringBuilder kids = new StringBuilder();
        for (int i = 0; i < n; i++) kids.append(3 + 3 * i).append(" 0 R ");
        add(out, "%PDF-1.4\n");
        object(out, at, "<</Type/Catalog/Pages 2 0 R>>", null);
        object(out, at, "<</Type/Pages/Count " + n + "/Kids[" + kids + "]>>", null);
        for (int i = 0; i < n; i++) {
            int w = sizes.get(i)[0], h = sizes.get(i)[1], id = 3 + 3 * i;
            double k = 842.0 / Math.max(w, h);
            String box = String.format(Locale.ROOT, "%.2f %.2f", w * k, h * k);
            String draw = String.format(Locale.ROOT, "q %.2f 0 0 %.2f 0 0 cm /I Do Q", w * k, h * k);
            object(out, at, "<</Type/Page/Parent 2 0 R/MediaBox[0 0 " + box + "]/Resources<</XObject<</I "
                    + (id + 2) + " 0 R>>>>/Contents " + (id + 1) + " 0 R>>", null);
            object(out, at, "<</Length " + draw.length() + ">>", draw.getBytes(StandardCharsets.US_ASCII));
            object(out, at, "<</Type/XObject/Subtype/Image/Width " + w + "/Height " + h
                    + "/ColorSpace/DeviceRGB/BitsPerComponent 8/Filter/DCTDecode/Length " + jpegs.get(i).length + ">>", jpegs.get(i));
        }
        int start = out.size();
        add(out, "xref\n0 " + (at.size() + 1) + "\n0000000000 65535 f \n");
        for (int o : at) add(out, String.format(Locale.ROOT, "%010d 00000 n \n", o));
        add(out, "trailer<</Size " + (at.size() + 1) + "/Root 1 0 R>>\nstartxref\n" + start + "\n%%EOF\n");
        return out.toByteArray();
    }

    private static void object(ByteArrayOutputStream out, List<Integer> at, String dict, byte[] stream) {
        at.add(out.size());
        add(out, at.size() + " 0 obj\n" + dict);
        if (stream != null) {
            add(out, "stream\n");
            out.write(stream, 0, stream.length);
            add(out, "\nendstream");
        }
        add(out, "\nendobj\n");
    }

    private static void add(ByteArrayOutputStream out, String s) {
        byte[] b = s.getBytes(StandardCharsets.US_ASCII);
        out.write(b, 0, b.length);
    }
}
