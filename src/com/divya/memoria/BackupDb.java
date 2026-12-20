package com.divya.memoria;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

public class BackupDb extends SQLiteOpenHelper {

    private static BackupDb instance;

    public static synchronized BackupDb get(Context c) {
        if (instance == null) instance = new BackupDb(c.getApplicationContext());
        return instance;
    }

    private BackupDb(Context c) { super(c, "memoria_backup.db", null, 1); }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE uploads (k TEXT PRIMARY KEY, path TEXT, size INTEGER, ts INTEGER)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int a, int b) { }

    public static boolean isDone(Context c, String key) {
        try {
            Cursor cur = get(c).getReadableDatabase().rawQuery("SELECT 1 FROM uploads WHERE k=?", new String[]{key});
            boolean ok = cur.moveToFirst();
            cur.close();
            return ok;
        } catch (Throwable t) { return false; }
    }

    public static void mark(Context c, String key, String path, long size) {
        try {
            ContentValues v = new ContentValues();
            v.put("k", key);
            v.put("path", path);
            v.put("size", size);
            v.put("ts", System.currentTimeMillis());
            get(c).getWritableDatabase().insertWithOnConflict("uploads", null, v, SQLiteDatabase.CONFLICT_REPLACE);
        } catch (Throwable t) { }
    }

    public static long totalBytes(Context c) {
        try {
            Cursor cur = get(c).getReadableDatabase().rawQuery("SELECT SUM(size) FROM uploads", null);
            long n = 0;
            if (cur.moveToFirst()) n = cur.getLong(0);
            cur.close();
            return n;
        } catch (Throwable t) { return 0; }
    }

    public static int count(Context c) {
        try {
            Cursor cur = get(c).getReadableDatabase().rawQuery("SELECT COUNT(*) FROM uploads", null);
            int n = 0;
            if (cur.moveToFirst()) n = cur.getInt(0);
            cur.close();
            return n;
        } catch (Throwable t) { return 0; }
    }
}
