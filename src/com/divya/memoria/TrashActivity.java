package com.divya.memoria;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The recycle bin: what was deleted, how long it has left, and a way back. */
public class TrashActivity extends BaseActivity {

    private LinearLayout list, actionBar;
    private TextView sub, countLabel;
    private FrameLayout root;
    private ScrollView scroll;
    private final Set<String> selected = new HashSet<String>();
    private boolean selectionMode;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        root = new FrameLayout(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackground(Ui.background(this));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 6));
        top.addView(Ui.iconButton(this, R.drawable.ic_back, Ui.TEXT, 22, new View.OnClickListener() {
            public void onClick(View v) { finish(); }
        }));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(Ui.dp(this, 8), 0, 0, 0);
        titles.addView(Ui.heading(this, "Trash"));
        sub = Ui.text(this, "", 12, Ui.DIM, false);
        titles.addView(sub);
        top.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        countLabel = Ui.text(this, "", 12, Ui.ACCENT, true);
        countLabel.setVisibility(View.GONE);
        countLabel.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 8), 0);
        top.addView(countLabel);
        col.addView(top);

        // the real 30 day rule, said once, above the grid
        LinearLayout banner = new LinearLayout(this);
        banner.setOrientation(LinearLayout.HORIZONTAL);
        banner.setGravity(Gravity.CENTER_VERTICAL);
        banner.setBackground(Ui.roundStroke(0x22FFFFFF, 18, Ui.STROKE, this));
        banner.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 14), Ui.dp(this, 10));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.setMargins(Ui.dp(this, 16), Ui.dp(this, 4), Ui.dp(this, 16), Ui.dp(this, 6));
        bannerText = Ui.text(this, TrashStore.policyLine(this), 12, Ui.DIM, false);
        banner.addView(bannerText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        col.addView(banner, blp);

        scroll = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(Ui.dp(this, 16), Ui.dp(this, 4), Ui.dp(this, 16), Ui.dp(this, 24));
        scroll.addView(list);
        col.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        actionBar = new LinearLayout(this);
        actionBar.setOrientation(LinearLayout.HORIZONTAL);
        actionBar.setGravity(Gravity.CENTER);
        actionBar.setPadding(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 16), Ui.dp(this, 14));
        col.addView(actionBar);

        root.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);
        refresh();
    }

    private void refresh() {
        List<TrashStore.Entry> items = TrashStore.list(this);
        sub.setText(items.isEmpty() ? "" : Ui.count(items.size(), "item", "items") + " · emptied after 30 days");
        list.removeAllViews();
        if (items.isEmpty()) {
            showEmptyState(TrashStore.readFailed);
            buildActions(items);
            return;
        }
        if (selectionMode) {
            // the chip counts what is still on screen, not keys left over from an earlier list
            java.util.Set<String> live = new java.util.HashSet<String>();
            for (TrashStore.Entry e : items) live.add(e.id);
            selected.retainAll(live);
            if (selected.isEmpty()) selectionMode = false;
        }
        if (selectionMode) {
            countLabel.setVisibility(View.VISIBLE);
            countLabel.setText(Ui.count(selected.size(), "selected", "selected"));
        } else {
            countLabel.setVisibility(View.GONE);
        }
        int cols = 3;
        LinearLayout row = null;
        for (int i = 0; i < items.size(); i++) {
            if (i % cols == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.setMargins(0, Ui.dp(this, 3), 0, Ui.dp(this, 3));
                list.addView(row, rlp);
            }
            row.addView(card(items.get(i)), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        buildActions(items);
    }

    private void showEmptyState(boolean failed) {
        LinearLayout empty = new LinearLayout(this);
        empty.setOrientation(LinearLayout.VERTICAL);
        empty.setGravity(Gravity.CENTER_HORIZONTAL);
        empty.setPadding(Ui.dp(this, 20), Ui.dp(this, 60), Ui.dp(this, 20), 0);
        FrameLayout disc = new FrameLayout(this);
        disc.setBackground(Ui.round(0x22FFFFFF, 999, this));
        ImageView bin = Ui.icon(this, R.drawable.ic_delete, Ui.DIM, 34);
        FrameLayout.LayoutParams bip = new FrameLayout.LayoutParams(Ui.dp(this, 34), Ui.dp(this, 34));
        bip.gravity = Gravity.CENTER;
        disc.addView(bin, bip);
        empty.addView(disc, new LinearLayout.LayoutParams(Ui.dp(this, 96), Ui.dp(this, 96)));

        TextView title = Ui.text(this, failed ? "Trash could not be read" : "Nothing in Trash", 17, Ui.TEXT, true);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, Ui.dp(this, 18), 0, 0);
        empty.addView(title);

        TextView line = Ui.text(this, failed
                ? "The folder on this phone could not be opened just now. Nothing has been deleted."
                : TrashStore.policyLine(this), 13, Ui.DIM, false);
        line.setGravity(Gravity.CENTER);
        line.setPadding(0, Ui.dp(this, 8), 0, 0);
        empty.addView(line);
        list.addView(empty);
    }

    private View card(final TrashStore.Entry e) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.dp(this, 3), 0, Ui.dp(this, 3), 0);

        FrameLayout holder = new FrameLayout(this);
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackground(Ui.round(Ui.SURFACE2, 16, this));
        iv.setClipToOutline(true);
        Bitmap bmp = e.video ? null : decode(e.path);
        if (bmp != null) iv.setImageBitmap(bmp);
        holder.addView(iv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 116)));

        final ImageView tick = new ImageView(this);
        tick.setBackground(Ui.round(selected.contains(e.id) ? Ui.ACCENT : 0x55000000, 999, this));
        tick.setImageResource(R.drawable.ic_check);
        tick.setColorFilter(0xFFFFFFFF);
        tick.setPadding(Ui.dp(this, 3), Ui.dp(this, 3), Ui.dp(this, 3), Ui.dp(this, 3));
        tick.setVisibility(selectionMode ? View.VISIBLE : View.GONE);
        FrameLayout.LayoutParams tkp = new FrameLayout.LayoutParams(Ui.dp(this, 22), Ui.dp(this, 22));
        tkp.gravity = Gravity.TOP | Gravity.END;
        tkp.setMargins(0, Ui.dp(this, 6), Ui.dp(this, 6), 0);
        holder.addView(tick, tkp);
        col.addView(holder);

        long leftDays = TrashStore.daysLeft(this, e);
        TextView left = Ui.text(this, leftDays < 0 ? "Kept until you delete it"
                : Ui.count((int) leftDays, "day left", "days left"), 10, Ui.DIM, false);
        // put one item back without entering selection: a real chip, accent coloured, 48 dp tall
        final TextView restoreOne = Ui.text(this, "Restore", 12, Ui.ACCENT, true);
        restoreOne.setGravity(Gravity.CENTER_VERTICAL);
        restoreOne.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 4));
        restoreOne.setMinHeight(Ui.dp(this, 48));
        restoreOne.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { restoreThrough(one(e)); }
        });
        col.addView(restoreOne);
        left.setPadding(0, Ui.dp(this, 5), 0, 0);
        col.addView(left);

        holder.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (selectionMode) {
                    if (selected.contains(e.id)) selected.remove(e.id); else selected.add(e.id);
                    if (selected.isEmpty()) selectionMode = false;
                    refresh();
                } else {
                    selectionMode = true;
                    selected.clear();
                    selected.add(e.id);
                    refresh();
                }
            }
        });
        holder.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View v) {
                // hold to look at it full screen; release and the list is back
                MediaItem peek = new MediaItem();
                peek.name = e.name;
                peek.video = e.video;
                peek.size = e.size;
                peek.uri = android.net.Uri.fromFile(new java.io.File(e.path));
                QuickPreview.show(TrashActivity.this, peek, holder);
                return true;
            }
        });
        return col;
    }

    private void buildActions(List<TrashStore.Entry> items) {
        actionBar.removeAllViews();
        if (items.isEmpty()) return;
        if (selectionMode && !selected.isEmpty()) {
            actionBar.addView(action("Restore", false, new View.OnClickListener() {
                public void onClick(View v) { restoreSelected(); }
            }), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            LinearLayout.LayoutParams g = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            g.setMargins(Ui.dp(this, 10), 0, 0, 0);
            actionBar.addView(action("Delete", true, new View.OnClickListener() {
                public void onClick(View v) { confirmDeleteSelected(); }
            }), g);
            return;
        }
        actionBar.addView(action("Restore all", false, new View.OnClickListener() {
            public void onClick(View v) { restoreAll(); }
        }), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams g2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        g2.setMargins(Ui.dp(this, 10), 0, 0, 0);
        actionBar.addView(action("Delete all", true, new View.OnClickListener() {
            public void onClick(View v) { confirmDeleteAll(); }
        }), g2);
    }

    private TextView action(String label, boolean danger, View.OnClickListener l) {
        TextView t = Ui.pillButton(this, label, !danger);
        if (danger) {
            t.setBackground(Ui.round(Ui.dangerBg(), 22, this));
            t.setTextColor(Ui.danger());
        }
        t.setTextSize(13);
        t.setGravity(Gravity.CENTER);
        t.setOnClickListener(l);
        return t;
    }

    private List<TrashStore.Entry> current() { return TrashStore.list(this); }

    private void restoreSelected() {
        List<TrashStore.Entry> targets = new ArrayList<TrashStore.Entry>();
        for (TrashStore.Entry e : current()) if (selected.contains(e.id)) targets.add(e);
        selected.clear();
        selectionMode = false;
        restoreThrough(targets);
    }

    private List<TrashStore.Entry> one(TrashStore.Entry e) {
        List<TrashStore.Entry> list = new ArrayList<TrashStore.Entry>();
        list.add(e);
        return list;
    }

    /**
     * Every restore copies bytes, so none of them runs on the drawing thread. The sheet counts what
     * is done, and when it ends the list reloads, so what he sees always matches what is on disk.
     */
    private void restoreThrough(List<TrashStore.Entry> targets) {
        if (targets == null || targets.isEmpty()) { snack("Nothing selected"); return; }
        if (RestoreJob.busy()) { snack("A restore is still running"); return; }
        RestoreJob job = new RestoreJob(targets);
        RestoreJob.onFinished = new Runnable() {
            public void run() {
                MediaRepo.NEEDS_RELOAD = true;
                if (isFinishing()) return;
                if (android.os.Build.VERSION.SDK_INT >= 17 && isDestroyed()) return;
                refresh();          // the list must agree with the disk when the job ends
            }
        };
        job.start(this);
        RestoreJob.attach(this);
    }

    /** Emptying the bin: its own thread, a count, the current name, and a Stop that means it. */
    private void removeThrough(List<TrashStore.Entry> targets) {
        if (targets == null || targets.isEmpty()) { snack("Nothing selected"); return; }
        if (PurgeJob.busy()) { snack("A removal is still running"); return; }
        PurgeJob job = new PurgeJob(targets);
        PurgeJob.onFinished = new Runnable() {
            public void run() {
                MediaRepo.NEEDS_RELOAD = true;
                if (isFinishing()) return;
                if (android.os.Build.VERSION.SDK_INT >= 17 && isDestroyed()) return;
                refresh();
            }
        };
        job.start(this);
        PurgeJob.attach(this);
    }

    private void restoreAll() {
        restoreThrough(current());
    }

    private void confirmDeleteSelected() {
        final List<TrashStore.Entry> items = current();
        final List<TrashStore.Entry> targets = new ArrayList<TrashStore.Entry>();
        for (TrashStore.Entry e : items) if (selected.contains(e.id)) targets.add(e);
        if (targets.isEmpty()) { snack("Nothing selected"); return; }
        new AlertDialog.Builder(this)
                .setTitle("Delete permanently?")
                .setMessage(Ui.count(targets.size(), "item", "items") + " will be gone for good. This cannot be undone.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete permanently (" + targets.size() + ")", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        // final removal is file work, so it goes through a job with a count and a
                        // Stop, exactly like the delete that put these here
                        selected.clear();
                        selectionMode = false;
                        removeThrough(targets);
                    }
                }).show();
    }

    private void confirmDeleteAll() {
        final List<TrashStore.Entry> items = current();
        if (items.isEmpty()) { snack("Trash is already empty"); return; }
        new AlertDialog.Builder(this)
                .setTitle("Empty trash?")
                .setMessage(Ui.count(items.size(), "item", "items") + " will be gone for good. This cannot be undone.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete permanently (" + items.size() + ")", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        int gone = TrashStore.empty(TrashActivity.this);
                        selectionMode = false;
                        selected.clear();
                        refresh();
                        snack(gone == items.size() ? "Trash emptied"
                                : gone + " of " + items.size() + " removed \u00B7 the rest could not be deleted");
                    }
                }).show();
    }

    private Bitmap decode(String path) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, o);
            int sample = 1;
            while (o.outWidth / (sample * 2) >= 400 && o.outHeight / (sample * 2) >= 400) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            return BitmapFactory.decodeFile(path, o2);
        } catch (Throwable t) {
            return null;
        }
    }

    private TextView snackbar;
    private TextView bannerText;

    /** A short report of what actually happened, not a generic success. */
    @Override
    protected void onResume() {
        super.onResume();
        if (bannerText != null) bannerText.setText(TrashStore.policyLine(this));
        refresh();
    }

    private void snack(String message) {
        if (snackbar != null) root.removeView(snackbar);
        snackbar = Ui.text(this, message, 12, 0xFFF2F2F7, false);
        snackbar.setPadding(Ui.dp(this, 18), Ui.dp(this, 13), Ui.dp(this, 18), Ui.dp(this, 13));
        snackbar.setBackground(Ui.round(0xE6141418, 16, this));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        lp.setMargins(0, 0, 0, Ui.dp(this, 88));
        root.addView(snackbar, lp);
        snackbar.postDelayed(new Runnable() {
            public void run() {
                if (snackbar != null) root.removeView(snackbar);
                snackbar = null;
            }
        }, 2600);
    }
}
