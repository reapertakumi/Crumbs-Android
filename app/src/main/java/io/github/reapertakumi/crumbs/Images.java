package io.github.reapertakumi.crumbs;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;

import java.io.ByteArrayOutputStream;

/** Makes thumbnails and favicons the same way the Crumbs web app does. */
final class Images {
    private Images() {}

    static final int W = 640, H = 360, ICON = 64;

    /** A 640x360 JPEG: wide images are cropped to fill, square or tall ones (logos) are letterboxed. */
    static byte[] thumb(byte[] data) {
        Bitmap src = decode(data, W * 2, H * 2);
        if (src == null) return null;
        try {
            int w = src.getWidth(), h = src.getHeight();
            // decode() may have shrunk the image, so judge the real size from the bounds
            int[] real = bounds(data);
            if (real[0] < 100 || real[1] < 60) return null;
            Bitmap out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(out);
            c.drawColor(Color.WHITE);
            float ratio = (float) w / h;
            boolean cover = ratio > 1.25f && ratio < 2.4f;
            float scale = cover ? Math.max((float) W / w, (float) H / h)
                    : Math.min(Math.min((float) W / w, (float) H / h), 3f * real[0] / w);
            float dw = w * scale, dh = h * scale;
            c.drawBitmap(src, null, new RectF((W - dw) / 2, (H - dh) / 2, (W + dw) / 2, (H + dh) / 2),
                    new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG));
            return encode(out, Bitmap.CompressFormat.JPEG, 85);
        } finally {
            src.recycle();
        }
    }

    /** A photo you picked yourself: always fills the frame (center crop). */
    static byte[] photo(byte[] data) {
        Bitmap src = decode(data, W * 2, H * 2);
        if (src == null) return null;
        try {
            int w = src.getWidth(), h = src.getHeight();
            Bitmap out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(out);
            c.drawColor(Color.WHITE);
            float scale = Math.max((float) W / w, (float) H / h);
            float dw = w * scale, dh = h * scale;
            c.drawBitmap(src, null, new RectF((W - dw) / 2, (H - dh) / 2, (W + dw) / 2, (H + dh) / 2),
                    new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG));
            return encode(out, Bitmap.CompressFormat.JPEG, 85);
        } finally {
            src.recycle();
        }
    }

    /** A 64x64 PNG favicon. */
    static byte[] icon(byte[] data) {
        Bitmap src = decode(data, ICON * 2, ICON * 2);
        if (src == null) return null;
        try {
            int w = src.getWidth(), h = src.getHeight();
            Bitmap out = Bitmap.createBitmap(ICON, ICON, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(out);
            float scale = Math.min((float) ICON / w, (float) ICON / h);
            float dw = w * scale, dh = h * scale;
            c.drawBitmap(src, null, new RectF((ICON - dw) / 2, (ICON - dh) / 2, (ICON + dw) / 2, (ICON + dh) / 2),
                    new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG));
            return encode(out, Bitmap.CompressFormat.PNG, 100);
        } finally {
            src.recycle();
        }
    }

    static Bitmap show(byte[] data) {
        return data == null ? null : BitmapFactory.decodeByteArray(data, 0, data.length);
    }

    private static int[] bounds(byte[] data) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, o);
        return new int[]{o.outWidth, o.outHeight};
    }

    /** Decodes, shrinking big images by powers of two so they stay at least maxW x maxH. */
    private static Bitmap decode(byte[] data, int maxW, int maxH) {
        if (data == null || data.length == 0) return null;
        int[] b = bounds(data);
        if (b[0] <= 0 || b[1] <= 0) return null;
        int sample = 1;
        while (b[0] / (sample * 2) >= maxW && b[1] / (sample * 2) >= maxH) sample *= 2;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inSampleSize = sample;
        try {
            return BitmapFactory.decodeByteArray(data, 0, data.length, o);
        } catch (OutOfMemoryError e) {
            return null;
        }
    }

    private static byte[] encode(Bitmap b, Bitmap.CompressFormat f, int q) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        b.compress(f, q, out);
        b.recycle();
        return out.toByteArray();
    }
}
