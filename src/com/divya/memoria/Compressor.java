package com.divya.memoria;

import android.content.Context;
import android.graphics.Bitmap;
import android.media.ExifInterface;
import android.net.Uri;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

public class Compressor {

    public static final int FORMAT_JPEG = 0;
    public static final int FORMAT_WEBP = 1;
    public static final int FORMAT_PNG = 2;

    public static class Result {
        public byte[] data;
        public int quality;
        public int width, height;
        public int origWidth, origHeight;
        public boolean scaled;
        public String note;
    }

    public static String ext(int format) {
        return format == FORMAT_WEBP ? ".webp" : (format == FORMAT_PNG ? ".png" : ".jpg");
    }

    public static Bitmap.CompressFormat compressFormat(int format) {
        if (format == FORMAT_WEBP) return Bitmap.CompressFormat.WEBP;
        if (format == FORMAT_PNG) return Bitmap.CompressFormat.PNG;
        return Bitmap.CompressFormat.JPEG;
    }

    public static String label(int format) {
        return format == FORMAT_WEBP ? "WebP" : (format == FORMAT_PNG ? "PNG" : "JPEG");
    }

    /**
     * Encodes once from the original bitmap and walks quality down until the file fits.
     * Dimensions are kept unless the target cannot be met at the quality floor; then it scales
     * down in small steps and reports that it did.
     */
    public static Result compress(Context c, Uri uri, long targetBytes, int format, boolean maxSave, boolean stripMeta) {
        Result r = new Result();
        // one shared, heap-aware decode: the same path upscale and shrink use
        Bitmap bmp = Upscaler.decodeForTool(c, uri);
        if (bmp == null) return null;
        r.origWidth = bmp.getWidth();
        r.origHeight = bmp.getHeight();
        int floor = format == FORMAT_PNG ? 100 : (maxSave ? 45 : 70);
        int start = format == FORMAT_PNG ? 100 : (maxSave ? 82 : 95);
        byte[] best = null;
        int bestQuality = start;
        float scale = 1f;
        try {
            for (int round = 0; round < 6; round++) {
                if (scale < 0.999f) {
                    int w = Math.max(1, Math.round(bmp.getWidth() * scale));
                    int h = Math.max(1, Math.round(bmp.getHeight() * scale));
                    Bitmap smaller = Bitmap.createScaledBitmap(bmp, w, h, true);
                    if (smaller != bmp) { bmp.recycle(); bmp = smaller; }   // never hold two full copies
                }
                for (int q = start; q >= floor; q -= (maxSave ? 8 : 5)) {
                    byte[] out = encode(bmp, format, q);
                    if (out == null) break;
                    if (best == null || out.length < best.length) { best = out; bestQuality = q; }
                    if (out.length <= targetBytes) {
                        r.data = out;
                        r.quality = q;
                        finish(r, bmp, scale);
                        return maybeExif(c, uri, r, format, stripMeta);
                    }
                }
                if (format == FORMAT_PNG) {
                    byte[] out = encode(bmp, format, 100);
                    if (out != null) { best = out; bestQuality = 100; }
                }
                scale *= 0.85f;
                if (scale < 0.35f) break;
            }
        } catch (Throwable t) {
            // fall through with whatever we have
        }
        r.data = best;
        r.quality = bestQuality;
        finish(r, bmp, scale);
        return r.data == null ? null : maybeExif(c, uri, r, format, stripMeta);
    }

    private static void finish(Result r, Bitmap bmp, float scale) {
        r.width = bmp.getWidth();
        r.height = bmp.getHeight();
        r.scaled = scale < 0.999f;
        r.note = r.scaled
                ? "resized " + r.origWidth + "\u00D7" + r.origHeight + " \u2192 " + r.width + "\u00D7" + r.height
                : "original size kept";
    }

    private static Result maybeExif(Context c, Uri uri, Result r, int format, boolean stripMeta) {
        if (stripMeta || format != FORMAT_JPEG || r.data == null) {
            if (stripMeta) r.note = r.note + " \u00B7 metadata stripped";
            return r;
        }
        File tmp = null;
        try {
            tmp = File.createTempFile("memoria_exif", ".jpg", c.getCacheDir());
            FileOutputStream fo = new FileOutputStream(tmp);
            fo.write(r.data);
            fo.close();
            InputStream in = c.getContentResolver().openInputStream(uri);
            ExifInterface src = new ExifInterface(in);
            ExifInterface dst = new ExifInterface(tmp.getAbsolutePath());
            String[] tags = new String[]{ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_MAKE,
                    ExifInterface.TAG_MODEL, ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_EXPOSURE_TIME,
                    ExifInterface.TAG_ISO_SPEED_RATINGS, ExifInterface.TAG_FOCAL_LENGTH,
                    ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LONGITUDE,
                    ExifInterface.TAG_GPS_LATITUDE_REF, ExifInterface.TAG_GPS_LONGITUDE_REF,
                    ExifInterface.TAG_ORIENTATION};
            for (String tag : tags) {
                String v = src.getAttribute(tag);
                if (v != null) dst.setAttribute(tag, v);
            }
            dst.saveAttributes();
            if (in != null) in.close();
            r.data = readAll(tmp);
        } catch (Throwable t) {
            // metadata copy is best effort; the image itself is still valid
        } finally {
            if (tmp != null) tmp.delete();
        }
        return r;
    }

    private static byte[] readAll(File f) {
        try {
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            return bo.toByteArray();
        } catch (Throwable t) { return null; }
    }

    private static byte[] encode(Bitmap b, int format, int quality) {
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            b.compress(compressFormat(format), quality, bo);
            return bo.toByteArray();
        } catch (Throwable t) {
            return null;
        }
    }
}
