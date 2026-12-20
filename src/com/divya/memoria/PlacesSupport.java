package com.divya.memoria;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.provider.MediaStore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Places come from the GPS tag already inside the photos. Photos are grouped into
 * clusters of a few hundred metres, and a cluster is named once by looking up its
 * rounded centre on OpenStreetMap's Nominatim. The answer is cached, so each place
 * is asked about exactly once, and the coordinate label is used when there is no
 * connection or the lookup fails.
 */
public class PlacesSupport {

    public static class Place {
        public double lat, lon;      // rounded centre, never a single photo position
        public int count;
        public String label;
        public long coverId;
        public boolean named;
    }

    private static final double GRID = 0.05; // roughly 5 km, so a lookup never points at one photo
    private static final String UA = "Memoria/1.9 (Android photo gallery; one lookup per place)";

    private static SharedPreferences cache(Context c) {
        return c.getSharedPreferences("memoria_places", Context.MODE_PRIVATE);
    }

    private static double round(double v) {
        return Math.round(v / GRID) * GRID;
    }

    public static String coordLabel(double lat, double lon) {
        return String.format(Locale.US, "%.2f, %.2f", lat, lon);
    }

    /** Groups the library by rounded GPS position. Only clusters with two or more photos count as a place. */
    public static List<Place> clusters(Context c) {
        Map<String, Place> map = new LinkedHashMap<String, Place>();
        ContentResolver cr = c.getContentResolver();
        String[] cols = {
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.LATITUDE,
                MediaStore.Images.Media.LONGITUDE
        };
        Cursor cur = null;
        try {
            cur = cr.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cols, null, null,
                    MediaStore.Images.Media.DATE_ADDED + " DESC");
            if (cur != null) {
                int idCol = cur.getColumnIndex(MediaStore.Images.Media._ID);
                int latCol = cur.getColumnIndex(MediaStore.Images.Media.LATITUDE);
                int lonCol = cur.getColumnIndex(MediaStore.Images.Media.LONGITUDE);
                int guard = 0;
                while (cur.moveToNext() && guard++ < 20000) {
                    double lat = cur.getDouble(latCol);
                    double lon = cur.getDouble(lonCol);
                    if (lat == 0d && lon == 0d) continue;
                    if (Double.isNaN(lat) || Double.isNaN(lon)) continue;
                    double rl = round(lat), ro = round(lon);
                    String key = String.format(Locale.US, "%.3f,%.3f", rl, ro);
                    Place p = map.get(key);
                    if (p == null) {
                        p = new Place();
                        p.lat = rl;
                        p.lon = ro;
                        p.label = cachedLabel(c, key);
                        p.named = p.label != null;
                        if (p.label == null) p.label = coordLabel(rl, ro);
                        p.coverId = cur.getLong(idCol);
                        map.put(key, p);
                    }
                    p.count++;
                }
            }
        } catch (Throwable t) {
            // no location permission or no media: an empty list is the honest answer
        } finally {
            if (cur != null) cur.close();
        }
        List<Place> out = new ArrayList<Place>();
        for (Place p : map.values()) if (p.count >= 2) out.add(p);
        Collections.sort(out, new Comparator<Place>() {
            public int compare(Place a, Place b) { return b.count - a.count; }
        });
        return out;
    }

    private static String cachedLabel(Context c, String key) {
        try {
            String v = cache(c).getString(key, null);
            return (v == null || v.length() == 0) ? null : v;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Looks up the name of one place. Called off the main thread. Returns the coordinate
     * label when there is no connection or the service does not answer.
     */
    public static String nameFor(Context c, Place p) {
        String key = String.format(Locale.US, "%.3f,%.3f", p.lat, p.lon);
        String hit = cachedLabel(c, key);
        if (hit != null) return hit;
        String url = "https://nominatim.openstreetmap.org/reverse?format=jsonv2&zoom=14&addressdetails=1"
                + "&lat=" + String.format(Locale.US, "%.3f", p.lat)
                + "&lon=" + String.format(Locale.US, "%.3f", p.lon);
        try {
            HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setRequestProperty("User-Agent", UA);
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            StringBuilder sb = new StringBuilder();
            BufferedReader r = new BufferedReader(new InputStreamReader(conn.getInputStream(), "UTF-8"));
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
            r.close();
            JSONObject o = new JSONObject(sb.toString());
            String name = null;
            JSONObject addr = o.optJSONObject("address");
            if (addr != null) {
                String[] keys = {"city", "town", "village", "municipality", "suburb", "county", "state_district", "state"};
                for (String k : keys) {
                    String v = addr.optString(k, "");
                    if (v.length() > 0) { name = v; break; }
                }
            }
            if (name == null) {
                String display = o.optString("display_name", "");
                if (display.length() > 0) {
                    int comma = display.indexOf(',');
                    name = comma > 0 ? display.substring(0, comma) : display;
                }
            }
            if (name != null && name.length() > 0) {
                cache(c).edit().putString(key, name).apply();
                return name;
            }
        } catch (Throwable t) {
            // offline or refused: the coordinate label stands
        }
        return coordLabel(p.lat, p.lon);
    }

    /** Tile URL for the offline-first map: one OSM raster tile, with the credit drawn by the screen. */
    public static String tileUrl(int z, int x, int y) {
        return "https://tile.openstreetmap.org/" + z + "/" + x + "/" + y + ".png";
    }

    public static int[] tileOf(double lat, double lon, int z) {
        double n = Math.pow(2, z);
        int xt = (int) Math.floor((lon + 180.0) / 360.0 * n);
        double latRad = Math.toRadians(lat);
        int yt = (int) Math.floor((1.0 - Math.log(Math.tan(latRad) + 1 / Math.cos(latRad)) / Math.PI) / 2.0 * n);
        return new int[]{xt, yt};
    }
}
