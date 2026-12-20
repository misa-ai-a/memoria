package com.divya.memoria;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.LruCache;
import android.util.Size;
import android.widget.ImageView;

import java.io.InputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class Thumbs {
    public static volatile int loaded = 0, failed = 0, queued = 0;
    private static final java.util.Set<String> REQUESTED = new java.util.HashSet<String>();
    public static volatile String lastError = "";
    public static volatile String sampleInfo = "";
    public static volatile Runnable onStats;

    private static LruCache<String, Bitmap> cache;
    private static final ExecutorService POOL = Executors.newFixedThreadPool(4);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static LruCache<String, Bitmap> cache() {
        if (cache == null) {
            int max = (int) (Runtime.getRuntime().maxMemory() / 8);
            cache = new LruCache<String, Bitmap>(max) {
                protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
            };
        }
        return cache;
    }

    public static void load(final Context c, final MediaItem m, final ImageView iv) {
        final String key = m.key();
        Bitmap b = cache().get(key);
        if (b != null) { iv.clearColorFilter(); iv.setImageBitmap(b); loaded++; return; }
        iv.setTag(key);
        synchronized (REQUESTED) {
            if (REQUESTED.add(key)) queued = REQUESTED.size();
        }
        POOL.execute(new Runnable() {
            public void run() {
                final Bitmap bmp = decode(c, m);
                if (bmp == null) {
                    failed++;
                    if (onStats != null) MAIN.post(onStats);
                    return;
                }
                loaded++;
                cache().put(key, bmp);
                MAIN.post(new Runnable() {
                    public void run() {
                        if (key.equals(iv.getTag())) {
                            iv.clearColorFilter();
                            iv.setImageBitmap(bmp);
                        }
                        if (onStats != null) onStats.run();
                    }
                });
            }
        });
    }

    private static void fail(String where, Throwable t) {
        failed++;
        String msg = t == null ? "null bitmap" : (t.getClass().getSimpleName() + ": " + t.getMessage());
        lastError = where + " " + msg;
        if (onStats != null) MAIN.post(onStats);
    }

    /** One synchronous decode so the diagnostic line can report a definite result. */
    public static void testFirst(Context c, MediaItem m) {
        try {
            Bitmap b = decode(c, m);
            sampleInfo = b == null ? "sample: null bitmap"
                    : ("sample ok " + b.getWidth() + "\u00D7" + b.getHeight());
        } catch (Throwable t) {
            sampleInfo = "sample error " + t.getClass().getSimpleName() + ": " + t.getMessage();
        }
    }

    public static Bitmap thumbBitmap(Context c, MediaItem m) {
        return decode(c, m);
    }

    private static Bitmap decode(Context c, MediaItem m) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                Bitmap b = c.getContentResolver().loadThumbnail(m.uri, new Size(320, 320), null);
                if (b != null) return b;
            }
        } catch (Throwable t) { fail("loadThumbnail", t); }
        try {
            if (!m.video) {
                Bitmap b = MediaStore.Images.Thumbnails.getThumbnail(c.getContentResolver(), m.id,
                        MediaStore.Images.Thumbnails.MINI_KIND, null);
                if (b != null) return b;
            } else {
                Bitmap b = MediaStore.Video.Thumbnails.getThumbnail(c.getContentResolver(), m.id,
                        MediaStore.Video.Thumbnails.MINI_KIND, null);
                if (b != null) return b;
            }
        } catch (Throwable t) { fail("getThumbnail", t); }
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            InputStream in = c.getContentResolver().openInputStream(m.uri);
            BitmapFactory.decodeStream(in, null, o);
            if (in != null) in.close();
            int sample = 1;
            while (o.outWidth / sample > 320 || o.outHeight / sample > 320) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            InputStream in2 = c.getContentResolver().openInputStream(m.uri);
            Bitmap b = BitmapFactory.decodeStream(in2, null, o2);
            if (in2 != null) in2.close();
            if (b != null) return b;
            fail("decode", null);
        } catch (Throwable t) { fail("decode", t); }
        return null;
    }

    public static void clear() {
        if (cache != null) cache.evictAll();
        loaded = 0;
        failed = 0;
        queued = 0;
        synchronized (REQUESTED) { REQUESTED.clear(); }
    }
}
