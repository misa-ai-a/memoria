package com.divya.memoria;

import android.content.Context;
import android.os.Build;

import java.io.File;
import java.io.FileOutputStream;
import java.io.RandomAccessFile;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

/**
 * A rolling log in the app's own storage, so a failure on his phone can be read afterwards
 * instead of guessed at. Nothing personal goes in it: sizes, timings, dimensions and errors.
 */
public class MemoriaLog {

    private static final long MAX_BYTES = 2L * 1024 * 1024;
    private static final long TRIM_TO = 1024 * 1024;
    private static final ArrayDeque<String> RECENT = new ArrayDeque<String>();
    private static final SimpleDateFormat TS = new SimpleDateFormat("dd MMM HH:mm:ss.SSS", Locale.ENGLISH);
    private static File file;

    public static synchronized void init(Context c) {
        try {
            File dir = new File(c.getFilesDir(), "logs");
            if (!dir.exists()) dir.mkdirs();
            file = new File(dir, "memoria.log");
            log("app", "open, v" + version(c) + ", " + Build.MANUFACTURER + " " + Build.MODEL
                    + ", Android " + Build.VERSION.RELEASE + ", " + Build.SUPPORTED_ABIS[0]
                    + ", heap max " + (Runtime.getRuntime().maxMemory() / (1024 * 1024)) + " MB");
        } catch (Throwable ignored) { }
    }

    private static String version(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (Throwable t) { return "?"; }
    }

    public static synchronized void log(String tag, String message) {
        String line = TS.format(new Date()) + "  " + tag + "  " + message;
        RECENT.addLast(line);
        while (RECENT.size() > 60) RECENT.removeFirst();
        if (file == null) return;
        try {
            FileOutputStream fo = new FileOutputStream(file, true);
            fo.write((line + "\n").getBytes("UTF-8"));
            fo.close();
            if (file.length() > MAX_BYTES) trim();
        } catch (Throwable ignored) { }
    }

    /** Memory at this moment, in a form that makes a leak or a spike obvious. */
    public static void memory(String tag, String what) {
        Runtime r = Runtime.getRuntime();
        long used = (r.totalMemory() - r.freeMemory()) / (1024 * 1024);
        long max = r.maxMemory() / (1024 * 1024);
        log(tag, what + ": used " + used + " MB of " + max + " MB");
    }

    public static void bitmap(String tag, String what, int w, int h) {
        long bytes = (long) w * h * 4;
        log(tag, what + " " + w + "x" + h + " = " + (bytes / (1024 * 1024)) + " MB");
    }

    private static void trim() {
        try {
            RandomAccessFile raf = new RandomAccessFile(file, "rw");
            long keep = Math.min(TRIM_TO, raf.length());
            byte[] tail = new byte[(int) keep];
            raf.seek(raf.length() - keep);
            raf.readFully(tail);
            raf.setLength(0);
            raf.seek(0);
            raf.write(tail);
            raf.close();
        } catch (Throwable ignored) { }
    }

    public static String read(Context c) {
        try {
            File f = new File(new File(c.getFilesDir(), "logs"), "memoria.log");
            if (!f.exists()) return "No log yet.";
            RandomAccessFile raf = new RandomAccessFile(f, "r");
            byte[] all = new byte[(int) Math.min(raf.length(), MAX_BYTES)];
            raf.readFully(all);
            raf.close();
            return new String(all, "UTF-8");
        } catch (Throwable t) {
            return "The log could not be read.";
        }
    }

    public static String lastCrash(Context c) {
        try {
            File f = new File(new File(c.getFilesDir(), "logs"), "last-crash.txt");
            if (!f.exists()) return "";
            RandomAccessFile raf = new RandomAccessFile(f, "r");
            byte[] all = new byte[(int) Math.min(raf.length(), 256 * 1024)];
            raf.readFully(all);
            raf.close();
            return new String(all, "UTF-8");
        } catch (Throwable t) {
            return "";
        }
    }

    /**
     * A marker written the moment the process starts and removed only once the gallery is on
     * screen. If the app dies in a way no exception handler sees - a native crash, the system
     * killing it - this is the only thing left that says it started at all.
     */
    public static synchronized void noteBoot(Context c) {
        try {
            File dir = new File(c.getFilesDir(), "logs");
            if (!dir.exists()) dir.mkdirs();
            File f = new File(dir, "boot.txt");
            int count = 0;
            long first = System.currentTimeMillis();
            if (f.exists()) {
                String raw = new String(readAll(f), "UTF-8").trim();
                String[] parts = raw.split("\n");
                if (parts.length > 0) {
                    try { count = Integer.parseInt(parts[0].trim()); } catch (Throwable ignored) { }
                }
                if (parts.length > 1) {
                    try { first = Long.parseLong(parts[1].trim()); } catch (Throwable ignored) { }
                }
            }
            count++;
            FileOutputStream fo = new FileOutputStream(f);
            fo.write((count + "\n" + first + "\n" + System.currentTimeMillis() + "\n").getBytes("UTF-8"));
            fo.close();
        } catch (Throwable ignored) { }
    }

    /** The gallery made it to the screen, so the boot that started is not a mystery. */
    public static synchronized void clearBoot(Context c) {
        try { new File(new File(c.getFilesDir(), "logs"), "boot.txt").delete(); } catch (Throwable ignored) { }
    }

    /** How many times in a row the app started without ever reaching the gallery. */
    public static synchronized int bootFailures(Context c) {
        try {
            File f = new File(new File(c.getFilesDir(), "logs"), "boot.txt");
            if (!f.exists()) return 0;
            String raw = new String(readAll(f), "UTF-8").trim();
            String[] parts = raw.split("\n");
            if (parts.length == 0) return 0;
            return Integer.parseInt(parts[0].trim());
        } catch (Throwable t) { return 0; }
    }

    /** The last part of the rolling log, for a screen that has to explain a death with no trace. */
    public static String tail(Context c, int chars) {
        String all = read(c);
        if (all.length() <= chars) return all;
        return all.substring(all.length() - chars);
    }

    private static byte[] readAll(File f) throws java.io.IOException {
        RandomAccessFile raf = new RandomAccessFile(f, "r");
        byte[] all = new byte[(int) Math.min(raf.length(), 64 * 1024)];
        raf.readFully(all);
        raf.close();
        return all;
    }

    public static void recordCrash(Context c, Throwable t) {
        try {
            StringBuilder sb = new StringBuilder();
            sb.append(TS.format(new Date())).append("\n");
            sb.append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                    .append("  Android ").append(Build.VERSION.RELEASE)
                    .append("  ").append(Build.SUPPORTED_ABIS[0]).append("\n");
            Runtime r = Runtime.getRuntime();
            sb.append("heap max ").append(r.maxMemory() / (1024 * 1024)).append(" MB, used ")
                    .append((r.totalMemory() - r.freeMemory()) / (1024 * 1024)).append(" MB\n\n");
            for (String line : RECENT) sb.append(line).append('\n');
            sb.append("\n").append(android.util.Log.getStackTraceString(t)).append("\n");
            File dir = new File(c.getFilesDir(), "logs");
            if (!dir.exists()) dir.mkdirs();
            FileOutputStream fo = new FileOutputStream(new File(dir, "last-crash.txt"));
            fo.write(sb.toString().getBytes("UTF-8"));
            fo.close();
        } catch (Throwable ignored) { }
    }
}
