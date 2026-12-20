package com.divya.memoria;

import android.app.Activity;
import android.content.ContentUris;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Search by file name, album, type and date. It does not look for objects or people:
 * there is no model behind it, so it only answers what the file itself records.
 */
public class SearchActivity extends BaseActivity {

    private EditText field;
    private FrameLayout content;
    private ScrollView home;
    private GridView results;
    private TextView resultCount;
    private final List<MediaItem> hits = new ArrayList<MediaItem>();
    private LinearLayout empty;
    private long dateFloor = 0;
    private String albumNeedle = null;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(Ui.background(this));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 16), Ui.dp(this, 6));
        top.addView(Ui.iconButton(this, R.drawable.ic_back, Ui.TEXT, 20, new View.OnClickListener() {
            public void onClick(View v) { finish(); }
        }));
        field = new EditText(this);
        field.setHint("Search name, album or date");
        field.setSingleLine(true);
        field.setTextSize(14);
        field.setTextColor(Ui.TEXT);
        field.setHintTextColor(Ui.DIM);
        field.setBackground(Ui.glass(this, 18));
        field.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 14), Ui.dp(this, 10));
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        flp.setMargins(Ui.dp(this, 8), 0, 0, 0);
        top.addView(field, flp);
        root.addView(top);

        resultCount = Ui.text(this, "", 11, Ui.DIM, false);
        resultCount.setPadding(Ui.dp(this, 18), Ui.dp(this, 4), Ui.dp(this, 18), Ui.dp(this, 4));
        root.addView(resultCount);

        content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        home = buildHome();
        content.addView(home, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        results = new GridView(this);
        results.setNumColumns(Prefs.columns(this));
        results.setHorizontalSpacing(Ui.dp(this, 2));
        results.setVerticalSpacing(Ui.dp(this, 2));
        results.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 4), Ui.dp(this, 12));
        results.setVisibility(View.GONE);
        results.setAdapter(new HitsAdapter());

        // nothing found gets its own state, not a sentence where the count should be
        empty = new LinearLayout(this);
        empty.setOrientation(LinearLayout.VERTICAL);
        empty.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        empty.setVisibility(View.GONE);
        FrameLayout disc = new FrameLayout(this);
        disc.setBackground(Ui.round(Ui.SURFACE2, 999, this));
        FrameLayout.LayoutParams dip = new FrameLayout.LayoutParams(Ui.dp(this, 30), Ui.dp(this, 30));
        dip.gravity = android.view.Gravity.CENTER;
        disc.addView(Ui.icon(this, R.drawable.ic_search, Ui.ACCENT, 30), dip);
        empty.addView(disc, new LinearLayout.LayoutParams(Ui.dp(this, 84), Ui.dp(this, 84)));
        TextView et = Ui.text(this, "Nothing matched", 18, Ui.TEXT, true);
        et.setGravity(android.view.Gravity.CENTER);
        et.setPadding(0, Ui.dp(this, 20), 0, 0);
        empty.addView(et);
        TextView es = Ui.text(this, "Search works on file name, album and date.", 13, Ui.DIM, false);
        es.setGravity(android.view.Gravity.CENTER);
        es.setPadding(0, Ui.dp(this, 8), 0, 0);
        empty.addView(es);
        FrameLayout.LayoutParams elp2 = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        elp2.gravity = android.view.Gravity.CENTER;
        elp2.setMargins(Ui.dp(this, 40), 0, Ui.dp(this, 40), 0);
        content.addView(empty, elp2);
        results.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            public void onItemClick(android.widget.AdapterView<?> p, View v, int pos, long id) {
                if (pos < 0 || pos >= hits.size()) return;
                MediaItem m = hits.get(pos);
                for (int i = 0; i < MediaRepo.ALL.size(); i++) {
                    if (MediaRepo.ALL.get(i).key().equals(m.key())) {
                        startActivity(new Intent(SearchActivity.this, ViewerActivity.class).putExtra("index", i));
                        return;
                    }
                }
            }
        });
        // a held finger shows the photo full screen, then the grid is back on release
        results.setOnItemLongClickListener(new android.widget.AdapterView.OnItemLongClickListener() {
            public boolean onItemLongClick(android.widget.AdapterView<?> p, View v, int pos, long id) {
                if (pos < 0 || pos >= hits.size()) return false;
                QuickPreview.show(SearchActivity.this, hits.get(pos), results);
                return true;
            }
        });
        content.addView(results, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(root);
        if (MediaRepo.ALL.isEmpty()) {
            new Thread(new Runnable() {
                public void run() { MediaRepo.load(SearchActivity.this); }
            }).start();
        }
        field.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable e) { runQuery(e.toString().trim()); }
        });
    }

    private ScrollView buildHome() {
        ScrollView sc = new ScrollView(this);
        sc.setVerticalScrollBarEnabled(false);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 24));

        String[] names = {"Videos", "Screenshots", "Favourites", "Trash", "Vault"};
        int[] icons = {R.drawable.ic_play, R.drawable.ic_photos, R.drawable.ic_fav,
                R.drawable.ic_delete, R.drawable.ic_lock};
        for (int i = 0; i < names.length; i++) {
            final int which = i;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(Ui.dp(this, 18), Ui.dp(this, 13), Ui.dp(this, 18), Ui.dp(this, 13));
            row.addView(Ui.icon(this, icons[i], Ui.TEXT, 19),
                    new LinearLayout.LayoutParams(Ui.dp(this, 19), Ui.dp(this, 19)));
            TextView t = Ui.text(this, names[i], 14, Ui.TEXT, false);
            t.setPadding(Ui.dp(this, 14), 0, 0, 0);
            row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(Ui.icon(this, R.drawable.ic_chevron, Ui.DIM, 16));
            row.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { openCategory(which); }
            });
            col.addView(row);
            View line = new View(this);
            line.setBackgroundColor(Ui.STROKE);
            col.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));
        }

        TextView byDate = Ui.text(this, "By date", 14, Ui.TEXT, true);
        byDate.setPadding(Ui.dp(this, 18), Ui.dp(this, 18), Ui.dp(this, 18), Ui.dp(this, 8));
        col.addView(byDate);
        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.setPadding(Ui.dp(this, 18), 0, Ui.dp(this, 18), 0);
        String[] labels = {"Today", "This week", "This month", "Last year"};
        final long[] windows = {1, 7, 30, 365};
        for (int i = 0; i < labels.length; i++) {
            final long days = windows[i];
            TextView chip = Ui.chip(this, labels[i], false);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, Ui.dp(this, 8), 0);
            chip.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    dateFloor = System.currentTimeMillis() / 1000L - days * 24 * 60 * 60;
                    field.setText("");
                    runQuery("");
                }
            });
            chips.addView(chip, lp);
        }
        col.addView(chips);

        TextView albumsTitle = Ui.text(this, "Browse albums", 14, Ui.TEXT, true);
        albumsTitle.setPadding(Ui.dp(this, 18), Ui.dp(this, 20), Ui.dp(this, 18), Ui.dp(this, 8));
        col.addView(albumsTitle);
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout strip = new LinearLayout(this);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setPadding(Ui.dp(this, 18), 0, Ui.dp(this, 18), 0);
        for (final MediaItem m : MediaRepo.ALL) {
            if (strip.getChildCount() >= 8) break;
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setBackground(Ui.round(Ui.SURFACE2, 16, this));
            iv.setClipToOutline(true);
            Thumbs.load(this, m, iv);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(this, 84), Ui.dp(this, 84));
            lp.setMargins(0, 0, Ui.dp(this, 8), 0);
            iv.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    albumNeedle = m.bucket;
                    dateFloor = 0;
                    field.setText(m.bucket == null ? "" : m.bucket);
                    runQuery(field.getText().toString());
                }
            });
            strip.addView(iv, lp);
        }
        hs.addView(strip);
        col.addView(hs);

        sc.addView(col);
        return sc;
    }

    private void openCategory(int which) {
        dateFloor = 0;
        albumNeedle = null;
        field.setText("");
        hits.clear();
        switch (which) {
            case 0:
                for (MediaItem m : MediaRepo.ALL) if (m.video) hits.add(m);
                break;
            case 1:
                for (MediaItem m : MediaRepo.ALL) if (m.bucket != null && m.bucket.toLowerCase().contains("screenshot")) hits.add(m);
                break;
            case 2:
                for (MediaItem m : MediaRepo.ALL) if (MediaRepo.FAVS.contains(m.key())) hits.add(m);
                break;
            case 3:
                startActivity(new Intent(this, TrashActivity.class));
                return;
            case 4:
                startActivity(new Intent(this, VaultActivity.class));
                return;
            default:
                break;
        }
        showResults();
    }

    private void runQuery(String q) {
        String needle = q == null ? "" : q.toLowerCase();
        hits.clear();
        if (needle.length() == 0 && dateFloor == 0 && albumNeedle == null) {
            showHome();
            return;
        }
        for (MediaItem m : MediaRepo.ALL) {
            if (dateFloor > 0 && m.dateSec < dateFloor) continue;
            if (albumNeedle != null && (m.bucket == null || !m.bucket.equals(albumNeedle))) continue;
            if (needle.length() > 0) {
                String name = m.name == null ? "" : m.name.toLowerCase();
                String bucket = m.bucket == null ? "" : m.bucket.toLowerCase();
                String day = MediaRepo.dayLabel(m.dateSec).toLowerCase();
                if (!name.contains(needle) && !bucket.contains(needle) && !day.contains(needle)) continue;
            }
            hits.add(m);
        }
        showResults();
    }

    private void showHome() {
        if (empty != null) empty.setVisibility(View.GONE);
        home.setVisibility(View.VISIBLE);
        results.setVisibility(View.GONE);
        resultCount.setText("");
    }

    private void showResults() {
        home.setVisibility(View.GONE);
        results.setVisibility(View.VISIBLE);
        resultCount.setText(Ui.count(hits.size(), "result", "results"));
        ((BaseAdapter) results.getAdapter()).notifyDataSetChanged();
        if (empty != null) empty.setVisibility(hits.isEmpty() ? View.VISIBLE : View.GONE);
        if (resultCount != null) resultCount.setTextColor(hits.isEmpty() ? Ui.DIM : Ui.TEXT);
    }

    private class HitsAdapter extends BaseAdapter {
        public int getCount() { return hits.size(); }
        // a new query can empty the list while the grid is still laid out: positions are checked
        public Object getItem(int i) { return (i >= 0 && i < hits.size()) ? hits.get(i) : null; }
        public long getItemId(int i) { return (i >= 0 && i < hits.size()) ? hits.get(i).id : -1; }
        public View getView(int i, View reuse, ViewGroup parent) {
            ImageView iv = reuse instanceof ImageView ? (ImageView) reuse : new ImageView(SearchActivity.this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setBackgroundColor(Ui.SURFACE2);
            if (i < 0 || i >= hits.size()) { iv.setImageDrawable(null); return iv; }
            Thumbs.load(SearchActivity.this, hits.get(i), iv);
            return iv;
        }
    }
}
