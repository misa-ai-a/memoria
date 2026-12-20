package com.divya.memoria;

import android.content.Context;

public class Favs {
    public static void toggle(Context c, MediaItem m) {
        if (MediaRepo.FAVS.contains(m.key())) MediaRepo.FAVS.remove(m.key());
        else MediaRepo.FAVS.add(m.key());
        save(c);
    }
    public static void save(Context c) {
        StringBuilder sb = new StringBuilder();
        for (String s : MediaRepo.FAVS) { if (sb.length() > 0) sb.append(','); sb.append(s); }
        c.getSharedPreferences("memoria", Context.MODE_PRIVATE).edit().putString("favs", sb.toString()).apply();
    }
}
