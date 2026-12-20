package com.divya.memoria;

import android.content.Context;
import android.os.Environment;

import java.io.File;

/**
 * Which volume a file lives on. On Android a phone's own storage and a memory card are two different
 * filesystems with two different sets of rules, and the rules for the card are much narrower: an app
 * can read from it and cannot write to it, however granted its storage permission looks.
 */
public final class Volumes {

    private Volumes() { }

    public static String primaryRoot() {
        try {
            return Environment.getExternalStorageDirectory().getAbsolutePath();
        } catch (Throwable t) {
            return "/storage/emulated/0";
        }
    }

    /** The card's root, when the path is on a card the phone reports to this app. */
    public static String removableRoot(Context c, String path) {
        if (c == null || path == null || path.length() == 0) return null;
        File[] dirs = null;
        try { dirs = c.getExternalFilesDirs(null); } catch (Throwable ignored) { }
        if (dirs == null) return null;
        for (File d : dirs) {
            if (d == null) continue;
            String p = d.getAbsolutePath();
            int i = p.indexOf("/Android/");
            if (i <= 0) continue;
            String root = p.substring(0, i);
            if (path.equals(root) || path.startsWith(root + "/")) return root;
        }
        return null;
    }

    public static boolean isPrimary(String path) {
        if (path == null) return false;
        String root = primaryRoot();
        return path.equals(root) || path.startsWith(root + "/");
    }

    public static boolean isRemovable(Context c, String path) {
        return path != null && !isPrimary(path) && removableRoot(c, path) != null;
    }

    /** Every card the phone reports, as root paths. */
    public static java.util.List<String> removableRoots(Context c) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        if (c == null) return out;
        File[] dirs = null;
        try { dirs = c.getExternalFilesDirs(null); } catch (Throwable ignored) { }
        if (dirs == null) return out;
        for (File d : dirs) {
            if (d == null) continue;
            String p = d.getAbsolutePath();
            int i = p.indexOf("/Android/");
            if (i <= 0) continue;
            String root = p.substring(0, i);
            if (!out.contains(root)) out.add(root);
        }
        return out;
    }

    /** The root of the volume a path is on: the phone's own storage, or one of the cards. */
    public static String rootFor(Context c, String path) {
        if (path == null) return null;
        String primary = primaryRoot();
        if (path.equals(primary) || path.startsWith(primary + "/")) return primary;
        return removableRoot(c, path);
    }

    /** "primary", "removable", or "unknown" - never a guess dressed as a fact. */
    public static String of(Context c, String path) {
        if (path == null || path.length() == 0) return "unknown";
        if (isPrimary(path)) return "primary";
        if (removableRoot(c, path) != null) return "removable";
        return "unknown";
    }

    /** The same fact in words he would use. */
    public static String words(Context c, String path) {
        String v = of(c, path);
        if ("primary".equals(v)) return "on the phone";
        if ("removable".equals(v)) return "on the memory card";
        return "somewhere this app cannot name";
    }
}
