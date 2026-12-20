package com.divya.memoria;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.graphics.Bitmap;
import android.net.Uri;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

/** PIN-locked folder: files are encrypted on disk inside app storage, never in the gallery. */
public class VaultStore extends SQLiteOpenHelper {

    public static class Item {
        public long id;
        public String name;
        public String mime;
        public long size;
        public long date;
        public File file;
        public File thumb;
    }

    private static VaultStore inst;

    public static synchronized VaultStore get(Context c) {
        if (inst == null) inst = new VaultStore(c.getApplicationContext());
        return inst;
    }

    private VaultStore(Context c) { super(c, "memoria_vault.db", null, 1); }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE vault (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT, mime TEXT, size INTEGER, date INTEGER, file TEXT, thumb TEXT)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int a, int b) { }

    public static File dir(Context c) {
        File d = new File(c.getFilesDir(), "vault");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public static boolean hasPin(Context c) { return Prefs.pinHash(c).length() > 0; }

    public static void setPin(Context c, String pin) {
        try {
            byte[] salt = new byte[16];
            new java.security.SecureRandom().nextBytes(salt);
            StringBuilder sb = new StringBuilder();
            for (byte b : salt) sb.append(String.format("%02x", b));
            String saltHex = sb.toString();
            Prefs.setPinSalt(c, saltHex);
            Prefs.setPinHash(c, hash(pin, saltHex));
        } catch (Throwable t) { }
    }

    public static boolean checkPin(Context c, String pin) {
        return hash(pin, Prefs.pinSalt(c)).equals(Prefs.pinHash(c));
    }

    private static String hash(String pin, String salt) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest((salt + ":" + pin + ":memoria").getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Throwable t) { return ""; }
    }

    private static String key(Context c, String pin) { return "vault:" + pin + ":" + Prefs.pinSalt(c); }

    /** Largest single file the vault can encrypt in memory on this phone. */
    public static long maxVaultBytes() {
        long heap = Runtime.getRuntime().maxMemory();
        return Math.max(8L * 1024 * 1024, Math.min(48L * 1024 * 1024, heap / 8));
    }

    public static boolean add(Context c, MediaItem m, String pin) {
        try {
            // the file is encrypted whole, so a file too large for the heap is refused up front
            // rather than crashing the phone halfway through
            if (m.size > maxVaultBytes()) return false;
            byte[] data = readUri(c, m.uri);
            if (data == null) return false;
            byte[] enc = Crypto.encrypt(data, key(c, pin));
            long stamp = System.currentTimeMillis();
            File f = new File(dir(c), "v" + stamp + "_" + m.id + ".enc");
            FileOutputStream fo = new FileOutputStream(f);
            fo.write(enc);
            fo.close();

            Bitmap bmp = Thumbs.thumbBitmap(c, m);
            File t = new File(dir(c), "t" + stamp + "_" + m.id + ".enc");
            if (bmp != null) {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                bmp.compress(Bitmap.CompressFormat.JPEG, 80, bo);
                byte[] te = Crypto.encrypt(bo.toByteArray(), key(c, pin));
                FileOutputStream to = new FileOutputStream(t);
                to.write(te);
                to.close();
            }

            ContentValues v = new ContentValues();
            v.put("name", m.name);
            v.put("mime", m.mime);
            v.put("size", data.length);
            v.put("date", m.dateSec);
            v.put("file", f.getAbsolutePath());
            v.put("thumb", t.getAbsolutePath());
            // insert() reports failure by returning -1 rather than throwing. If the row is not
            // written, the caller must not delete the original: the photo would be gone from both.
            long row = get(c).getWritableDatabase().insert("vault", null, v);
            if (row < 0) {
                try { f.delete(); } catch (Throwable ignored) { }
                try { t.delete(); } catch (Throwable ignored) { }
                return false;
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public static List<Item> list(Context c) {
        List<Item> out = new ArrayList<Item>();
        try {
            Cursor cur = get(c).getReadableDatabase().rawQuery("SELECT id,name,mime,size,date,file,thumb FROM vault ORDER BY date DESC", null);
            while (cur.moveToNext()) {
                Item i = new Item();
                i.id = cur.getLong(0);
                i.name = cur.getString(1);
                i.mime = cur.getString(2);
                i.size = cur.getLong(3);
                i.date = cur.getLong(4);
                i.file = new File(cur.getString(5));
                i.thumb = new File(cur.getString(6));
                out.add(i);
            }
            cur.close();
        } catch (Throwable t) { }
        return out;
    }

    public static byte[] read(Context c, Item item, String pin) {
        try {
            byte[] enc = readFile(item.file);
            return Crypto.decrypt(enc, key(c, pin));
        } catch (Throwable t) { return null; }
    }

    public static Bitmap thumb(Context c, Item item, String pin) {
        try {
            byte[] enc = readFile(item.thumb);
            if (enc == null || enc.length == 0) return null;
            byte[] data = Crypto.decrypt(enc, key(c, pin));
            return android.graphics.BitmapFactory.decodeByteArray(data, 0, data.length);
        } catch (Throwable t) { return null; }
    }

    public static void remove(Context c, Item item) {
        try {
            get(c).getWritableDatabase().delete("vault", "id=?", new String[]{String.valueOf(item.id)});
        } catch (Throwable t) { }
        if (item.file != null) item.file.delete();
        if (item.thumb != null) item.thumb.delete();
    }

    private static byte[] readUri(Context c, Uri uri) {
        try {
            java.io.InputStream in = c.getContentResolver().openInputStream(uri);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            return bo.toByteArray();
        } catch (Throwable t) { return null; }
    }

    private static byte[] readFile(File f) {
        try {
            if (f == null || !f.exists()) return null;
            FileInputStream in = new FileInputStream(f);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            return bo.toByteArray();
        } catch (Throwable t) { return null; }
    }
}
