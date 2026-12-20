package com.divya.memoria;

import android.app.Activity;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** The photos taken in one place cluster. */
public class PlacePhotosActivity extends BaseActivity {

    private static final String EXTRA_LAT = "lat";
    private static final String EXTRA_LON = "lon";
    private static final String EXTRA_LABEL = "label";

    private final List<MediaItem> items = new ArrayList<MediaItem>();

    public static void open(Context from, double lat, double lon, String label) {
        Intent i = new Intent(from, PlacePhotosActivity.class);
        i.putExtra(EXTRA_LAT, lat);
        i.putExtra(EXTRA_LON, lon);
        i.putExtra(EXTRA_LABEL, label);
        from.startActivity(i);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        final double lat = getIntent().getDoubleExtra(EXTRA_LAT, 0);
        final double lon = getIntent().getDoubleExtra(EXTRA_LON, 0);
        String label = getIntent().getStringExtra(EXTRA_LABEL);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(Ui.background(this));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 8));
        top.addView(Ui.iconButton(this, R.drawable.ic_back, Ui.TEXT, 22, new View.OnClickListener() {
            public void onClick(View v) { finish(); }
        }));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(Ui.dp(this, 8), 0, 0, 0);
        titles.addView(Ui.heading(this, label == null ? "Place" : label));
        TextView sub = Ui.text(this, "", 12, Ui.DIM, false);
        titles.addView(sub);
        top.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(top);

        GridView grid = new GridView(this);
        grid.setNumColumns(Prefs.columns(this));
        grid.setHorizontalSpacing(Ui.dp(this, 3));
        grid.setVerticalSpacing(Ui.dp(this, 3));
        grid.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 4), Ui.dp(this, 12));
        grid.setAdapter(new Adapter());
        root.addView(grid, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        load(lat, lon);
        sub.setText(Ui.count(items.size(), "photo", "photos"));
    }

    private void load(double lat, double lon) {
        items.clear();
        Cursor cur = null;
        try {
            cur = getContentResolver().query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    new String[]{MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME,
                            MediaStore.Images.Media.LATITUDE, MediaStore.Images.Media.LONGITUDE},
                    null, null, MediaStore.Images.Media.DATE_ADDED + " DESC");
            if (cur != null) {
                while (cur.moveToNext() && items.size() < 500) {
                    double la = cur.getDouble(2), lo = cur.getDouble(3);
                    if (la == 0d && lo == 0d) continue;
                    double rl = Math.round(la / 0.05) * 0.05;
                    double ro = Math.round(lo / 0.05) * 0.05;
                    if (Math.abs(rl - lat) > 0.001 || Math.abs(ro - lon) > 0.001) continue;
                    MediaItem m = new MediaItem();
                    m.id = cur.getLong(0);
                    m.name = cur.getString(1);
                    m.uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, m.id);
                    items.add(m);
                }
            }
        } catch (Throwable t) {
            // nothing to show is an honest empty grid
        } finally {
            if (cur != null) cur.close();
        }
    }

    private class Adapter extends BaseAdapter {
        public int getCount() { return items.size(); }
        public Object getItem(int i) { return (i >= 0 && i < items.size()) ? items.get(i) : null; }
        public long getItemId(int i) { return (i >= 0 && i < items.size()) ? items.get(i).id : -1; }
        public View getView(int i, View reuse, ViewGroup parent) {
            ImageView iv = reuse instanceof ImageView ? (ImageView) reuse : new ImageView(PlacePhotosActivity.this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setBackgroundColor(Ui.SURFACE2);
            if (i < 0 || i >= items.size()) { iv.setImageDrawable(null); return iv; }
            Thumbs.load(PlacePhotosActivity.this, items.get(i), iv);
            return iv;
        }
    }
}
