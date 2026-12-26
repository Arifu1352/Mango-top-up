package com.mangobd.smsreader;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import java.io.*;

/** Background picture: the owner's chosen photo, or the built-in one. */
final class Theme {
    private static File file(Context c) { return new File(c.getFilesDir(), "theme.jpg"); }

    static Bitmap photo(Context c) {
        Bitmap own = BitmapFactory.decodeFile(file(c).getPath());
        return own != null ? own : BitmapFactory.decodeResource(c.getResources(), R.drawable.theme);
    }

    static boolean custom(Context c) { return file(c).exists(); }
    static void reset(Context c) { file(c).delete(); }

    static void save(Context c, Uri from) throws Exception {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        try (InputStream in = c.getContentResolver().openInputStream(from)) { BitmapFactory.decodeStream(in, null, o); }
        o.inSampleSize = 1;
        while (Math.max(o.outWidth, o.outHeight) / o.inSampleSize > 1600) o.inSampleSize *= 2;
        o.inJustDecodeBounds = false;
        try (InputStream in = c.getContentResolver().openInputStream(from)) {
            Bitmap b = BitmapFactory.decodeStream(in, null, o);
            if (b == null) throw new Exception("ছবি পড়া যায়নি");
            try (OutputStream out = new FileOutputStream(file(c))) { b.compress(Bitmap.CompressFormat.JPEG, 88, out); }
        }
    }

    /** Fills the screen without stretching, darkened so the text stays readable. */
    static Drawable background(Context c) {
        final Bitmap b = photo(c);
        return new Drawable() {
            @Override public void draw(Canvas canvas) {
                Rect r = getBounds();
                float s = Math.max(r.width() / (float) b.getWidth(), r.height() / (float) b.getHeight());
                Matrix m = new Matrix();
                m.setScale(s, s);
                m.postTranslate((r.width() - b.getWidth() * s) / 2, (r.height() - b.getHeight() * s) / 2);
                canvas.drawBitmap(b, m, new Paint(Paint.FILTER_BITMAP_FLAG));
                canvas.drawColor(Store.prefs(c).getBoolean("night", false) ? 0xF2000000 : 0xC80B1228);
            }
            @Override public void setAlpha(int a) { }
            @Override public void setColorFilter(ColorFilter f) { }
            @Override public int getOpacity() { return PixelFormat.OPAQUE; }
        };
    }
}
