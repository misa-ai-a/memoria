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
            SKIPPED_UNCONFIRMED = 0, SKIPPED_UNCONFIRMED_CARD = 0, SKIPPED_PENDING = 0, CLEANED_ROWS = 0;
    private static int DROPPED_LOGGED = 0;
    /** rows the phone proved it will not open; only these are ever flagged on screen */
    private static final java.util.Set<String> UNOPENABLE =
            java.util.Collections.synchronizedSet(new java.util.HashSet<String>());
    private static volatile boolean foundUnopenable = false;
    private static int UNCONFIRMED_LOGGED = 0;
    /** remembered across reloads, so a large library is opened once and not on every load */
    private static final java.util.Set<String> CONFIRMED =
            java.util.Collections.synchronizedSet(new java.util.HashSet<String>());
    /** rows waiting for an open test, filled in on their own thread after the grid is up */
    private static final java.util.List<MediaItem> PENDING =
            java.util.Collections.synchronizedList(new java.util.ArrayList<MediaItem>());
    /** how many files one load will open before handing the rest to the background */
    private static final int PROBE_BUDGET = 500;
    private static int probeBudget = PROBE_BUDGET;
    /** keys confirmed on an earlier run, so a cold start does not open the same files again */
    private static boolean seenLoaded = false;
    private static final java.util.List<String> FRESH = new java.util.ArrayList<String>();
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
        SKIPPED_NO_PATH = 0; SKIPPED_ABSENT = 0; SKIPPED_EMPTY = 0; SKIPPED_UNCONFIRMED = 0;
        SKIPPED_UNCONFIRMED_CARD = 0; SKIPPED_PENDING = 0; CLEANED_ROWS = 0;

        probeBudget = PROBE_BUDGET;
        PENDING.clear();
        loadSeen(c);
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
        // the arithmetic, in one line: what the query returned, what is listed, and what each skip was
        int rows = out.size() + SKIPPED_EMPTY + SKIPPED_UNCONFIRMED + SKIPPED_NO_PATH + SKIPPED_ABSENT;
        MemoriaLog.log("media", "load: rows=" + rows + " listed=" + out.size()
                + " unopenable=" + SKIPPED_UNCONFIRMED + " empty=" + SKIPPED_EMPTY
                + " no-path=" + SKIPPED_NO_PATH + " absent=" + SKIPPED_ABSENT
                + " pending=" + SKIPPED_PENDING
                + " on-card=" + SKIPPED_UNCONFIRMED_CARD);
        // anything the budget did not reach is checked on its own thread, so the next load is right
        if (!PENDING.isEmpty()) finishProbing(c);
        saveSeen(c);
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
     * Listed only when the file is confirmed to be there - and confirmed by opening it, not by
     * trusting a size.
     *
     * The old version judged by File.length(), which is right on Android 9 and wrong on a modern
     * phone: under scoped storage a path can stat as zero bytes for a photo that opens perfectly
     * well. On one phone that hid 2009 real photos. A size of zero is not evidence of anything;
     * a byte read through the provider is.
     */
    private static boolean present(Context c, MediaItem m) {
        if (CONFIRMED.contains(m.key())) return true;
        if (UNOPENABLE.contains(m.key())) { flagUnopenable(c, m); return true; }

        // cheap first: a file that reports bytes needs no opening
        if (m.path != null && m.path.length() > 0) {
            try {
                java.io.File f = new java.io.File(m.path);
                if (f.exists() && f.length() > 0) { confirm(m); return true; }
            } catch (Throwable ignored) { }
        }

        // the column and the path both lie on newer phones, so ask the provider for a byte -
        // but only so many per load, or a big library turns a correctness fix into a stall
        if (probeBudget <= 0) {
            // not checked yet is not the same as could not be checked: listed quietly, verified
            // in the background, and only flagged if it turns out the phone will not open it
            SKIPPED_PENDING++;
            PENDING.add(m);
            return true;
        }
        probeBudget--;
        int probe = openProbe(c, m);
        if (probe == 1) { confirm(m); return true; }
        if (probe == 0) {
            SKIPPED_EMPTY++;
            dropped(m, "the provider opened it and it has no bytes");
            return false;
        }

        // The provider would not open it. Whether the path stats as present or absent, that is the
        // same fact from the app's side - the phone will not give us this file - and on a modern
        // phone the stat itself is not trustworthy enough to split the two. One class, shown and
        // counted, never dropped: hiding is worse than a ghost, and a ghost can be deleted.
        flagUnopenable(c, m);
        return true;
    }

    private static void flagUnopenable(Context c, MediaItem m) {
        SKIPPED_UNCONFIRMED++;
        if (m.path != null && Volumes.isRemovable(c, m.path)) SKIPPED_UNCONFIRMED_CARD++;
        m.unconfirmed = true;
        UNOPENABLE.add(m.key());
        unconfirmed(c, m, lastOpenError);
    }

    /** 1 = it gave a byte, 0 = it opened and was empty, -1 = it would not open. */
    /** why the last open test failed, in the provider's own words */
    private static volatile String lastOpenError = "";

    private static int openProbe(Context c, MediaItem m) {
        java.io.InputStream in = null;
        lastOpenError = "";
        try {
            in = c.getContentResolver().openInputStream(m.uri);
            if (in == null) { lastOpenError = "the provider gave nothing"; return -1; }
            return in.read() >= 0 ? 1 : 0;
        } catch (Throwable t) {
            lastOpenError = t.getClass().getSimpleName()
                    + (t.getMessage() == null ? "" : "(" + t.getMessage() + ")");
            return -1;
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) { }
        }
    }

    /** The rest of the open tests, off the drawing thread and off the load's critical path. */
    private static void finishProbing(final Context c) {
        final java.util.List<MediaItem> rest = new java.util.ArrayList<MediaItem>(PENDING);
        PENDING.clear();
        new Thread(new Runnable() {
            public void run() {
                int since = 0;
                for (MediaItem m : rest) {
                    if (CONFIRMED.contains(m.key())) continue;
                    int probe = openProbe(c, m);
                    if (probe >= 0) confirm(m);
                    else { UNOPENABLE.add(m.key()); foundUnopenable = true; }
                    // saved as it goes: a killed app keeps what it had already proved
                    if (++since >= 200) { since = 0; saveSeen(c); }
                }
                saveSeen(c);
                // if the background found a row the phone will not open, the grid reloads so it can
                // be flagged - the flag is earned by evidence, never assumed
                if (foundUnopenable) { foundUnopenable = false; NEEDS_RELOAD = true; }
            }
        }, "memoria-probe").start();
    }

    /** One line per unconfirmed row, up to a cap: what it is and why it would not open. */
    private static void unconfirmed(Context c, MediaItem m, String why) {
        if (UNCONFIRMED_LOGGED >= 20) return;
        UNCONFIRMED_LOGGED++;
        MemoriaLog.log("media", "could not check: id=" + m.id
                + " name=" + (m.name == null ? "(none)" : m.name)
                + " mime=" + (m.mime == null ? "(none)" : m.mime)
                + " size=" + m.size
                + " path=" + (m.path == null ? "(none)" : m.path)
                + " | " + Volumes.words(c, m.path)
                + " | " + why);
    }

    private static void confirm(MediaItem m) {
        if (CONFIRMED.add(m.key())) FRESH.add(m.key());
    }

    private static java.io.File seenFile(Context c) { return new java.io.File(c.getFilesDir(), "seen_media.txt"); }

    /** Loaded once per process: a confirmed photo stays confirmed across restarts. */
    private static void loadSeen(Context c) {
        if (seenLoaded) return;
        seenLoaded = true;
        java.io.BufferedReader r = null;
        try {
            java.io.File f = seenFile(c);
            if (!f.exists()) return;
            r = new java.io.BufferedReader(new java.io.InputStreamReader(
                    new java.io.FileInputStream(f), "UTF-8"));
            String line;
            while ((line = r.readLine()) != null) {
                if (line.length() > 0) CONFIRMED.add(line);
            }
        } catch (Throwable ignored) {
        } finally {
            if (r != null) try { r.close(); } catch (Throwable ignored) { }
        }
    }

    /** Appends what this load confirmed. Nothing is written unless something new was proved. */
    private static void saveSeen(Context c) {
        if (FRESH.isEmpty()) return;
        java.util.List<String> batch = new java.util.ArrayList<String>(FRESH);
        FRESH.clear();
        java.io.FileOutputStream out = null;
        try {
            java.io.File f = seenFile(c);
            boolean trim = f.exists() && f.length() > 4000000;   // a few hundred thousand keys
            out = new java.io.FileOutputStream(f, !trim);
            StringBuilder b = new StringBuilder();
            if (trim) {
                // keep only what is still known, so the file cannot grow without end
                for (String k : CONFIRMED) b.append(k).append('\n');
            } else {
                for (String k : batch) b.append(k).append('\n');
            }
            out.write(b.toString().getBytes("UTF-8"));
        } catch (Throwable ignored) {
        } finally {
            if (out != null) try { out.close(); } catch (Throwable ignored) { }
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
