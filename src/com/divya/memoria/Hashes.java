package com.divya.memoria;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;

import java.io.InputStream;

public class Hashes {

    /** 64-bit difference hash: same picture gives near-identical bits. */
    public static long dHash(Bitmap src) {
        try {
            Bitmap small = Bitmap.createScaledBitmap(src, 9, 8, true);
            long hash = 0;
            int bit = 0;
            for (int y = 0; y < 8; y++) {
                for (int x = 0; x < 8; x++) {
                    int a = gray(small.getPixel(x, y));
                    int b = gray(small.getPixel(x + 1, y));
                    if (a > b) hash |= (1L << bit);
                    bit++;
                }
            }
            if (small != src) small.recycle();
            return hash;
        } catch (Throwable t) {
            return 0L;
        }
    }

    public static int distance(long a, long b) {
        return Long.bitCount(a ^ b);
    }

    /** Variance of the Laplacian, on a 256px copy. Low value means a soft, blurry frame. */
    public static double blurScore(Bitmap src) {
        try {
            int size = 256;
            Bitmap small = Bitmap.createScaledBitmap(src, size, size, true);
            int[] px = new int[size * size];
            small.getPixels(px, 0, size, 0, 0, size, size);
            if (small != src) small.recycle();
            double sum = 0, sumSq = 0;
            int n = 0;
            for (int y = 1; y < size - 1; y++) {
                for (int x = 1; x < size - 1; x++) {
                    int c = gray(px[y * size + x]);
                    int lap = 4 * c - gray(px[(y - 1) * size + x]) - gray(px[(y + 1) * size + x])
                            - gray(px[y * size + x - 1]) - gray(px[y * size + x + 1]);
                    sum += lap;
                    sumSq += (double) lap * lap;
                    n++;
                }
            }
            if (n == 0) return 0;
            double mean = sum / n;
            return sumSq / n - mean * mean;
        } catch (Throwable t) {
            return 0;
        }
    }

    private static int gray(int c) {
        return (int) (0.299 * ((c >> 16) & 0xFF) + 0.587 * ((c >> 8) & 0xFF) + 0.114 * (c & 0xFF));
    }

    public static Bitmap sample(Context c, Uri uri, int size) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            InputStream in = c.getContentResolver().openInputStream(uri);
            BitmapFactory.decodeStream(in, null, o);
            if (in != null) in.close();
            int sample = 1;
            while (Math.max(o.outWidth, o.outHeight) / sample > size * 2) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            InputStream in2 = c.getContentResolver().openInputStream(uri);
            Bitmap b = BitmapFactory.decodeStream(in2, null, o2);
            if (in2 != null) in2.close();
            return b;
        } catch (Throwable t) {
            return null;
        }
    }
}
