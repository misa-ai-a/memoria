package com.divya.memoria;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * A real recycle bin. Deleting from the app copies the file into app storage and
 * removes the original, so an item can be put back for 30 days. Nothing here
 * claims the copy is encrypted; it is plain app-private storage.
 */
public class TrashStore {

    public static final int DEFAULT_DAYS = 30;

    /**
     * The one rule for "is this past its time". Pure on purpose: it can be checked without a
     * phone, and both the purge and any future caller ask the same question.
     */
    public static boolean pastRetention(long deletedAt, long now, long keepMs) {
        return keepMs > 0 && deletedAt > 0 && now - deletedAt > keepMs;
    }

    /** A file may only be removed when it really sits inside the trash folder. */
    public static boolean insideTrash(File f, String rootPathWithSlash) {
        if (f == null || rootPathWithSlash == null) return false;
        try { return f.getCanonicalPath().startsWith(rootPathWithSlash); } catch (Throwable t) { return false; }
    }

    /** How long an item stays, straight from Settings. Zero days means "never remove automatically". */
    public static long keepMs(Context c) {
        if (!Prefs.trashAuto(c)) return 0L;
        return Prefs.trashDays(c) * 24L * 60 * 60 * 1000;
    }
    public static boolean readFailed = false;

    public static class Entry {
        public String id;
        public String name;
        public String path;      // where the copy lives
        public String original;  // human readable original folder
        public long size;
        public long deletedAt;
        public boolean video;
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("memoria_trash", Context.MODE_PRIVATE);
    }

    public static File dir(Context c) {
        File d = new File(c.getFilesDir(), "trash");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    /** Reads the bin. Removing what has expired happens off the drawing thread, never in here. */
    public static List<Entry> list(Context c) {
        readFailed = false;
        List<Entry> out = new ArrayList<Entry>();
        try {
            String raw = prefs(c).getString("items", "[]");
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                Entry e = new Entry();
                e.id = o.optString("id");
                e.name = o.optString("name");
                e.path = o.optString("path");
                e.original = o.optString("original");
                e.size = o.optLong("size");
                e.deletedAt = o.optLong("deletedAt");
                e.video = o.optBoolean("video");
                if (e.path != null && new File(e.path).exists()) out.add(e);
            }
        } catch (Throwable t) {
            // a damaged record list should not take the screen down, but the screen must not
            // claim the bin is empty when it could not be read either
            readFailed = true;
        }
        Collections.sort(out, new Comparator<Entry>() {
            public int compare(Entry a, Entry b) { return Long.compare(b.deletedAt, a.deletedAt); }
        });
        return out;
    }

    public static int count(Context c) { return list(c).size(); }

    /** Expired entries are removed on a thread of their own; the screen is told if anything went. */
    public static void purgeAsync(final Context c, final android.os.Handler ui, final Runnable after) {
        final Context app = c.getApplicationContext();
        new Thread(new Runnable() {
            public void run() {
                int removed = 0;
                try { removed = purge(app); } catch (Throwable ignored) { }
                if (removed > 0 && ui != null && after != null) ui.post(after);
            }
        }, "memoria-purge").start();
    }

    public static long daysLeft(Context c, Entry e) {
        long keep = keepMs(c);
        if (keep <= 0) return -1;   // kept until he deletes it
        long left = e.deletedAt + keep - System.currentTimeMillis();
        return Math.max(0, left / (24L * 60 * 60 * 1000));
    }

    /** The line the bin shows, so the words always match the setting that is actually in force. */
    public static String policyLine(Context c) {
        if (!Prefs.trashAuto(c)) return "Nothing is deleted automatically. Items stay until you delete them.";
        int d = Prefs.trashDays(c);
        return "Items are permanently deleted after " + d + (d == 1 ? " day" : " days") + " in the trash.";
    }

    /** Copies the item into the bin, then removes the original. Returns true when the copy is safe. */
    /** What the last delete attempt actually saw, so the log can say why it failed. */
    public static volatile int lastRows = 0;
    public static volatile boolean lastStillThere = false;
    /** AppOps' own answer about the write permission, -1 when the phone will not say. */
    public static volatile int lastOpWrite = -1;
    /** True when the last attempt was refused while the permission looked granted: the phone is blocking it. */
    public static volatile boolean lastBlocked = false;
    /** what the last attempt did, field by field, so the log can be read without guessing */
    public static volatile String lastPath = "";
    /** the item is on the memory card and the app has no access to that folder */
    public static volatile boolean lastCardBlocked = false;
    /** the item names a volume that is not in the phone at all */
    public static volatile boolean lastVolumeGone = false;
    /** the file was not there and its gallery entry was removed: a clean, not a failure */
    public static volatile boolean lastCleaned = false;
    /** the file was not there and the entry could not be removed */
    public static volatile boolean lastCleanFailed = false;
    /** why it failed, in words the log can carry */
    public static volatile String lastReason = "";
    public static volatile boolean lastFileDelete = false;
    /** what the plain File.delete() actually found, in words */
    public static volatile String lastFileNote = "";
    public static volatile String lastError = "";

    /** Can this app remove a photo from the gallery on this phone? */
    public static boolean canDelete(Context c) {
        if (c == null) return false;
        if (android.os.Build.VERSION.SDK_INT >= 29) return true;   // MediaStore handles its own consent
        try {
            return c.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    == android.content.pm.PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean moveToTrash(Context c, MediaItem m) {
        // cleared per item: a line in the log must describe this item, never the one before it
        lastRows = 0;
        lastStillThere = false;
        lastBlocked = false;
        lastFileDelete = false;
        lastFileNote = "";
        lastPath = "";
        lastError = "";
        lastCardBlocked = false;
        lastVolumeGone = false;
        lastCleaned = false;
        lastCleanFailed = false;
        lastReason = "";
        lastOpWrite = opWrite(c);
        if (m == null || m.uri == null) { lastBlocked = false; return false; }
        // The card is not ours to write, whatever the permission says, and a copy costs real bytes
        // and real time. Find out before paying for it, not after.
        // Proven absence first: the folder is there and listable, the file is not. Nothing to copy
        // and nothing to delete - the entry is what is wrong, and the entry is what gets removed.
        if (m.path != null && m.path.length() > 0) {
            File f = new File(m.path);
            File parent = f.getParentFile();
            boolean listable = parent != null && parent.exists() && parent.canRead();
            boolean there = false;
            try { there = f.exists(); } catch (Throwable ignored) { }
            if (listable && !there) {
                lastPath = m.path;
                lastStillThere = true;
                boolean gone = cleanRow(c, m);
                lastCleaned = gone;
                lastCleanFailed = !gone;
                lastReason = gone
                        ? "the file is not there; its gallery entry was removed"
                        : "the file is not there; its gallery entry could not be removed";
                return false;
            }
        }
        boolean card = Volumes.isRemovable(c, m.path);
        boolean cardAllowed = card && CardStore.covers(c, m.path);
        // A path on neither the phone's storage nor a card the phone reports names a volume that is
        // not here. Unless it can be written where it stands, it is not ours to remove and no copy
        // is worth paying for.
        if (!card && m.path != null && m.path.length() > 0 && "unknown".equals(Volumes.of(c, m.path))) {
            File f = new File(m.path);
            File parent = f.getParentFile();
            boolean reachable = false;
            try { reachable = f.exists() && parent != null && parent.canWrite(); } catch (Throwable ignored) { }
            if (!reachable) {
                lastVolumeGone = true;
                lastStillThere = true;
                lastPath = m.path;
                lastReason = "not on the phone's own storage, and the card it names is not in the phone";
                return false;
            }
        }
        if (card && !cardAllowed) {
            lastCardBlocked = true;
            lastStillThere = true;   // it is still there: we never got as far as removing it
            lastReason = "on the memory card and the app has no access to that folder";
            lastPath = m.path == null ? "" : m.path;
            return false;
        }
        String id = "t" + System.currentTimeMillis() + "_" + Math.abs(m.uri.hashCode());
        String ext = m.video ? ".mp4" : ".jpg";
        File target = new File(dir(c), id + ext);
        boolean copied = false;
        try {
            InputStream in = c.getContentResolver().openInputStream(m.uri);
            if (in != null) {
                OutputStream out = new FileOutputStream(target);
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                out.close();
                in.close();
                copied = target.length() > 0;
            }
        } catch (Throwable t) {
            copied = false;
        }
        if (!copied) {
            if (target.exists()) target.delete();
            // the source could not be read at all. Absence is not proven here, so the entry is left
            // alone: removing a row for a photo that is merely unreadable would hide a real photo.
            lastPath = m.path == null ? "" : m.path;
            lastReason = "the file could not be read";
            return false;
        }
        Entry e = new Entry();
        e.id = id;
        e.name = m.name == null ? (m.video ? "Video" : "Photo") : m.name;
        e.path = target.getAbsolutePath();
        e.original = m.bucket == null ? "" : m.bucket;
        e.size = target.length();
        e.deletedAt = System.currentTimeMillis();
        e.video = m.video;
        save(c, e);
        // The original has to actually leave the phone. If it does not, the same photo would
        // sit in the gallery and in the bin at once, so the copy is dropped and we say so.
        boolean gone = card ? CardStore.delete(c, m.path) : deleteFile(c, m);
        if (!gone) {
            target.delete();
            remove(c, e);
            if (card) lastReason = "the memory card refused the delete: " + CardStore.lastError;
            return false;
        }
        lastPath = m.path == null ? "" : m.path;
        return true;
    }

    /**
     * Removes one file from the phone for good: row, file, rescan, then a check that it went.
     * Every delete in the app comes through here so no screen can half delete a photo. the MediaStore row first, then the file itself when the
     * phone will let us, then a rescan so other apps drop it too. Returns true only when the
     * photo is really gone; a refused delete returns false and the bin copy is thrown away.
     */
    /** What the phone's app-ops layer says about writing, which is not always the runtime permission. */
    public static int opWrite(Context c) {
        try {
            android.app.AppOpsManager ops = (android.app.AppOpsManager)
                    c.getSystemService(Context.APP_OPS_SERVICE);
            if (ops == null) return -1;
            return ops.checkOpNoThrow(android.app.AppOpsManager.OPSTR_WRITE_EXTERNAL_STORAGE,
                    android.os.Process.myUid(), c.getPackageName());
        } catch (Throwable t) {
            return -1;
        }
    }

    /**
     * One line of facts at the start of a run: whether the app can write at all, and whether it can
     * write where other apps keep their photos. Reading the failure is not the same as reading the
     * permission, and this tells the two apart without a second guess.
     */
    public static String probe(Context c) { return probe(c, null); }

    public static String probe(Context c, String samplePath) {
        StringBuilder sb = new StringBuilder();
        sb.append("permission ").append(canDelete(c) ? "granted" : "NOT granted");
        sb.append(", phone says ").append(opWriteWords(opWrite(c)));
        try {
            String st = android.os.Environment.getExternalStorageState();
            sb.append(", storage ").append("mounted".equals(st) ? "mounted" : st);
        } catch (Throwable ignored) { }
        // read-only, and it looks at the folder the work is actually in first: the two fixed
        // folders are only a fallback, because they are always on the phone's own storage
        if (samplePath != null && samplePath.length() > 0) {
            sb.append(", this item is ").append(Volumes.words(c, samplePath));
            File parent = new File(samplePath).getParentFile();
            sb.append(", its own folder ").append(look(parent));
            boolean there = false;
            try { there = new File(samplePath).exists(); } catch (Throwable ignored) { }
            sb.append(", the file itself ").append(there ? "is there" : "is not there");
            if (Volumes.isRemovable(c, samplePath)) {
                sb.append(", card access ").append(CardStore.has(c)
                        ? (CardStore.covers(c, samplePath) ? "allowed for this folder" : "allowed, but not this folder")
                        : "not allowed yet");
            }
        } else {
            sb.append(", Pictures ").append(look(android.os.Environment
                    .getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_PICTURES)));
            sb.append(", DCIM/Camera ").append(look(new File(android.os.Environment
                    .getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DCIM), "Camera")));
        }
        return sb.toString();
    }

    /** Plain words, because he may read this line before anyone else does. */
    public static String opWriteWords(int mode) {
        if (mode == 0) return "writes allowed";
        if (mode == 1) return "writes ignored";
        if (mode == 2) return "writes denied";
        return "nothing about writes";
    }

    /** What the app can see of a folder, without writing anything into it. */
    private static String look(File dir) {
        if (dir == null) return "cannot be named";
        try {
            if (!dir.exists()) return "is not there";
            if (!dir.isDirectory()) return "is not a folder";
            if (!dir.canRead()) return "cannot be read";
            return dir.canWrite() ? "readable and writable" : "readable, not writable";
        } catch (Throwable t) {
            return "cannot be looked at (" + t.getClass().getSimpleName() + ")";
        }
    }

    public static boolean deleteFile(Context c, MediaItem m) {
        String path = m.path;
        int rows = 0;
        lastRows = 0;
        lastStillThere = false;

        if (m.uri != null) {
            try { rows += c.getContentResolver().delete(m.uri, null, null); }
            catch (Throwable t) { lastError += "uri:" + t.getClass().getSimpleName()
                    + (t.getMessage() == null ? "" : "(" + t.getMessage() + ")") + " "; }
        }
        if (m.id > 0) {
            try {
                Uri external = MediaStore.Files.getContentUri("external");
                rows += c.getContentResolver().delete(external,
                        MediaStore.MediaColumns._ID + "=?", new String[]{String.valueOf(m.id)});
            } catch (Throwable t) { lastError += "id:" + t.getClass().getSimpleName()
                    + (t.getMessage() == null ? "" : "(" + t.getMessage() + ")") + " "; }
        }

        if (path == null && m.id > 0) path = pathFor(c, m.id);
        lastPath = path == null ? "" : path;
        if (path != null) {
            try {
                File f = new File(path);
                if (!f.exists()) {
                    // the row delete already took the file with it: nothing left for this to do
                    lastFileNote = "nothing left to delete";
                } else if (f.delete()) {
                    rows++;
                    lastFileDelete = true;
                    lastFileNote = "removed it";
                } else {
                    lastFileNote = "refused";
                }
            } catch (Throwable t) {
                lastFileNote = "refused (" + t.getClass().getSimpleName() + ")";
                lastError += "file:" + t.getClass().getSimpleName() + " ";
            }
            try {
                android.media.MediaScannerConnection.scanFile(c, new String[]{path}, null, null);
            } catch (Throwable ignored) { }
        }

        lastRows = rows;
        lastStillThere = stillThere(c, m, path);
        if (lastStillThere) {
            // nothing was removed and the phone says we may remove files: something above the
            // permission is blocking it, and saying so is the only useful thing left
            lastBlocked = rows == 0 && canDelete(c);
            return false;
        }
        // nothing was left to check and nothing reported deleted: do not claim it worked
        if (rows == 0 && m.uri == null && path == null) return false;
        return true;
    }

    private static String pathFor(Context c, long id) {
        android.database.Cursor cur = null;
        try {
            Uri external = MediaStore.Files.getContentUri("external");
            cur = c.getContentResolver().query(external,
                    new String[]{MediaStore.MediaColumns.DATA},
                    MediaStore.MediaColumns._ID + "=?", new String[]{String.valueOf(id)}, null);
            if (cur != null && cur.moveToFirst()) return cur.getString(0);
        } catch (Throwable ignored) {
        } finally {
            if (cur != null) cur.close();
        }
        return null;
    }

    /**
     * Removes the gallery's entry for a file that is not there. The row delete is synchronous, so
     * the result can be checked; the scan afterwards is for the file index. "I asked" is not
     * "it happened", so the answer is a query.
     */
    static boolean cleanRow(Context c, MediaItem m) {
        try { c.getContentResolver().delete(m.uri, null, null); } catch (Throwable ignored) { }
        if (rowGone(c, m)) {
            try {
                if (m.path != null) android.media.MediaScannerConnection.scanFile(c, new String[]{m.path}, null, null);
            } catch (Throwable ignored) { }
            return true;
        }
        try {
            if (m.path != null) android.media.MediaScannerConnection.scanFile(c, new String[]{m.path}, null, null);
        } catch (Throwable ignored) { }
        return rowGone(c, m);
    }

    private static boolean rowGone(Context c, MediaItem m) {
        if (m.uri == null) return false;
        android.database.Cursor cur = null;
        try {
            cur = c.getContentResolver().query(m.uri, new String[]{MediaStore.MediaColumns._ID}, null, null, null);
            return cur == null || cur.getCount() == 0;
        } catch (Throwable t) {
            return false;
        } finally {
            if (cur != null) cur.close();
        }
    }

    /** True when the photo can still be found, by row or by file. Any doubt counts as still there. */
    private static boolean stillThere(Context c, MediaItem m, String path) {
        if (m.uri != null) {
            android.database.Cursor cur = null;
            try {
                cur = c.getContentResolver().query(m.uri, new String[]{MediaStore.MediaColumns._ID},
                        null, null, null);
                if (cur != null && cur.getCount() > 0) return true;
            } catch (Throwable ignored) {
            } finally {
                if (cur != null) cur.close();
            }
        }
        if (path != null) {
            try { if (new File(path).exists()) return true; } catch (Throwable ignored) { }
        }
        return false;
    }

    /** Rewrites the whole list; used when some entries survive and some do not. */
    private static void saveAll(Context c, List<Entry> keep) {
        try {
            JSONArray arr = new JSONArray();
            for (Entry e : keep) {
                JSONObject o = new JSONObject();
                o.put("id", e.id);
                o.put("name", e.name);
                o.put("path", e.path);
                o.put("original", e.original);
                o.put("size", e.size);
                o.put("deletedAt", e.deletedAt);
                o.put("video", e.video);
                arr.put(o);
            }
            prefs(c).edit().putString("items", arr.toString()).apply();
        } catch (Throwable ignored) { }
    }

    private static void save(Context c, Entry e) {
        try {
            JSONArray arr = new JSONArray(prefs(c).getString("items", "[]"));
            JSONObject o = new JSONObject();
            o.put("id", e.id);
            o.put("name", e.name);
            o.put("path", e.path);
            o.put("original", e.original);
            o.put("size", e.size);
            o.put("deletedAt", e.deletedAt);
            o.put("video", e.video);
            arr.put(o);
            prefs(c).edit().putString("items", arr.toString()).apply();
        } catch (Throwable t) {
            // ignore, the file is still in the bin folder
        }
    }

    private static void remove(Context c, Entry e) {
        try {
            JSONArray arr = new JSONArray(prefs(c).getString("items", "[]"));
            JSONArray keep = new JSONArray();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                if (!e.id.equals(o.optString("id"))) keep.put(o);
            }
            prefs(c).edit().putString("items", keep.toString()).apply();
        } catch (Throwable t) {
            // ignore
        }
    }

    /** Puts the item back where it came from when that folder is writable, otherwise into Pictures/Memoria. */
    /** Where the last successful restore put the file, so the screen can open it. */
    public static volatile String lastRestoredPath = null;

    public static boolean restore(Context c, Entry e) {
        File src = new File(e.path);
        if (!src.exists()) return false;
        File outDir = null;
        if (e.original != null && e.original.length() > 0) {
            File candidate = new File(e.original);
            if (candidate.exists() && candidate.canWrite()) outDir = candidate;
        }
        if (outDir == null) {
            File pictures = Environment.getExternalStoragePublicDirectory(
                    e.video ? Environment.DIRECTORY_MOVIES : Environment.DIRECTORY_PICTURES);
            outDir = new File(pictures, "Memoria");
            if (!outDir.exists()) outDir.mkdirs();
        }
        File target = new File(outDir, e.name);
        int n = 1;
        while (target.exists()) {
            String base = e.name;
            int dot = base.lastIndexOf('.');
            String stem = dot > 0 ? base.substring(0, dot) : base;
            String ext = dot > 0 ? base.substring(dot) : "";
            target = new File(outDir, stem + " (" + (++n) + ")" + ext);
        }
        try {
            FileInputStream in = new FileInputStream(src);
            FileOutputStream out = new FileOutputStream(target);
            byte[] buf = new byte[64 * 1024];
            int r;
            while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
            out.close();
            in.close();
        } catch (Throwable t) {
            return false;
        }
        src.delete();
        remove(c, e);
        // the file is back on disk but the gallery index does not know it exists until it is scanned;
        // without this the restored photo stays invisible and Restore looks like it did nothing
        try {
            android.media.MediaScannerConnection.scanFile(c, new String[]{target.getAbsolutePath()}, null, null);
        } catch (Throwable ignored) { }
        MediaRepo.NEEDS_RELOAD = true;
        lastRestoredPath = target.getAbsolutePath();
        return true;
    }

    /** Returns true only when the file is really gone; a record is never dropped for a file that stays. */
    public static boolean deleteForever(Context c, Entry e) {
        boolean gone;
        try { gone = new File(e.path).delete() || !new File(e.path).exists(); }
        catch (Throwable t) { gone = !new File(e.path).exists(); }
        if (gone) {
            remove(c, e);
            MediaRepo.NEEDS_RELOAD = true;
        }
        return gone;
    }

    /** Empties what it can; a record whose file survives stays, so nothing is orphaned unseen. */
    public static int empty(Context c) {
        int gone = 0;
        List<Entry> keep = new ArrayList<Entry>();
        for (Entry e : list(c)) {
            boolean deleted;
            try { deleted = new File(e.path).delete() || !new File(e.path).exists(); }
            catch (Throwable t) { deleted = !new File(e.path).exists(); }
            if (deleted) gone++; else keep.add(e);
        }
        saveAll(c, keep);
        MediaRepo.NEEDS_RELOAD = true;
        return gone;
    }

    /**
     * Removes only what is genuinely past the retention the user set, counting from the moment
     * each item was deleted. Nothing runs at all when auto-delete is off. A file is only touched
     * when it sits inside the trash folder, and its record is dropped only once the file is gone,
     * so a failure partway leaves the rest of the bin exactly as it was.
     */
    public static int purge(Context c) {
        long keep = keepMs(c);
        if (keep <= 0) return 0;
        String rootPath;
        try { rootPath = dir(c).getCanonicalPath() + File.separator; } catch (Throwable t) { return 0; }
        int removed = 0;
        JSONArray keepArr = new JSONArray();
        try {
            JSONArray arr = new JSONArray(prefs(c).getString("items", "[]"));
            long now = System.currentTimeMillis();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                long at = o.optLong("deletedAt", 0);
                String path = o.optString("path", "");
                if (!pastRetention(at, now, keep)) { keepArr.put(o); continue; }
                File f = new File(path);
                if (!insideTrash(f, rootPath)) { keepArr.put(o); continue; }
                boolean gone = !f.exists();
                if (!gone) {
                    try { gone = f.delete(); } catch (Throwable t) { gone = false; }
                }
                if (gone) removed++;
                else keepArr.put(o);
            }
        } catch (Throwable t) {
            // a damaged record list is left untouched: better to keep everything than to guess
            return removed;
        }
        try { prefs(c).edit().putString("items", keepArr.toString()).apply(); } catch (Throwable ignored) { }
        return removed;
    }

}
