package com.divya.memoria;

import android.content.Context;
import android.database.Cursor;
import android.media.ExifInterface;
import android.net.Uri;
import android.provider.MediaStore;

import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.Locale;

/**
 * Where a photo's dates really come from. The capture date is in the file, not in when the phone
 * copied it, so the file's own EXIF is asked first, then MediaStore's date taken, and only then
 * the date the phone added it. The caller is told which one it got, so it never says "Taken"
 * about a copy time.
 */
public class MediaInfo {

    public static class When {
        public long millis;
        public boolean captured;   // true only when this is the photo's own capture date
    }

    public static When taken(Context c, MediaItem m) {
        When w = new When();
        long exif = exifMillis(c, m.uri);
        if (exif > 0) { w.millis = exif; w.captured = true; return w; }
        long store = storeTaken(c, m);
        if (store > 0) { w.millis = store; w.captured = true; return w; }
        w.millis = m.dateSec * 1000L;
        w.captured = false;
        return w;
    }

    private static long exifMillis(Context c, Uri uri) {
        if (uri == null) return 0;
        InputStream in = null;
        try {
            in = c.getContentResolver().openInputStream(uri);
            ExifInterface exif = new ExifInterface(in);
            String raw = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL);
            if (raw == null || raw.trim().length() < 10) raw = exif.getAttribute(ExifInterface.TAG_DATETIME);
            if (raw == null || raw.trim().length() < 10) return 0;
            return new SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.ENGLISH).parse(raw.trim()).getTime();
        } catch (Throwable t) {
            return 0;
        } finally {
            try { if (in != null) in.close(); } catch (Throwable ignored) { }
        }
    }

    private static long storeTaken(Context c, MediaItem m) {
        if (m.id <= 0) return 0;
        Uri base = m.video
                ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                : MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        Cursor cur = null;
        try {
            cur = c.getContentResolver().query(base,
                    new String[]{MediaStore.MediaColumns.DATE_TAKEN},
                    MediaStore.MediaColumns._ID + "=?", new String[]{String.valueOf(m.id)}, null);
            if (cur != null && cur.moveToFirst()) {
                long v = cur.getLong(0);
                return v > 0 ? v : 0;
            }
        } catch (Throwable ignored) {
        } finally {
            if (cur != null) cur.close();
        }
        return 0;
    }

    public static String format(long millis) {
        return new SimpleDateFormat("d MMM yyyy, h:mm a", Locale.ENGLISH).format(new java.util.Date(millis));
    }
}
