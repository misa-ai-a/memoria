package com.divya.memoria;

import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

public class Save {

    public static Uri bitmap(Context c, Bitmap b, String name) {
        try {
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            b.compress(Bitmap.CompressFormat.JPEG, 95, bo);
            return bytes(c, bo.toByteArray(), name);
        } catch (Throwable t) { return null; }
    }

    public static Uri bytes(Context c, byte[] data, String name) {
        String mime = "image/jpeg";
        String lower = name.toLowerCase();
        if (lower.endsWith(".png")) mime = "image/png";
        else if (lower.endsWith(".mp4")) mime = "video/mp4";
        else if (lower.endsWith(".webp")) mime = "image/webp";
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
                v.put(MediaStore.MediaColumns.RELATIVE_PATH,
                        mime.startsWith("video") ? Environment.DIRECTORY_MOVIES + "/Memoria" : Environment.DIRECTORY_PICTURES + "/Memoria");
                v.put(MediaStore.MediaColumns.IS_PENDING, 1);
                Uri collection = mime.startsWith("video")
                        ? MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                        : MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
                Uri uri = c.getContentResolver().insert(collection, v);
                if (uri == null) return null;
                try {
                    OutputStream out = c.getContentResolver().openOutputStream(uri);
                    out.write(data);
                    out.close();
                } catch (Throwable writeFailed) {
                    // a failed write must not leave a pending row or a half file behind
                    try { c.getContentResolver().delete(uri, null, null); } catch (Throwable ignored) { }
                    return null;
                }
                v.clear();
                v.put(MediaStore.MediaColumns.IS_PENDING, 0);
                c.getContentResolver().update(uri, v, null, null);
                return uri;
            }
            File dir = new File(Environment.getExternalStoragePublicDirectory(
                    mime.startsWith("video") ? Environment.DIRECTORY_MOVIES : Environment.DIRECTORY_PICTURES), "Memoria");
            if (!dir.exists()) dir.mkdirs();
            File f = new File(dir, name);
            int i = 1;
            while (f.exists()) {
                f = new File(dir, name.replace(".", "_" + i + "."));
                i++;
            }
            FileOutputStream fo = new FileOutputStream(f);
            try {
                fo.write(data);
                fo.close();
            } catch (Throwable writeFailed) {
                // never leave a truncated file wearing the finished name
                try { fo.close(); } catch (Throwable ignored) { }
                f.delete();
                return null;
            }
            // the reload waits for the scanner's own callback, so a save can never land in a
            // gallery that has not been told about it yet
            MediaRepo.SCAN_PENDING = true;
            MediaScannerConnection.scanFile(c, new String[]{f.getAbsolutePath()}, new String[]{mime},
                    new MediaScannerConnection.OnScanCompletedListener() {
                        public void onScanCompleted(String path, Uri uri) {
                            MediaRepo.SCAN_PENDING = false;
                            MediaRepo.requestReload();
                        }
                    });
            return Uri.fromFile(f);
        } catch (Throwable t) {
            return null;
        }
    }


    /** Saves a file that is already on disk without loading it into memory, for large videos. */
    public static Uri file(Context c, File src, String name) {
        String mime = "image/jpeg";
        String lower = name.toLowerCase();
        if (lower.endsWith(".png")) mime = "image/png";
        else if (lower.endsWith(".mp4")) mime = "video/mp4";
        else if (lower.endsWith(".webp")) mime = "image/webp";
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
                v.put(MediaStore.MediaColumns.RELATIVE_PATH,
                        mime.startsWith("video") ? Environment.DIRECTORY_MOVIES + "/Memoria" : Environment.DIRECTORY_PICTURES + "/Memoria");
                v.put(MediaStore.MediaColumns.IS_PENDING, 1);
                Uri collection = mime.startsWith("video")
                        ? MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                        : MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
                Uri uri = c.getContentResolver().insert(collection, v);
                if (uri == null) return null;
                try {
                    OutputStream out = c.getContentResolver().openOutputStream(uri);
                    copy(src, out);
                    out.close();
                } catch (Throwable writeFailed) {
                    try { c.getContentResolver().delete(uri, null, null); } catch (Throwable ignored) { }
                    return null;
                }
                v.clear();
                v.put(MediaStore.MediaColumns.IS_PENDING, 0);
                c.getContentResolver().update(uri, v, null, null);
                return uri;
            }
            File dir = new File(Environment.getExternalStoragePublicDirectory(
                    mime.startsWith("video") ? Environment.DIRECTORY_MOVIES : Environment.DIRECTORY_PICTURES), "Memoria");
            if (!dir.exists()) dir.mkdirs();
            File f = new File(dir, name);
            int i = 1;
            while (f.exists()) {
                f = new File(dir, name.replace(".", "_" + i + "."));
                i++;
            }
            FileOutputStream fo = new FileOutputStream(f);
            try {
                copy(src, fo);
                fo.close();
            } catch (Throwable writeFailed) {
                try { fo.close(); } catch (Throwable ignored) { }
                f.delete();
                return null;
            }
            // the reload waits for the scanner's own callback, so a save can never land in a
            // gallery that has not been told about it yet
            MediaRepo.SCAN_PENDING = true;
            MediaScannerConnection.scanFile(c, new String[]{f.getAbsolutePath()}, new String[]{mime},
                    new MediaScannerConnection.OnScanCompletedListener() {
                        public void onScanCompleted(String path, Uri uri) {
                            MediaRepo.SCAN_PENDING = false;
                            MediaRepo.requestReload();
                        }
                    });
            return Uri.fromFile(f);
        } catch (Throwable t) {
            return null;
        }
    }

    private static void copy(File src, OutputStream out) throws java.io.IOException {
        java.io.FileInputStream in = new java.io.FileInputStream(src);
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
    }

    public static String stamp() {
        return new java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.ENGLISH).format(new java.util.Date());
    }
}
