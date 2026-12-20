package com.divya.memoria;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.app.PendingIntent;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class CleanupsActivity extends BaseActivity {

    private static final int REQ_DELETE = 301;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private LinearLayout list;
    private TextView status;
    private TextView action;
    private int mode = 0; // 0 duplicates, 1 blurry, 2 large videos
    private final Set<String> selected = new HashSet<String>();
    private final java.util.Map<String, Double> scores = new java.util.HashMap<String, Double>();
    private final List<MediaItem> shown = new ArrayList<MediaItem>();
    private boolean scanning = false;

    @Override
    protected void onCreate(Bundle b) {
        Ui.BLUR = Prefs.blur(this);
        Ui.apply(Prefs.theme(this), Prefs.dark(this));
        setTheme(Prefs.dark(this) ? R.style.Theme_Memoria_Dark : R.style.Theme_Memoria_Light);
        super.onCreate(b);
        build();
        scan();
    }

    private void build() {
        FrameLayout rootFrame = new FrameLayout(this);
        rootFrame.setBackground(Ui.background(this));

        ScrollView sc = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 110));
        sc.addView(root);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(Ui.dp(this, 20), Ui.dp(this, 12), Ui.dp(this, 20), Ui.dp(this, 4));
        ImageView back = Ui.icon(this, R.drawable.ic_back, Ui.TEXT, 22);
        back.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
        back.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { finish(); }
        });
        head.addView(back);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(Ui.dp(this, 8), 0, 0, 0);
        titles.addView(Ui.heading(this, "Clean up"));
        status = Ui.text(this, "Scanning your library…", 13, Ui.DIM, false);
        titles.addView(status);
        head.addView(titles);
        root.addView(head);

        LinearLayout chips = new LinearLayout(this);
        chips.setPadding(Ui.dp(this, 20), Ui.dp(this, 12), Ui.dp(this, 20), 0);
        final String[] names = {"Duplicates", "Blurry", "Large videos"};
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            TextView chip = Ui.chip(this, names[i], mode == i);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, Ui.dp(this, 8), 0);
            chip.setLayoutParams(lp);
            chip.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    mode = idx;
                    selected.clear();
                    rebuildChips(chips, names);
                    render();
                }
            });
            chips.addView(chip);
        }
        root.addView(chips);

        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(Ui.dp(this, 20), Ui.dp(this, 12), Ui.dp(this, 20), 0);
        root.addView(list);

        rootFrame.addView(sc, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        action = Ui.pillButton(this, "Delete selected", true);
        action.setVisibility(View.GONE);
        action.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { deleteSelected(); }
        });
        FrameLayout.LayoutParams alp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.gravity = Gravity.BOTTOM;
        alp.setMargins(Ui.dp(this, 20), 0, Ui.dp(this, 20), Ui.dp(this, 22));
        rootFrame.addView(action, alp);

        setContentView(rootFrame);
    }

    private void rebuildChips(final LinearLayout chips, final String[] names) {
        chips.removeAllViews();
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            TextView chip = Ui.chip(this, names[i], mode == i);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, Ui.dp(this, 8), 0);
            chip.setLayoutParams(lp);
            chip.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    mode = idx;
                    selected.clear();
                    rebuildChips(chips, names);
                    render();
                }
            });
            chips.addView(chip);
        }
    }

    private void scan() {
        if (scanning) return;
        scanning = true;
        final List<MediaItem> all = new ArrayList<MediaItem>(MediaRepo.ALL);
        new Thread(new Runnable() {
            public void run() {
                final List<MediaItem> images = new ArrayList<MediaItem>();
                for (MediaItem m : all) {
                    if (!m.video) images.add(m);
                    if (images.size() >= 250) break;
                }
                final List<Long> hashes = new ArrayList<Long>();
                final List<Double> blur = new ArrayList<Double>();
                int done = 0;
                for (MediaItem m : images) {
                    Bitmap b = Hashes.sample(CleanupsActivity.this, m.uri, 96);
                    hashes.add(b == null ? 0L : Hashes.dHash(b));
                    double score = b == null ? 999 : Hashes.blurScore(b);
                    blur.add(score);
                    scores.put(m.key(), score);
                    if (b != null) b.recycle();
                    done++;
                    if (done % 20 == 0) {
                        final int d = done;
                        ui.post(new Runnable() {
                            public void run() { status.setText("Scanned " + d + " of " + images.size()); }
                        });
                    }
                }
                final List<Long> h = hashes;
                final List<Double> bl = blur;
                ui.post(new Runnable() {
                    public void run() {
                        duplicates = groupDuplicates(images, h);
                        blurry = new ArrayList<MediaItem>();
                        for (int i = 0; i < images.size(); i++) {
                            if (bl.get(i) < 45.0) blurry.add(images.get(i));
                        }
                        Collections.sort(blurry, new Comparator<MediaItem>() {
                            public int compare(MediaItem a, MediaItem b) { return Long.compare(b.size, a.size); }
                        });
                        large = new ArrayList<MediaItem>();
                        for (MediaItem m : all) if (m.video && m.size > 50L * 1024 * 1024) large.add(m);
                        Collections.sort(large, new Comparator<MediaItem>() {
                            public int compare(MediaItem a, MediaItem b) { return Long.compare(b.size, a.size); }
                        });
                        scanning = false;
                        status.setText("Scan finished");
                        render();
                    }
                });
            }
        }).start();
    }

    private List<List<MediaItem>> duplicates = new ArrayList<List<MediaItem>>();
    private List<MediaItem> blurry = new ArrayList<MediaItem>();
    private List<MediaItem> large = new ArrayList<MediaItem>();

    private List<List<MediaItem>> groupDuplicates(List<MediaItem> images, List<Long> hashes) {
        List<List<MediaItem>> groups = new ArrayList<List<MediaItem>>();
        boolean[] used = new boolean[images.size()];
        for (int i = 0; i < images.size(); i++) {
            if (used[i]) continue;
            List<MediaItem> g = new ArrayList<MediaItem>();
            g.add(images.get(i));
            for (int j = i + 1; j < images.size(); j++) {
                if (used[j]) continue;
                if (Hashes.distance(hashes.get(i), hashes.get(j)) <= 8) {
                    g.add(images.get(j));
                    used[j] = true;
                }
            }
            if (g.size() > 1) groups.add(g);
        }
        return groups;
    }

    private void render() {
        list.removeAllViews();
        shown.clear();
        action.setVisibility(selected.isEmpty() ? View.GONE : View.VISIBLE);
        if (!selected.isEmpty()) action.setText("Delete " + selected.size() + (selected.size() == 1 ? " item" : " items"));
        if (mode == 0) {
            if (duplicates.isEmpty()) {
                list.addView(note("No duplicate groups found in the photos scanned."));
                return;
            }
            for (List<MediaItem> group : duplicates) {
                list.addView(groupRow(group));
            }
        } else if (mode == 1) {
            if (blurry.isEmpty()) {
                list.addView(note("No soft or blurry shots found."));
                return;
            }
            for (MediaItem m : blurry) list.addView(itemRow(m, "soft focus"));
        } else {
            if (large.isEmpty()) {
                list.addView(note("No videos over 50 MB."));
                return;
            }
            for (MediaItem m : large) list.addView(itemRow(m, Ui.size(m.size)));
        }
    }

    private View note(String text) {
        TextView t = Ui.text(this, text, 14, Ui.DIM, false);
        t.setPadding(0, Ui.dp(this, 24), 0, 0);
        return t;
    }

    private View groupRow(List<MediaItem> groupIn) {
        List<MediaItem> group = new ArrayList<MediaItem>(groupIn);
        Collections.sort(group, new Comparator<MediaItem>() {
            public int compare(MediaItem a, MediaItem b) {
                double sa = scores.containsKey(a.key()) ? scores.get(a.key()) : 0;
                double sb = scores.containsKey(b.key()) ? scores.get(b.key()) : 0;
                return Double.compare(sb, sa);
            }
        });
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackground(Ui.glass(this, 18));
        col.setPadding(Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
        col.setLayoutParams(lp);
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.addView(Ui.text(this, Ui.count(group.size(), "similar photo", "similar photos"), 14, Ui.TEXT, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView keep = Ui.text(this, "Keep first", 10, Ui.ACCENT, true);
        keep.setPadding(Ui.dp(this, 8), Ui.dp(this, 4), Ui.dp(this, 8), Ui.dp(this, 4));
        keep.setBackground(Ui.roundStroke(0x00000000, 999, Ui.ACCENT, this));
        titleRow.addView(keep);
        col.addView(titleRow);
        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, Ui.dp(this, 8), 0, 0);
        int shownCount = 0;
        for (final MediaItem m : group) {
            if (shownCount >= 4) break;
            shownCount++;
            FrameLayout box = new FrameLayout(this);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(Ui.dp(this, 62), Ui.dp(this, 62));
            blp.setMargins(0, 0, Ui.dp(this, 8), 0);
            box.setLayoutParams(blp);
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setBackground(Ui.round(Ui.SURFACE2, 12, this));
            iv.setClipToOutline(true);
            box.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            Thumbs.load(this, m, iv);
            if (selected.contains(m.key())) {
                View dim = new View(this);
                dim.setBackgroundColor(0x66201A4A);
                box.addView(dim, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            }
            box.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { toggle(m); }
            });
            row.addView(box);
        }
        col.addView(row);
        return col;
    }

    private View itemRow(final MediaItem m, String reason) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Ui.glass(this, 16));
        row.setPadding(Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 14), Ui.dp(this, 10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, Ui.dp(this, 5), 0, Ui.dp(this, 5));
        row.setLayoutParams(lp);
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackground(Ui.round(Ui.SURFACE2, 12, this));
        iv.setClipToOutline(true);
        row.addView(iv, new LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48)));
        Thumbs.load(this, m, iv);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.dp(this, 12), 0, 0, 0);
        col.addView(Ui.text(this, m.name, 13, Ui.TEXT, true));
        col.addView(Ui.text(this, reason, 11, Ui.DIM, false));
        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView mark = Ui.text(this, selected.contains(m.key()) ? "\u2713" : "", 15, Ui.ACCENT, true);
        row.addView(mark);
        row.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { toggle(m); }
        });
        return row;
    }

    private void toggle(MediaItem m) {
        if (selected.contains(m.key())) selected.remove(m.key());
        else selected.add(m.key());
        action.setVisibility(selected.isEmpty() ? View.GONE : View.VISIBLE);
        action.setText("Delete " + selected.size() + (selected.size() == 1 ? " item" : " items"));
        render();
    }

    private void deleteSelected() {
        if (selected.isEmpty()) return;
        final List<MediaItem> targets = new ArrayList<MediaItem>();
        for (MediaItem m : MediaRepo.ALL) if (selected.contains(m.key())) targets.add(m);
        if (targets.isEmpty()) return;
        new AlertDialog.Builder(this)
                .setTitle("Delete " + targets.size() + (targets.size() == 1 ? " item?" : " items?"))
                .setMessage("They go to Trash and can be put back for 30 days.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        // the same job the gallery uses: it copies bytes per item, so it cannot run
                        // on the drawing thread here either
                        if (DeleteJob.busy()) { Ui.toast(CleanupsActivity.this, "A delete is still running"); return; }
                        DeleteJob job = new DeleteJob(targets);
                        DeleteJob.onFinished = new Runnable() {
                            public void run() {
                                selected.clear();
                                MediaRepo.NEEDS_RELOAD = true;
                                if (isFinishing()) return;
                                if (android.os.Build.VERSION.SDK_INT >= 17 && isDestroyed()) return;
                                action.setVisibility(View.GONE);
                                scan();
                            }
                        };
                        job.start(CleanupsActivity.this);
                        DeleteJob.attach(CleanupsActivity.this);
                    }
                }).show();
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_DELETE) {
            MediaRepo.NEEDS_RELOAD = true;
            if (res == RESULT_OK) Ui.toast(this, "Deleted");
            finish();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        DeleteJob.attach(this);      // a delete that outlived its screen shows its numbers again
    }

    @Override
    protected void onDestroy() {
        DeleteJob.detach(this);
        super.onDestroy();
    }
}
