package com.divya.memoria;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.BitmapFactory;
import android.net.Uri;

/**
 * Makes a photo bigger by resampling it and then sharpening it a little. There is no model here
 * and nothing is inferred: the pixels are interpolated and the edges are tidied. That means the
 * detail in the result is the detail that was in the original, only spread over more pixels.
 */
public class Upscaler {

    /** The output is capped so a 4 GB phone can hold one source, one working copy and the result. */
    public static final int MAX_OUT_PIXELS = 3840 * 2160;

    /** How many output pixels this phone can hold: a quarter of the heap, four bytes a pixel. */
    public static int safeOutPixels(Context c) {
        long heap = Runtime.getRuntime().maxMemory();
        long budget = Math.max(2L * 1000 * 1000, heap / 4L);
        long px = budget / 4L;
        return (int) Math.min(MAX_OUT_PIXELS, px);
    }

    /** The largest long side this phone can actually produce for a given photo. */
    public static int safeLongSide(Context c, int srcW, int srcH) {
        int px = safeOutPixels(c);
        double k = Math.sqrt(px / ((double) Math.max(1, srcW) * Math.max(1, srcH)));
        int longSide = (int) Math.round(Math.max(srcW, srcH) * Math.max(1.0, k));
        return Math.min(3840, Math.max(Math.max(srcW, srcH), longSide));
    }
    /** A source bigger than this is sampled down first: 4 GB of phone cannot hold more at once. */
    public static final int SOURCE_MAX_PIXELS = 12 * 1000 * 1000;

    public static class Result {
        public Bitmap bitmap;
        public byte[] data;
        public int width, height;
        public String error;   // null on success
        public String cappedNote;   // set when the size was reduced to fit the phone
    }

    /** Long side of a named target, or 0 when the name is unknown. */
    public static int targetLongSide(String name) {
        if ("1080p".equals(name)) return 1920;
        if ("2K".equals(name)) return 2560;
        if ("4K".equals(name)) return 3840;
        return 0;
    }

    public static int[] sizeFor(int srcW, int srcH, float mult, int longSide) {
        return sizeFor(null, srcW, srcH, mult, longSide);
    }

    public static int[] sizeFor(Context c, int srcW, int srcH, float mult, int longSide) {
        int w, h;
        if (longSide > 0) {
            if (srcW >= srcH) { w = longSide; h = Math.round(srcH * (longSide / (float) srcW)); }
            else { h = longSide; w = Math.round(srcW * (longSide / (float) srcH)); }
        } else {
            w = Math.round(srcW * mult);
            h = Math.round(srcH * mult);
        }
        int[] wh = shrinkToLimit(new int[]{Math.max(1, w), Math.max(1, h)});
        if (c != null) {
            int cap = safeOutPixels(c);
            if ((long) wh[0] * wh[1] > cap) {
                double k = Math.sqrt(cap / ((double) wh[0] * wh[1]));
                wh = new int[]{Math.max(1, (int) Math.round(wh[0] * k)), Math.max(1, (int) Math.round(wh[1] * k))};
            }
        }
        return wh;
    }

    /** True when the size asked for is more than this phone should hold in one bitmap. */
    public static boolean tooBigForPhone(int srcW, int srcH, float mult, int longSide) {
        int w, h;
        if (longSide > 0) {
            if (srcW >= srcH) { w = longSide; h = Math.round(srcH * (longSide / (float) srcW)); }
            else { h = longSide; w = Math.round(srcW * (longSide / (float) srcH)); }
        } else {
            w = Math.round(srcW * mult);
            h = Math.round(srcH * mult);
        }
        return (long) w * h > MAX_OUT_PIXELS;
    }

    private static int[] shrinkToLimit(int[] wh) {
        long px = (long) wh[0] * wh[1];
        if (px <= MAX_OUT_PIXELS) return wh;
        double k = Math.sqrt(MAX_OUT_PIXELS / (double) px);
        return new int[]{Math.max(1, (int) Math.round(wh[0] * k)), Math.max(1, (int) Math.round(wh[1] * k))};
    }

    /** Width and height without decoding the pixels. */
    public static int[] bounds(Context c, Uri uri) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            java.io.InputStream in = c.getContentResolver().openInputStream(uri);
            BitmapFactory.decodeStream(in, null, o);
            if (in != null) in.close();
            if (o.outWidth <= 0 || o.outHeight <= 0) return new int[]{0, 0};
            return new int[]{o.outWidth, o.outHeight};
        } catch (Throwable t) {
            return new int[]{0, 0};
        }
    }

    /**
     * The one decode every image tool uses before it starts work: sampled down to what this phone
     * can hold, never the full sensor size. Upscale, compress and shrink all come through here.
     */
    public static Bitmap decodeForTool(Context c, Uri uri) {
        return decode(c, uri, Math.min(SOURCE_MAX_PIXELS, safeOutPixels(c)));
    }

    /** Decodes at a sample size that keeps the source small enough to work with. */
    public static Bitmap decode(Context c, Uri uri, int maxPixels) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            java.io.InputStream in = c.getContentResolver().openInputStream(uri);
            BitmapFactory.decodeStream(in, null, bounds);
            if (in != null) in.close();
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
            int sample = 1;
            while ((long) (bounds.outWidth / sample) * (bounds.outHeight / sample) > maxPixels) sample *= 2;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            o.inPreferredConfig = Bitmap.Config.ARGB_8888;
            java.io.InputStream in2 = c.getContentResolver().openInputStream(uri);
            Bitmap b = BitmapFactory.decodeStream(in2, null, o);
            if (in2 != null) in2.close();
            return b;
        } catch (OutOfMemoryError e) {
            return null;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Resamples up to the requested size in steps, then applies a light unsharp mask. Steps keep
     * the result from looking like one big smear, and each intermediate is released as we go.
     */
    public static Result upscale(Context c, Uri uri, int outW, int outH) {
        Result r = new Result();
        int[] capped = sizeFor(c, outW, outH, 1f, Math.max(outW, outH));
        r.width = outW;
        r.height = outH;
        Bitmap src = null, out = null;
        try {
            // source first, sampled: never a 12 megapixel decode next to a 4K output
            src = decode(c, uri, SOURCE_MAX_PIXELS);
            if (src == null) { r.error = "This photo could not be opened"; return r; }
            long outPixels = (long) outW * outH;
            int cap = safeOutPixels(c);
            if (outPixels > cap) {
                int ls = safeLongSide(c, src.getWidth(), src.getHeight());
                int[] wh = sizeFor(c, src.getWidth(), src.getHeight(), 1f, ls);
                r.width = wh[0];
                r.height = wh[1];
                outW = wh[0];
                outH = wh[1];
                outPixels = (long) outW * outH;
                r.cappedNote = "This phone can make " + outW + "\u00D7" + outH + " from this photo, not more";
            }
            out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888);
            MemoriaLog.bitmap("upscale", "output", outW, outH);
            MemoriaLog.memory("upscale", "after allocation");
            // band by band: one band of the source is scaled, sharpened and dropped before the next
            int band = Math.max(64, outH / 16);
            for (int y = 0; y < outH; y += band) {
                int h = Math.min(band, outH - y);
                int sy = (int) Math.floor(y * (src.getHeight() / (double) outH));
                int sh = Math.max(1, (int) Math.ceil(h * (src.getHeight() / (double) outH)) + 2);
                if (sy + sh > src.getHeight()) sh = src.getHeight() - sy;
                Bitmap slice = Bitmap.createBitmap(src, 0, sy, src.getWidth(), sh);
                Bitmap scaled = Bitmap.createScaledBitmap(slice, outW, Math.max(1, Math.round(h * sh / (float) sh)), true);
                if (scaled != slice) slice.recycle();
                sharpenBand(scaled, 24);
                Canvas cv = new Canvas(out);
                cv.drawBitmap(scaled, 0, y, null);
                scaled.recycle();
            }
            r.bitmap = out;
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            out.compress(Bitmap.CompressFormat.JPEG, 95, bo);
            r.data = bo.toByteArray();
            return r;
        } catch (OutOfMemoryError e) {
            r.bitmap = null;
            r.error = "This phone cannot make " + outW + "\u00D7" + outH + " from this photo";
            return r;
        } catch (Throwable t) {
            r.bitmap = null;
            r.error = "Could not make a bigger copy";
            return r;
        } finally {
            try { if (src != null) src.recycle(); } catch (Throwable ignored) { }
        }
    }

    /** A light unsharp mask on one band, in place, so no second full bitmap is ever made. */
    private static void sharpenBand(Bitmap b, int amount) {
        try {
            int w = b.getWidth(), h = b.getHeight();
            int[] px = new int[w * h];
            b.getPixels(px, 0, w, 0, 0, w, h);
            int[] copy = px.clone();
            float a = amount / 100f;
            for (int y = 1; y < h - 1; y++) {
                for (int x = 1; x < w - 1; x++) {
                    int i = y * w + x;
                    int c = copy[i];
                    int rr = (c >> 16) & 0xFF, gg = (c >> 8) & 0xFF, bb = c & 0xFF;
                    int blur = ((copy[i - 1] >> 16 & 0xFF) + (copy[i + 1] >> 16 & 0xFF)
                            + (copy[i - w] >> 16 & 0xFF) + (copy[i + w] >> 16 & 0xFF)) / 4;
                    int bg = ((copy[i - 1] >> 8 & 0xFF) + (copy[i + 1] >> 8 & 0xFF)
                            + (copy[i - w] >> 8 & 0xFF) + (copy[i + w] >> 8 & 0xFF)) / 4;
                    int bbl = ((copy[i - 1] & 0xFF) + (copy[i + 1] & 0xFF)
                            + (copy[i - w] & 0xFF) + (copy[i + w] & 0xFF)) / 4;
                    rr = clamp255((int) (rr + a * (rr - blur)));
                    gg = clamp255((int) (gg + a * (gg - bg)));
                    bb = clamp255((int) (bb + a * (bb - bbl)));
                    px[i] = (c & 0xFF000000) | (rr << 16) | (gg << 8) | bb;
                }
            }
            b.setPixels(px, 0, w, 0, 0, w, h);
        } catch (Throwable ignored) { }
    }

    private static int clamp255(int v) { return v < 0 ? 0 : (v > 255 ? 255 : v); }

}
