package com.divya.memoria;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;

import java.io.InputStream;

public class Img {

    /** Why the last load failed, so the screen can say something true instead of a guess. */
    public static final int OK = 0, NO_URI = 1, MISSING = 2, EMPTY = 3, UNREADABLE = 4, DECODE = 5, OOM = 6;
    public static volatile int lastReason = OK;

    public static Bitmap load(Context c, Uri uri, int maxDim) {
        lastReason = OK;
        if (uri == null) { lastReason = NO_URI; return null; }
        // does the uri resolve at all, and is there anything behind it
        long size = -1;
        try {
            android.content.res.AssetFileDescriptor afd = c.getContentResolver().openAssetFileDescriptor(uri, "r");
            if (afd == null) { lastReason = MISSING; return null; }
            size = afd.getLength();
            afd.close();
        } catch (java.io.FileNotFoundException e) {
            lastReason = MISSING;
            return null;
        } catch (Throwable t) {
            lastReason = UNREADABLE;
            return null;
        }
        if (size == 0) { lastReason = EMPTY; return null; }
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            InputStream in = c.getContentResolver().openInputStream(uri);
            BitmapFactory.decodeStream(in, null, o);
            if (in != null) in.close();
            int sample = 1;
            int bw = o.outWidth, bh = o.outHeight;
            while (Math.max(bw, bh) / sample > maxDim) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            o2.inPreferredConfig = Bitmap.Config.ARGB_8888;
            InputStream in2 = c.getContentResolver().openInputStream(uri);
            Bitmap b = BitmapFactory.decodeStream(in2, null, o2);
            if (in2 != null) in2.close();
            if (b == null) { lastReason = DECODE; return null; }
            int rot = orientation(c, uri);
            if (rot != 0) {
                Matrix m = new Matrix();
                m.postRotate(rot);
                if (rot == 90 || rot == 270) m.postScale(1, 1);
                Bitmap r = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
                if (r != b) b.recycle();
                b = r;
            }
            return b;
        } catch (OutOfMemoryError e) {
            lastReason = OOM;
            return null;
        } catch (Throwable t) {
            if (lastReason == OK) lastReason = DECODE;
            return null;
        }
    }

    private static int orientation(Context c, Uri uri) {
        try {
            InputStream in = c.getContentResolver().openInputStream(uri);
            ExifInterface exif = new ExifInterface(in);
            int o = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            if (in != null) in.close();
            if (o == ExifInterface.ORIENTATION_ROTATE_90) return 90;
            if (o == ExifInterface.ORIENTATION_ROTATE_180) return 180;
            if (o == ExifInterface.ORIENTATION_ROTATE_270) return 270;
            return 0;
        } catch (Throwable t) {
            return 0;
        }
    }
}
