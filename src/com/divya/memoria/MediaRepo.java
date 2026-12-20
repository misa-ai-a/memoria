package com.divya.memoria;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class MediaRepo {
    public static final List<MediaItem> ALL = new ArrayList<MediaItem>();
    public static final Set<String> FAVS = new HashSet<String>();
    public static volatile boolean NEEDS_RELOAD = false;
    /** True while a saved file is waiting to be indexed, so a slow scan still triggers a reload. */
    public static volatile boolean SCAN_PENDING = false;
    /** The gallery registers itself here so a finished scan can reload it in place. */
    public static volatile Runnable reloadListener = null;

    /** Called when a saved file has actually been indexed. Falls back to the flag. */
    public static void requestReload() {
        NEEDS_RELOAD = true;
        Runnable r = reloadListener;
        if (r != null) {
            try { r.run(); } catch (Throwable ignored) { }
        }
    }
    public static volatile String LAST_ERROR = "";
    /** what a load had to skip, counted so a phone where this drops real photos is visible */
    public static volatile int SKIPPED_NO_PATH = 0, SKIPPED_ABSENT = 0, SKIPPED_EMPTY = 0,
            SKIPPED_UNCONFIRMED = 0, CLEANED_ROWS = 0;
    private static int DROPPED_LOGGED = 0;
    public static volatile int IMAGE_COUNT = 0, VIDEO_COUNT = 0;

    private static Uri imagesUri() {
        if (Build.VERSION.SDK_INT >= 29) return MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL);
        return MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
    }

    private static Uri videosUri() {
        if (Build.VERSION.SDK_INT >= 29) return MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL);
        return MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
    }

    public static synchronized List<MediaItem> load(Context c) {
        List<MediaItem> out = new ArrayList<MediaItem>();
        LAST_ERROR = "";
        SKIPPED_NO_PATH = 0; SKIPPED_ABSENT = 0; SKIPPED_EMPTY = 0; SKIPPED_UNCONFIRMED = 0; CLEANED_ROWS = 0;
        DROPPED_LOGGED = 0;
        int before = out.size();
        try { queryImages(c, out); } catch (Throwable t) { LAST_ERROR = "images: " + t.getClass().getSimpleName() + " " + t.getMessage(); }
        IMAGE_COUNT = out.size() - before;
        before = out.size();
        try { queryVideos(c, out); } catch (Throwable t) { LAST_ERROR = (LAST_ERROR.length() > 0 ? LAST_ERROR + " | " : "") + "videos: " + t.getMessage(); }
        VIDEO_COUNT = out.size() - before;
        Collections.sort(out, new Comparator<MediaItem>() {
            public int compare(MediaItem a, MediaItem b) { return Long.compare(b.dateSec, a.dateSec); }
        });
        ALL.clear();
        ALL.addAll(out);
        return out;
    }

    /**
     * Other galleries ask the provider only for rows that are finished and not in the bin. This one
     * used to ask for every row in the table and then decide afterwards, which is how half-written
     * and binned entries reached the grid. The columns exist only on the versions that have them,
     * so the selection is built for the phone it runs on rather than compiled in.
     */
    private static String selection() {
        StringBuilder b = new StringBuilder();
        if (Build.VERSION.SDK_INT >= 29) b.append(MediaStore.MediaColumns.IS_PENDING).append(" = 0");
        if (Build.VERSION.SDK_INT >= 30) {
            if (b.length() > 0) b.append(" AND ");
            b.append(MediaStore.MediaColumns.IS_TRASHED).append(" = 0");
        }
        return b.length() == 0 ? null : b.toString();
    }

    private static void queryImages(Context c, List<MediaItem> out) {
        ContentResolver cr = c.getContentResolver();
        String[] cols = new String[]{
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.BUCKET_ID,
                MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
                MediaStore.Images.Media.DATE_ADDED,
                MediaStore.Images.Media.SIZE,
                MediaStore.Images.Media.MIME_TYPE,
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.WIDTH,
                MediaStore.Images.Media.HEIGHT,
                MediaStore.Images.Media.DATA
        };
        Cursor cur = cr.query(imagesUri(), cols, selection(), null, MediaStore.Images.Media.DATE_ADDED + " DESC");
        if (cur == null) return;
        try {
            while (cur.moveToNext()) {
                MediaItem m = new MediaItem();
                m.id = cur.getLong(0);
                m.bucketId = cur.getLong(1);
                m.bucket = cur.getString(2) == null ? "Camera" : cur.getString(2);
                m.dateSec = cur.getLong(3);
                m.size = cur.getLong(4);
                m.mime = cur.getString(5);
                m.name = cur.getString(6) == null ? "IMG_" + m.id : cur.getString(6);
                m.width = cur.getInt(7);
                m.height = cur.getInt(8);
                try { m.path = cur.getString(9); } catch (Throwable ignored) { }
                m.pathFromRow = m.path != null && m.path.length() > 0;
                m.uri = ContentUris.withAppendedId(imagesUri(), m.id);
                m.video = false;
                // a row whose file is gone, or empty, is not a photo we can show
                if (!present(c, m)) continue;
                out.add(m);
            }
        } finally { cur.close(); }
    }

    private static void queryVideos(Context c, List<MediaItem> out) {
        ContentResolver cr = c.getContentResolver();
        String[] cols = new String[]{
                MediaStore.Video.Media._ID,
                MediaStore.Video.Media.BUCKET_ID,
                MediaStore.Video.Media.BUCKET_DISPLAY_NAME,
                MediaStore.Video.Media.DATE_ADDED,
                MediaStore.Video.Media.SIZE,
                MediaStore.Video.Media.MIME_TYPE,
                MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.WIDTH,
                MediaStore.Video.Media.HEIGHT,
                MediaStore.Video.Media.DURATION,
                MediaStore.Video.Media.DATA
        };
        Cursor cur = cr.query(videosUri(), cols, selection(), null, MediaStore.Video.Media.DATE_ADDED + " DESC");
        if (cur == null) return;
        try {
            while (cur.moveToNext()) {
                MediaItem m = new MediaItem();
                m.id = cur.getLong(0);
                m.bucketId = cur.getLong(1);
                m.bucket = cur.getString(2) == null ? "Videos" : cur.getString(2);
                m.dateSec = cur.getLong(3);
                m.size = cur.getLong(4);
                m.mime = cur.getString(5);
                m.name = cur.getString(6) == null ? "VID_" + m.id : cur.getString(6);
                m.width = cur.getInt(7);
                m.height = cur.getInt(8);
                m.durationMs = cur.getLong(9);
                try { m.path = cur.getString(10); } catch (Throwable ignored) { }
                m.pathFromRow = m.path != null && m.path.length() > 0;
                m.uri = ContentUris.withAppendedId(videosUri(), m.id);
                m.video = true;
                if (!present(c, m)) continue;
                out.add(m);
            }
        } finally { cur.close(); }
    }

    /**
     * Listed only when the file is confirmed to be there. "I could not look" is not "it is fine":
     * the old version returned true when the row carried no path and when the check itself failed,
     * which is how rows for files that no longer exist reached the grid and could never be deleted.
     */
    private static boolean present(Context c, MediaItem m) {
        if (m.path != null && m.path.length() > 0) {
            try {
                java.io.File f = new java.io.File(m.path);
                if (f.exists()) {
                    if (f.length() <= 0) { SKIPPED_EMPTY++; dropped(m, "the file is empty"); return false; }
                    return true;
                }
                // absent - but absence is only proof when the folder it should be in is right there
                // and listable. If the volume cannot be read, the photo is shown and marked instead
                // of hidden: a hidden real photo is worse than a visible ghost.
                java.io.File parent = f.getParentFile();
                boolean listable = parent != null && parent.exists() && parent.canRead();
                if (listable) {
                    SKIPPED_ABSENT++;
                    dropped(m, "the file is not there and its folder is listable");
                    return false;
                }
                SKIPPED_UNCONFIRMED++;
                m.unconfirmed = true;
                return true;
            } catch (Throwable t) {
                // could not look at all: the folder is there but cannot be read - shown and marked
                SKIPPED_UNCONFIRMED++;
                m.unconfirmed = true;
                return true;
            }
        }
        // no path on the row: ask the provider to open it, which stats the file for us
        java.io.InputStream in = null;
        try {
            in = c.getContentResolver().openInputStream(m.uri);
            if (in == null) { SKIPPED_NO_PATH++; dropped(m, "no path, provider returned nothing"); return false; }
            try { in.read(); } catch (Throwable ignored) { }
            m.path = pathFor(c, m.id);
            m.pathFromRow = false;
            return true;
        } catch (Throwable t) {
            // the provider could not resolve it to a file at all. Other gallery apps do not show
            // these either, so neither does this one - counted on screen, not turned into a tile.
            SKIPPED_NO_PATH++;
            dropped(m, "no path, provider could not open it (" + t.getClass().getSimpleName() + ")");
            return false;
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) { }
        }
    }

    /**
     * Records what was dropped and why, one log line per row up to a cap, so his phone can say what
     * these rows actually are. Nothing is deleted here: hiding is enough, and a row that turns out
     * to be legitimate is not worth destroying to tidy a list.
     */
    private static void dropped(MediaItem m, String why) {
        if (DROPPED_LOGGED >= 20) return;
        DROPPED_LOGGED++;
        MemoriaLog.log("media", "not listed: id=" + m.id
                + " name=" + (m.name == null ? "(none)" : m.name)
                + " mime=" + (m.mime == null ? "(none)" : m.mime)
                + " size=" + m.size
                + " path=" + (m.path == null ? "(none)" : m.path)
                + " fromRow=" + m.pathFromRow
                + " | " + why);
    }

    private static String pathFor(Context c, long id) {
        android.database.Cursor cur = null;
        try {
            android.net.Uri external = MediaStore.Files.getContentUri("external");
            cur = c.getContentResolver().query(external, new String[]{MediaStore.MediaColumns.DATA},
                    MediaStore.MediaColumns._ID + "=?", new String[]{String.valueOf(id)}, null);
            if (cur != null && cur.moveToFirst()) return cur.getString(0);
        } catch (Throwable ignored) {
        } finally {
            if (cur != null) cur.close();
        }
        return null;
    }



    /** One place that decides which day a photo belongs to. */
    /** Whole calendar days between then and now, counted from local midnight so a year boundary works. */
    private static int dayDiff(long sec) {
        Calendar now = Calendar.getInstance();
        Calendar then = Calendar.getInstance();
        then.setTimeInMillis(sec * 1000L);
        zero(now);
        zero(then);
        return (int) Math.round((now.getTimeInMillis() - then.getTimeInMillis()) / 86400000.0);
    }

    private static void zero(Calendar c) {
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
    }

    /** Stable grouping key, so two different years never merge into one group. */
    public static String dayKey(long sec) {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.ENGLISH).format(new Date(sec * 1000L));
    }

    /** The one date line the whole app uses: Today, Yesterday, then 12 June 2022. */
    public static String stamp(long sec) {
        return dayLabel(sec);
    }

    /** Full label for the section header: Today, Yesterday, 18 July 2026. */
    public static String dayLabel(long sec) {
        int diff = dayDiff(sec);
        if (diff == 0) return "Today";
        if (diff == 1) return "Yesterday";
        return new SimpleDateFormat("d MMMM yyyy", Locale.ENGLISH).format(new Date(sec * 1000L));
    }

    /** Short label for grid tiles, from the same day value as the header. */
    public static String badgeLabel(long sec) {
        int diff = dayDiff(sec);
        if (diff == 0) return "Today";
        if (diff == 1) return "Yesterday";
        return new SimpleDateFormat("d MMM", Locale.ENGLISH).format(new Date(sec * 1000L));
    }

    private static int dayOfYear(Calendar c) { return c.get(Calendar.DAY_OF_YEAR); }
}
