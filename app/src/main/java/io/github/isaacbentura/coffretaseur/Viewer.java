package io.github.isaacbentura.coffretaseur;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.nio.ByteBuffer;
import org.json.JSONArray;

/** Affiche un document PDF ou une image sans en écrire de copie lisible sur le téléphone. */
final class Viewer implements Closeable {
    private static final long MAX_IMAGE = 60L << 20;

    final String kind;
    final JSONArray ratios = new JSONArray();
    private PdfRenderer pdf;
    private ParcelFileDescriptor fd;
    private byte[] image;

    /** Prend en charge la fermeture du lecteur. */
    Viewer(Context c, Blob.Reader r, String mime) throws IOException {
        String k = "other";
        if (mime.equals("application/pdf")) {
            fd = ShareProvider.descriptor(c, r);
            try {
                pdf = new PdfRenderer(fd);
                for (int i = 0; i < pdf.getPageCount(); i++) {
                    try (PdfRenderer.Page p = pdf.openPage(i)) {
                        ratios.put(Math.round(1000f * p.getHeight() / p.getWidth()) / 1000d);
                    } catch (org.json.JSONException e) {
                        throw new IOException(e);
                    }
                }
                k = "pdf";
            } catch (IOException | RuntimeException e) { // PDF abîmé ou protégé par un mot de passe
                close();
            }
        } else {
            try {
                if (mime.startsWith("image/") && r.size <= MAX_IMAGE) {
                    image = r.bytes();
                    k = "image";
                }
            } finally {
                r.close();
            }
        }
        kind = k;
    }

    int pages() { return pdf != null ? pdf.getPageCount() : image != null ? 1 : 0; }

    byte[] jpeg(int page, int width, int quality) throws IOException {
        Bitmap b;
        if (pdf != null) {
            try (PdfRenderer.Page p = pdf.openPage(page)) {
                float scale = Math.min((float) width / p.getWidth(), 5000f / p.getHeight());
                b = Bitmap.createBitmap(Math.max(1, Math.round(p.getWidth() * scale)),
                        Math.max(1, Math.round(p.getHeight() * scale)), Bitmap.Config.ARGB_8888);
                b.eraseColor(Color.WHITE);
                p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            }
        } else {
            b = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(image)), (d, info, s) -> {
                d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                int w = info.getSize().getWidth();
                int h = info.getSize().getHeight();
                float scale = Math.min(1f, Math.min((float) width / w, 5000f / h));
                d.setTargetSize(Math.max(1, Math.round(w * scale)), Math.max(1, Math.round(h * scale)));
            });
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.JPEG, quality, out);
        b.recycle();
        return out.toByteArray();
    }

    @Override
    public void close() {
        if (pdf != null) pdf.close();
        pdf = null;
        image = null;
        try {
            if (fd != null) fd.close();
        } catch (IOException ignored) {
            // Déjà fermé par PdfRenderer.
        }
        fd = null;
    }
}
