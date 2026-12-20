package com.divya.memoria;

import android.content.Context;
import android.content.SharedPreferences;

public class Prefs {
    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences("memoria", Context.MODE_PRIVATE);
    }
    public static int theme(Context c) { return sp(c).getInt("theme", 0); }
    public static void setTheme(Context c, int v) { sp(c).edit().putInt("theme", v).apply(); }
    public static String hfUser(Context c) { return sp(c).getString("hf_user", ""); }
    public static void setHfUser(Context c, String v) { sp(c).edit().putString("hf_user", v == null ? "" : v).apply(); }
    public static boolean chargingOnly(Context c) { return sp(c).getBoolean("charging_only", false); }
    public static void setChargingOnly(Context c, boolean v) { sp(c).edit().putBoolean("charging_only", v).apply(); }
    public static boolean encrypt(Context c) { return sp(c).getBoolean("encrypt", false); }
    public static void setEncrypt(Context c, boolean v) { sp(c).edit().putBoolean("encrypt", v).apply(); }
    public static String passphrase(Context c) { return sp(c).getString("passphrase", ""); }
    public static void setPassphrase(Context c, String v) { sp(c).edit().putString("passphrase", v == null ? "" : v).apply(); }
    public static boolean warnedKey(Context c) { return sp(c).getBoolean("warned_key", false); }
    public static void setWarnedKey(Context c, boolean v) { sp(c).edit().putBoolean("warned_key", v).apply(); }
    public static String pinHash(Context c) { return sp(c).getString("pin_hash", ""); }
    public static void setPinHash(Context c, String v) { sp(c).edit().putString("pin_hash", v == null ? "" : v).apply(); }
    public static String pinSalt(Context c) { return sp(c).getString("pin_salt", ""); }
    public static void setPinSalt(Context c, String v) { sp(c).edit().putString("pin_salt", v == null ? "" : v).apply(); }
    public static int trashDays(Context c) { return sp(c).getInt("trash_days", 30); }
    public static void setTrashDays(Context c, int v) { sp(c).edit().putInt("trash_days", v < 1 ? 1 : v).apply(); }
    public static boolean trashAuto(Context c) { return sp(c).getBoolean("trash_auto", true); }
    public static void setTrashAuto(Context c, boolean v) { sp(c).edit().putBoolean("trash_auto", v).apply(); }

    public static int blur(Context c) { return sp(c).getInt("blur", 70); }
    public static void setBlur(Context c, int v) { sp(c).edit().putInt("blur", v).apply(); }
    public static boolean reducedMotion(Context c) { return sp(c).getBoolean("reduced_motion", false); }
    public static void setReducedMotion(Context c, boolean v) { sp(c).edit().putBoolean("reduced_motion", v).apply(); }
    public static boolean dark(Context c) { return sp(c).getBoolean("dark", true); }
    public static void setDark(Context c, boolean v) { sp(c).edit().putBoolean("dark", v).apply(); }
    public static int columns(Context c) { return sp(c).getInt("cols", 4); }
    public static String cardTree(Context c) { return sp(c).getString("card_tree", ""); }
    public static void setCardTree(Context c, String v) { sp(c).edit().putString("card_tree", v == null ? "" : v).apply(); }
    public static boolean cardDeclined(Context c) { return sp(c).getBoolean("card_declined", false); }
    public static void setCardDeclined(Context c, boolean v) { sp(c).edit().putBoolean("card_declined", v).apply(); }

    /** Collage photos: true = Fit (whole photo, background around it), false = Fill (crop to cell). */
    public static boolean collageFit(Context c) { return sp(c).getBoolean("collage_fit", true); }
    public static void setCollageFit(Context c, boolean v) { sp(c).edit().putBoolean("collage_fit", v).apply(); }

    public static int albumSort(Context c) { return sp(c).getInt("albumSort", 0); }
    public static void setAlbumSort(Context c, int v) { sp(c).edit().putInt("albumSort", v).apply(); }
    public static void setColumns(Context c, int v) { sp(c).edit().putInt("cols", v).apply(); }
    public static String hfToken(Context c) { return sp(c).getString("hf_token", ""); }
    public static void setHfToken(Context c, String v) { sp(c).edit().putString("hf_token", v == null ? "" : v.trim()).apply(); }
    public static String hfRepo(Context c) { return sp(c).getString("hf_repo", "memoria-backup"); }
    public static void setHfRepo(Context c, String v) { sp(c).edit().putString("hf_repo", v == null ? "memoria-backup" : v.trim()).apply(); }
    public static boolean autoBackup(Context c) { return sp(c).getBoolean("auto_backup", false); }
    public static void setAutoBackup(Context c, boolean v) { sp(c).edit().putBoolean("auto_backup", v).apply(); }
    public static boolean wifiOnly(Context c) { return sp(c).getBoolean("wifi_only", true); }
    public static void setWifiOnly(Context c, boolean v) { sp(c).edit().putBoolean("wifi_only", v).apply(); }
    public static long lastBackup(Context c) { return sp(c).getLong("last_backup", 0); }
    public static void setLastBackup(Context c, long v) { sp(c).edit().putLong("last_backup", v).apply(); }

    public static java.util.List<String> pinnedCollections(Context c) {
        String raw = sp(c).getString("pinned_collections", "Favourites,Screenshots,Trash");
        java.util.List<String> out = new java.util.ArrayList<String>();
        if (raw == null) return out;
        for (String part : raw.split(",")) {
            String t = part.trim();
            if (t.length() > 0 && !out.contains(t)) out.add(t);
        }
        return out;
    }

    public static void setPinnedCollections(Context c, java.util.List<String> keys) {
        StringBuilder sb = new StringBuilder();
        for (String k : keys) {
            if (sb.length() > 0) sb.append(',');
            sb.append(k);
        }
        sp(c).edit().putString("pinned_collections", sb.toString()).apply();
    }
}
