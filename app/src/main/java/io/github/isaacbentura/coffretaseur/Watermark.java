package io.github.isaacbentura.coffretaseur;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;

/** Texte répété en travers de la page, fondu dans l'image : il ne peut pas être retiré d'un simple geste. */
final class Watermark {
    private Watermark() {}

    static Bitmap draw(Bitmap page, String text) {
        Bitmap b = page.isMutable() ? page : page.copy(Bitmap.Config.ARGB_8888, true);
        if (b != page) page.recycle();
        if (text.isEmpty()) return b;
        int w = b.getWidth();
        int h = b.getHeight();
        float size = Math.min(w, h) / 24f;
        Paint dark = new Paint(Paint.ANTI_ALIAS_FLAG);
        dark.setTypeface(Typeface.DEFAULT_BOLD);
        dark.setTextSize(size);
        dark.setColor(0x5a1b3a8c);
        Paint light = new Paint(dark); // visible aussi sur une zone sombre
        light.setColor(0x46ffffff);
        float step = dark.measureText(text) + size * 2.5f;
        float reach = (float) Math.hypot(w, h);
        Canvas c = new Canvas(b);
        c.translate(w / 2f, h / 2f);
        c.rotate(-32);
        int row = 0;
        for (float y = -reach / 2; y < reach / 2; y += size * 4.6f, row++) {
            for (float x = -reach / 2 - (row % 2) * step / 2; x < reach / 2; x += step) {
                c.drawText(text, x + size / 18, y + size / 18, light);
                c.drawText(text, x, y, dark);
            }
        }
        return b;
    }
}
