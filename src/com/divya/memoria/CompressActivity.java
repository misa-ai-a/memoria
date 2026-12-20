package com.divya.memoria;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.DialogInterface;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

public class CompressActivity extends BaseActivity {

    public static List<MediaItem> ITEMS = new ArrayList<MediaItem>();

    private final Handler ui = new Handler(Looper.getMainLooper());
    private long target = 1024 * 1024;
    private int format = Compressor.FORMAT_JPEG;
    private boolean maxSave = false;
    private boolean stripMeta = false;
    private LinearLayout chipsPreset;
    private LinearLayout chipsTarget, chipsFormat, list;
    private RingView ring;
    private TextView pct, summary, sizes;
    private TextView action;
    private boolean running = false;
    private int selected = 0;
    private BeforeAfterView compare;
    private android.graphics.Bitmap cmpBefore, cmpAfter;
    private TextView previewTitle, previewMeta, previewHead;
    private ImageView videoFrame;
    private TextView videoResLabel;
    private Bitmap videoFrameBitmap;
    private LinearLayout resultCard;
    private int previewToken = 0;
    private java.io.File compressedPreview;
    private Runnable previewRun;

    // the progress sheet: one job, shown live, with a Stop that finishes the item it is on
    private Dialog sheet;
    private LinearLayout sheetBody;
    private TextView sheetTitle, sheetCount, sheetPct, sheetCurrent;
    private Ui.ProgressLine sheetBar;
    private TextView nDone, nSkipped, nFailed, nSaved;
    private LinearLayout sheetLog;
    private ScrollView sheetLogScroll;
    private TextView stopBtn;
    private int appliedLog = 0;
    private boolean summaryShown = false;
    private boolean summarySeen = false;

    @Override
    protected void onCreate(Bundle b) {
        Ui.BLUR = Prefs.blur(this);
        Ui.apply(Prefs.theme(this), Prefs.dark(this));
        setTheme(Prefs.dark(this) ? R.style.Theme_Memoria_Dark : R.style.Theme_Memoria_Light);
        super.onCreate(b);
        if (ITEMS == null || ITEMS.isEmpty()) { Ui.toast(this, "Nothing selected to compress"); finish(); return; }
        // a finished run belongs to the last visit; this screen opens clean unless work is running
        if (CompressService.JOB != null && !CompressService.JOB.running) CompressService.JOB = null;
        build();
        renderRows();
        selectItem(0);
        attachJob();
    }

    @Override
    protected void onResume() {
        super.onResume();
        CompressService.listener = new CompressService.Listener() {
            public void onCompressChanged() { onJobChanged(); }
        };
        CompressService.Job j = CompressService.JOB;
        if (j != null && (j.running || !summarySeen)) {
            // a job that kept running while this screen was away comes back with its own progress
            showSheet();
            onJobChanged();
        }
    }

    @Override
    protected void onPause() {
        CompressService.listener = null;
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        ITEMS = new ArrayList<MediaItem>();  // no draft kept after the screen closes
        if (videoFrameBitmap != null && !videoFrameBitmap.isRecycled()) videoFrameBitmap.recycle();
        videoFrameBitmap = null;
        CompressService.listener = null;
        hideSheet();
        super.onDestroy();
    }

    private void build() {
        FrameLayout rootFrame = new FrameLayout(this);
        rootFrame.setBackground(Ui.background(this));

        ScrollView sc = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 150));
        sc.addView(root);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 16), Ui.dp(this, 8));
        ImageView back = Ui.icon(this, R.drawable.ic_back, Ui.TEXT, 20);
        back.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
        back.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { finish(); }
        });
        head.addView(back);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(Ui.dp(this, 8), 0, 0, 0);
        titles.addView(Ui.heading(this, "Compress"));
        long total = 0;
        for (MediaItem m : ITEMS) total += m.size;
        subtitle = Ui.text(this, Ui.count(ITEMS.size(), "item", "items") + " · " + Ui.size(total), 13, Ui.DIM, false);
        titles.addView(subtitle);
        head.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(head);

        boolean anyPhoto = false;
        for (MediaItem m : ITEMS) if (!m.video) { anyPhoto = true; break; }
        videoOnly = !anyPhoto;

        chipsTarget = chipRow();
        groupSize = chipGroup("Size", chipsTarget);
        root.addView(groupSize);
        buildTargetChips();

        chipsFormat = chipRow();
        groupFormat = chipGroup("Format", chipsFormat);
        root.addView(groupFormat);
        buildFormatChips();

        chipsPreset = chipRow();
        root.addView(chipGroup("Quality", chipsPreset));
        buildPresetChips();

        LinearLayout metaRow = new LinearLayout(this);
        metaRow.setGravity(Gravity.CENTER_VERTICAL);
        metaRow.setPadding(Ui.dp(this, 20), Ui.dp(this, 12), Ui.dp(this, 20), 0);
        LinearLayout metaCol = new LinearLayout(this);
        metaCol.setOrientation(LinearLayout.VERTICAL);
        metaCol.addView(Ui.text(this, "Strip metadata", 14, Ui.TEXT, true));
        metaCol.addView(Ui.text(this, "Off keeps camera and location details", 11, Ui.DIM, false));
        metaRow.addView(metaCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        ToggleView strip = new ToggleView(this);
        strip.setOn(false);
        strip.setListener(new ToggleView.OnChange() {
            public void onChanged(boolean v) { stripMeta = v; schedulePreview(); }
        });
        metaRow.addView(strip);
        root.addView(metaRow);
        groupMeta = metaRow;
        // a video has no JPEG/WebP choice and no size target: those chips would be a promise the
        // video path cannot keep, so a video-only selection does not show them at all
        if (videoOnly) {
            groupSize.setVisibility(View.GONE);
            groupFormat.setVisibility(View.GONE);
            groupMeta.setVisibility(View.GONE);
        }

        LinearLayout previewCard = new LinearLayout(this);
        previewCard.setOrientation(LinearLayout.VERTICAL);
        previewCard.setBackground(Ui.glass(this, 22));
        previewCard.setPadding(Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12));
        LinearLayout.LayoutParams previewCardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        previewCardLp.setMargins(Ui.dp(this, 20), Ui.dp(this, 12), Ui.dp(this, 20), Ui.dp(this, 2));
        previewCard.setLayoutParams(previewCardLp);

        previewTitle = Ui.text(this, "Live preview", 12, Ui.DIM, true);
        previewTitle.setVisibility(View.GONE);

        // one photo, split: the real original on one side, the real compressed file on the other
        compare = new BeforeAfterView(this);
        compare.setBackground(Ui.round(Ui.SURFACE2, 18, this));
        compare.setClipToOutline(true);
        LinearLayout.LayoutParams cmpLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 300));
        cmpLp.setMargins(0, Ui.dp(this, 6), 0, 0);
        previewCard.addView(compare, cmpLp);
        // tap: the photo on its own, full screen, zoomable, in the same viewer as everywhere else
        compare.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { openCurrentInViewer(); }
        });
        // hold: the two sides large, so the difference can be judged at real detail
        compare.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View v) { openFullCompare(); return true; }
        });

        videoFrame = new ImageView(this);
        videoFrame.setScaleType(ImageView.ScaleType.CENTER_CROP);
        videoFrame.setBackground(Ui.round(Ui.SURFACE2, 18, this));
        videoFrame.setClipToOutline(true);
        LinearLayout.LayoutParams vfLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 260));
        vfLp.setMargins(0, Ui.dp(this, 6), 0, 0);
        videoFrame.setLayoutParams(vfLp);
        videoFrame.setVisibility(View.GONE);
        previewCard.addView(videoFrame);
        videoResLabel = Ui.text(this, "", 11, 0xFFFFFFFF, true);
        videoResLabel.setBackground(Ui.round(0x99000000, 10, this));
        videoResLabel.setPadding(Ui.dp(this, 8), Ui.dp(this, 4), Ui.dp(this, 8), Ui.dp(this, 4));
        videoResLabel.setVisibility(View.GONE);
        FrameLayout stageWrap = null;

        previewHead = Ui.text(this, "Working out the result…", 13, Ui.TEXT, true);
        previewHead.setPadding(0, Ui.dp(this, 12), 0, 0);
        previewCard.addView(previewHead);
        previewMeta = Ui.text(this, "", 11, Ui.DIM, false);
        previewMeta.setPadding(0, Ui.dp(this, 3), 0, 0);
        previewCard.addView(previewMeta);

        // nothing to gain in size is not a dead end: he can still ask for the copy
        forceBtn = Ui.pillButton(this, "Compress anyway", false);
        forceBtn.setTextSize(12);
        forceBtn.setVisibility(View.GONE);
        forceBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { startRun(true, ITEMS); }
        });
        LinearLayout.LayoutParams fbp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fbp.setMargins(0, Ui.dp(this, 10), 0, 0);
        previewCard.addView(forceBtn, fbp);
        root.addView(previewCard);

        LinearLayout card = new LinearLayout(this);
        resultCard = card;
        card.setVisibility(View.GONE);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(Ui.glass(this, 24));
        card.setPadding(Ui.dp(this, 18), Ui.dp(this, 18), Ui.dp(this, 18), Ui.dp(this, 18));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.setMargins(Ui.dp(this, 20), Ui.dp(this, 16), Ui.dp(this, 20), 0);
        card.setLayoutParams(clp);

        FrameLayout ringBox = new FrameLayout(this);
        ring = new RingView(this);
        ringBox.addView(ring, new FrameLayout.LayoutParams(Ui.dp(this, 104), Ui.dp(this, 104)));
        LinearLayout vals = new LinearLayout(this);
        vals.setOrientation(LinearLayout.VERTICAL);
        vals.setGravity(Gravity.CENTER);
        pct = Ui.text(this, "0%", 22, Ui.TEXT, true);
        TextView cap = Ui.text(this, "smaller", 9, Ui.DIM, false);
        vals.addView(pct);
        vals.addView(cap);
        ringBox.addView(vals, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        card.addView(ringBox);

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setPadding(Ui.dp(this, 18), 0, 0, 0);
        sizes = Ui.text(this, "", 16, Ui.TEXT, true);
        summary = Ui.text(this, "Originals are never changed", 12, Ui.DIM, false);
        summary.setPadding(0, Ui.dp(this, 4), 0, 0);
        info.addView(sizes);
        info.addView(summary);
        card.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(card);

        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(Ui.dp(this, 20), Ui.dp(this, 14), Ui.dp(this, 20), 0);
        root.addView(list);

        rootFrame.addView(sc, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        action = Ui.pillButton(this, "Compress " + Ui.count(ITEMS.size(), "item", "items"), true);
        action.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { start(); }
        });
        FrameLayout.LayoutParams alp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.gravity = Gravity.BOTTOM;
        alp.setMargins(Ui.dp(this, 20), 0, Ui.dp(this, 20), Ui.dp(this, 22));
        rootFrame.addView(action, alp);

        setContentView(rootFrame);
        updateSizes(0, 0);
    }

    private TextView forceBtn;
    private TextView subtitle;
    private View groupSize, groupFormat, groupMeta;
    private boolean videoOnly = false;

    private LinearLayout chipRow() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        return l;
    }

    /** A small label and one row of pills, so three groups read as three groups. */
    private View chipGroup(String label, LinearLayout row) {
        LinearLayout block = new LinearLayout(this);
        block.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(Ui.dp(this, 20), Ui.dp(this, 10), Ui.dp(this, 20), 0);
        block.setLayoutParams(lp);
        TextView t = Ui.text(this, label, 10, Ui.DIM, true);
        t.setPadding(Ui.dp(this, 4), 0, 0, Ui.dp(this, 5));
        block.addView(t);
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setClipToPadding(false);
        hs.addView(row);
        block.addView(hs);
        return block;
    }

    private TextView compactChip(String label, boolean active) {
        TextView t = Ui.text(this, label, 11, active ? Ui.onAccent() : Ui.DIM, active);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setPadding(Ui.dp(this, 11), Ui.dp(this, 6), Ui.dp(this, 11), Ui.dp(this, 6));
        t.setBackground(active ? Ui.pill(this) : Ui.pillGhost(this));
        return t;
    }

    private void buildTargetChips() {
        chipsTarget.removeAllViews();
        final String[] names = {"Under 500 KB", "Under 1 MB", "Under 2 MB", "Custom"};
        final long[] values = {500 * 1024, 1024 * 1024, 2 * 1024 * 1024, -1};
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            TextView chip = compactChip(names[i], target == values[i] || (values[i] == -1 && target > 0 && target != 500 * 1024 && target != 1024 * 1024 && target != 2 * 1024 * 1024));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, Ui.dp(this, 8), 0);
            chip.setLayoutParams(lp);
            chip.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (values[idx] == -1) askCustom();
                    else { target = values[idx]; buildTargetChips(); schedulePreview(); }
                }
            });
            chipsTarget.addView(chip);
        }
    }

    private void askCustom() {
        final EditText in = new EditText(this);
        in.setHint("Size in KB");
        in.setTextColor(Ui.TEXT);
        in.setHintTextColor(Ui.DIM);
        new AlertDialog.Builder(this).setTitle("Custom target size").setView(in)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Set", new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int w) {
                        try {
                            long kb = Long.parseLong(in.getText().toString().trim());
                            if (kb > 10) { target = kb * 1024; buildTargetChips(); schedulePreview(); }
                        } catch (Throwable t) { Ui.toast(CompressActivity.this, "Enter a number in KB"); }
                    }
                }).show();
    }

    private void buildPresetChips() {
        chipsPreset.removeAllViews();
        final String[] names = {"High quality", "Max save"};
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            TextView chip = compactChip(names[i], (maxSave && i == 1) || (!maxSave && i == 0));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, Ui.dp(this, 8), 0);
            chip.setLayoutParams(lp);
            chip.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { maxSave = idx == 1; buildPresetChips(); schedulePreview(); }
            });
            chipsPreset.addView(chip);
        }
    }

    private void buildFormatChips() {
        chipsFormat.removeAllViews();
        final String[] names = {"JPEG", "WebP", "PNG"};
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            TextView chip = compactChip(names[i], format == i);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, Ui.dp(this, 8), 0);
            chip.setLayoutParams(lp);
            chip.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { format = idx; buildFormatChips(); schedulePreview(); }
            });
            chipsFormat.addView(chip);
        }
    }

    private void updateSizes(long before, long after) {
        if (before == 0) {
            sizes.setText("Target " + (target >= 1024 * 1024 ? (target / (1024 * 1024)) + " MB" : (target / 1024) + " KB") + " · " + Compressor.label(format));
            ring.setProgress(0);
            pct.setText("0%");
            return;
        }
        sizes.setText(Ui.size(before) + " → " + Ui.size(after));
        long saved = Math.max(0, before - after);
        summary.setText(Ui.size(saved) + " saved · originals untouched");
        float ratio = before > 0 ? (float) saved / before : 0f;
        ring.setProgress(ratio);
        pct.setText(Math.round(ratio * 100) + "%");
    }

    /** The item being previewed, opened in the viewer so zoom behaves as it does everywhere. */
    private void openCurrentInViewer() {
        if (ITEMS.isEmpty()) return;
        MediaItem m = ITEMS.get(Math.max(0, Math.min(selected, ITEMS.size() - 1)));
        if (m == null || m.uri == null) return;
        android.content.Intent i = new android.content.Intent(this, ViewerActivity.class);
        i.putExtra("uri", m.uri.toString());
        startActivity(i);
    }

    private void openFullCompare() {
        if (cmpBefore == null || cmpAfter == null) return;
        CompareActivity.BEFORE = cmpBefore;
        CompareActivity.AFTER = cmpAfter;
        CompareActivity.LABEL_A = "Original";
        CompareActivity.LABEL_B = "Compressed";
        startActivity(new android.content.Intent(this, CompareActivity.class));
    }

    private void selectItem(int index) {
        if (ITEMS.isEmpty()) return;
        selected = Math.max(0, Math.min(index, ITEMS.size() - 1));
        MediaItem m = ITEMS.get(selected);
        previewTitle.setText("Preview · " + (m.name == null ? "item" : m.name));
        compare.clear();
        schedulePreview();
    }

    private void schedulePreview() {
        final int token = ++previewToken;
        if (previewRun != null) ui.removeCallbacks(previewRun);
        previewRun = new Runnable() {
            public void run() { runPreview(token); }
        };
        ui.postDelayed(previewRun, 260);
    }

    private void runPreview(final int token) {
        if (ITEMS.isEmpty()) return;
        final MediaItem m = ITEMS.get(Math.min(selected, ITEMS.size() - 1));
        if (m.video) {
            compare.clear();
            compare.setVisibility(View.GONE);
            loadVideoFrame(m);
            long durMs = Math.max(1000, m.durationMs);
            long bits = (long) (m.size > 0 ? m.size * 8 : 0);
            // the encoder's own arithmetic, not a second guess at it
            if (m.size <= 0 || m.width <= 0 || m.height <= 0) {
                // an estimate we cannot compute is not a number: say so instead of inventing one
                previewHead.setText("Cannot estimate this one");
                previewMeta.setText("This file does not report its size or resolution. It can still be compressed - the saving shows after it runs.");
                return;
            }
            long est = VideoCompressor.estimateBytes(m.size, durMs, m.width, m.height, maxSave);
            long secs = Math.max(1, durMs / 1000);
            int srcBps = (int) Math.min(Integer.MAX_VALUE, m.size * 8 / secs);
            int[] out = VideoCompressor.scaledSize(m.width, m.height, maxSave);
            int outBps = VideoCompressor.outBitrateFor(m.width, m.height, srcBps, maxSave);
            previewHead.setText("Estimated result");
            // the preset chip above already names the preset; this line carries the numbers instead
            previewMeta.setText("About " + Ui.size(est) + " from " + Ui.size(m.size)
                    + "\n" + m.width + "\u00D7" + m.height + " \u2192 " + out[0] + "\u00D7" + out[1]
                    + "  \u00B7  " + mbps(srcBps) + " \u2192 " + mbps(outBps));
            return;
        }
        if (videoFrame != null) videoFrame.setVisibility(View.GONE);
        if (videoResLabel != null) videoResLabel.setVisibility(View.GONE);
        compare.setVisibility(View.VISIBLE);
        final long tgt = target;
        final int fmt = format;
        final boolean ms = maxSave, sm = stripMeta;
        previewHead.setText("Working out the result…");
        previewMeta.setText("");
        new Thread(new Runnable() {
            public void run() {
                final Compressor.Result res = Compressor.compress(CompressActivity.this, m.uri, tgt, fmt, ms, sm);
                ui.post(new Runnable() {
                    public void run() {
                        if (token != previewToken) return;
                        if (res == null || res.data == null) {
                            previewHead.setText("This photo could not be compressed");
                            previewMeta.setText("Try another photo or another setting.");
                            compare.clear();
                            return;
                        }
                        // the original and the actual output bytes, both decoded for the slider
                        if (token != previewToken) return;
                        Bitmap orig = Img.load(CompressActivity.this, m.uri, 900);
                        Bitmap bmp = decodeSmall(res.data, 900);
                        cmpBefore = orig;
                        cmpAfter = bmp;
                        compare.setBoth(orig, bmp);   // one item, one crop, only the quality differs
                        long before = m.size > 0 ? m.size : res.data.length;
                        long after = res.data.length;
                        long saved = Math.max(0, before - after);
                        int pctSaved = before > 0 ? (int) Math.round(saved * 100.0 / before) : 0;
                        savePreviewFile(res.data);
                        String tail = "  ·  q" + res.quality + "  ·  " + res.width + "\u00D7" + res.height;
                        if (forceBtn != null) forceBtn.setVisibility(saved <= 0 ? View.VISIBLE : View.GONE);
                        if (saved <= 0) {
                            previewHead.setText(ITEMS.size() > 1 ? "This one is already as small as it goes" : "Already as small as it goes at this setting");
                            previewMeta.setText("Stays " + Ui.size(after) + tail);
                        } else {
                            previewHead.setText(pctSaved + "% smaller");
                            previewMeta.setText(Ui.size(before) + "  \u2192  " + Ui.size(after) + tail);
                        }
                    }
                });
            }
        }).start();
    }

    private void openPreview(int start) {
        if (ITEMS.isEmpty()) return;
        MediaItem m = ITEMS.get(Math.min(selected, ITEMS.size() - 1));
        if (m.video) return;
        PreviewActivity.open(this, m.uri, compressedPreview, "Original", "Compressed", start);
    }

    /** First frame of the video, decoded small, with the resolution it is about to become. */
    private void loadVideoFrame(final MediaItem m) {
        if (videoFrame == null) return;
        final int[] out = VideoCompressor.scaledSize(m.width, m.height, maxSave);
        if (videoResLabel != null) {
            videoResLabel.setText(m.width + "\u00D7" + m.height + "  \u2192  " + out[0] + "\u00D7" + out[1]);
            videoResLabel.setVisibility(View.VISIBLE);
        }
        videoFrame.setVisibility(View.VISIBLE);
        if (videoFrameBitmap != null) return;   // one decode per screen, not one per preset tap
        new Thread(new Runnable() {
            public void run() {
                android.media.MediaMetadataRetriever r = new android.media.MediaMetadataRetriever();
                final Bitmap b;
                try {
                    r.setDataSource(CompressActivity.this, m.uri);
                    Bitmap raw = null;
                    if (android.os.Build.VERSION.SDK_INT >= 27) {
                        try { raw = r.getScaledFrameAtTime(0, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 480, 270); }
                        catch (Throwable ignored) { }
                    }
                    if (raw == null) {
                        Bitmap full = r.getFrameAtTime(0, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                        if (full != null) { raw = Bitmap.createScaledBitmap(full, 480, 270, true); if (raw != full) full.recycle(); }
                    }
                    b = raw;
                } catch (Throwable t) {
                    runOnUiThread(new Runnable() { public void run() { if (videoFrame != null) videoFrame.setVisibility(View.GONE); } });
                    return;
                } finally {
                    try { r.release(); } catch (Throwable ignored) { }
                }
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (isFinishing() || isDestroyed()) { if (b != null) b.recycle(); return; }
                        videoFrameBitmap = b;
                        if (videoFrame != null && b != null) videoFrame.setImageBitmap(b);
                        else if (videoFrame != null) videoFrame.setVisibility(View.GONE);
                    }
                });
            }
        }).start();
    }

    /** "3.5 Mbps" - a bitrate is easier to judge than a byte count. */
    private static String mbps(int bps) {
        return String.format(java.util.Locale.US, "%.1f Mbps", bps / 1000000f);
    }

    private void savePreviewFile(byte[] data) {
        try {
            java.io.File f = new java.io.File(getCacheDir(), "compress_preview.jpg");
            java.io.FileOutputStream out = new java.io.FileOutputStream(f);
            out.write(data);
            out.close();
            compressedPreview = f;
        } catch (Throwable t) {
            compressedPreview = null;
        }
    }

    private static Bitmap decodeSmall(byte[] data, int maxPx) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, o);
        int sample = 1;
        while (o.outWidth / (sample * 2) >= maxPx && o.outHeight / (sample * 2) >= maxPx) sample *= 2;
        BitmapFactory.Options o2 = new BitmapFactory.Options();
        o2.inSampleSize = sample;
        return BitmapFactory.decodeByteArray(data, 0, data.length, o2);
    }

    private void renderRows() {
        list.removeAllViews();
        if (ITEMS.size() <= 1) { list.setVisibility(View.GONE); return; }
        for (final MediaItem m : ITEMS) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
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
            row.addView(iv, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)));
            Thumbs.load(this, m, iv);
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setPadding(Ui.dp(this, 12), 0, 0, 0);
            col.addView(Ui.text(this, m.name, 13, Ui.TEXT, true));
            TextView meta = Ui.text(this, Ui.size(m.size), 11, Ui.DIM, false);
            meta.setPadding(0, Ui.dp(this, 3), 0, 0);
            col.addView(meta);
            row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView state = Ui.text(this, "", 13, Ui.DIM, false);
            state.setTag("state");
            row.addView(state);
            final int rowIndex = ITEMS.indexOf(m);
            row.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { selectItem(rowIndex); }
            });
            list.addView(row);
        }
    }

    // ---- progress sheet ----

    private void attachJob() {
        CompressService.Job j = CompressService.JOB;
        if (j == null) return;
        if (j.running) action.setText("Compressing\u2026");
    }

    private void onJobChanged() {
        CompressService.Job j = CompressService.JOB;
        if (j == null) return;
        if (sheet != null && sheet.isShowing()) updateSheet(j);
        if (j.finished) {
            running = false;
            long before = j.beforeBytes;
            long after = Math.max(0, before - j.savedBytes);
            if (resultCard != null) resultCard.setVisibility(View.VISIBLE);
            updateSizes(before, after);
            action.setText("Done \u00B7 saved " + Ui.size(Math.max(0, j.savedBytes)));
            MediaRepo.NEEDS_RELOAD = true;
        }
    }

    private void showSheet() {
        buildSheet();
        CompressService.Job j = CompressService.JOB;
        if (j == null) return;
        if (j.finished) buildSummaryBody(j);
        else buildRunningBody();
        updateSheet(j);
        try { if (!sheet.isShowing()) sheet.show(); } catch (Throwable t) { }
    }

    private void hideSheet() {
        try { if (sheet != null) sheet.dismiss(); } catch (Throwable ignored) { }
        sheet = null;
        sheetBody = null;
        sheetCount = null;
        sheetBar = null;
        sheetCurrent = null;
        sheetLog = null;
        sheetLogScroll = null;
        stopBtn = null;
        nDone = nSkipped = nFailed = nSaved = null;
        appliedLog = 0;
        summaryShown = false;
    }

    private void buildSheet() {
        if (sheet != null) return;
        sheet = new Dialog(this);
        sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        // a solid card: this sits over the screen and nothing behind it may show through
        box.setBackground(Ui.round(Ui.SURFACE_SOLID, 26, this));
        box.setPadding(Ui.dp(this, 18), Ui.dp(this, 12), Ui.dp(this, 18), Ui.dp(this, 16));

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        sheetTitle = Ui.text(this, "Compressing", 16, Ui.TEXT, true);
        head.addView(sheetTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        FrameLayout close = new FrameLayout(this);
        close.setClickable(true);
        FrameLayout.LayoutParams cip = new FrameLayout.LayoutParams(Ui.dp(this, 16), Ui.dp(this, 16));
        cip.gravity = Gravity.CENTER;
        close.addView(Ui.icon(this, R.drawable.ic_close, Ui.DIM, 16), cip);
        close.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { onSheetClose(); }
        });
        head.addView(close, new LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48)));
        box.addView(head);

        sheetBody = new LinearLayout(this);
        sheetBody.setOrientation(LinearLayout.VERTICAL);
        box.addView(sheetBody);

        sheet.setContentView(box);
        Window w = sheet.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0x00000000));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = 0.80f;
            lp.width = WindowManager.LayoutParams.MATCH_PARENT;
            lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
            lp.gravity = Gravity.BOTTOM;
            w.setAttributes(lp);
        }
        sheet.setCanceledOnTouchOutside(false);
        sheet.setOnKeyListener(new DialogInterface.OnKeyListener() {
            public boolean onKey(DialogInterface d, int code, KeyEvent e) {
                if (code == KeyEvent.KEYCODE_BACK && e.getAction() == KeyEvent.ACTION_UP) {
                    // back leaves the sheet but not the work: the notification carries it now
                    hideSheet();
                    return true;
                }
                return false;
            }
        });
    }

    private void buildRunningBody() {
        if (sheetBody == null) return;
        sheetBody.removeAllViews();
        summaryShown = false;
        sheetTitle.setText("Compressing");

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        sheetCount = Ui.text(this, "0 of 0", 22, Ui.TEXT, true);
        sheetPct = Ui.text(this, "0%", 13, Ui.DIM, true);
        sheetPct.setGravity(Gravity.END);
        row.addView(sheetCount, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(sheetPct);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.setMargins(0, Ui.dp(this, 8), 0, 0);
        sheetBody.addView(row, rlp);

        sheetBar = new Ui.ProgressLine(this);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 6));
        blp.setMargins(0, Ui.dp(this, 10), 0, 0);
        sheetBody.addView(sheetBar, blp);

        sheetCurrent = Ui.text(this, "Preparing\u2026", 12, Ui.DIM, false);
        sheetCurrent.setSingleLine(true);
        sheetCurrent.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.setMargins(0, Ui.dp(this, 8), 0, 0);
        sheetBody.addView(sheetCurrent, clp);

        LinearLayout stats = new LinearLayout(this);
        stats.setOrientation(LinearLayout.HORIZONTAL);
        stats.setBackground(Ui.round(Ui.SURFACE2, 16, this));
        stats.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
        nDone = statCell(stats, "Done", 17);
        nSkipped = statCell(stats, "Skipped", 17);
        nFailed = statCell(stats, "Failed", 17);
        nSaved = statCell(stats, "Saved", 15);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.setMargins(0, Ui.dp(this, 12), 0, 0);
        sheetBody.addView(stats, slp);

        sheetLogScroll = new ScrollView(this);
        sheetLogScroll.setVerticalScrollBarEnabled(false);
        sheetLog = new LinearLayout(this);
        sheetLog.setOrientation(LinearLayout.VERTICAL);
        sheetLog.setPadding(Ui.dp(this, 2), Ui.dp(this, 6), Ui.dp(this, 2), Ui.dp(this, 2));
        sheetLogScroll.addView(sheetLog);
        LinearLayout.LayoutParams lglp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 152));
        lglp.setMargins(0, Ui.dp(this, 8), 0, 0);
        sheetBody.addView(sheetLogScroll, lglp);

        stopBtn = Ui.pillButton(this, "Stop", false);
        stopBtn.setBackground(Ui.roundStroke(Ui.SURFACE2, 999, 0x66FF6B6B, this));
        stopBtn.setTextColor(Ui.danger());
        stopBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { stopJob(); }
        });
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stlp.setMargins(0, Ui.dp(this, 12), 0, 0);
        sheetBody.addView(stopBtn, stlp);

        TextView hint = Ui.text(this, "Stops after the item it is on now. Finished items are already saved.", 11, Ui.DIM, false);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, Ui.dp(this, 8), 0, 0);
        sheetBody.addView(hint);
    }

    private TextView statCell(LinearLayout parent, String label, float sizeSp) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER);
        TextView n = Ui.text(this, "0", sizeSp, Ui.TEXT, true);
        n.setGravity(Gravity.CENTER);
        TextView l = Ui.text(this, label, 10, Ui.DIM, false);
        l.setGravity(Gravity.CENTER);
        l.setPadding(0, Ui.dp(this, 2), 0, 0);
        cell.addView(n);
        cell.addView(l);
        parent.addView(cell, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return n;
    }

    private void updateSheet(CompressService.Job j) {
        if (j.finished && !summaryShown) { buildSummaryBody(j); return; }
        if (sheetCount == null || sheetBar == null) return;
        sheetCount.setText(j.processed() + " of " + j.total);
        int pct = overallPct(j);
        sheetPct.setText(pct + "%");
        sheetBar.setProgress(pct / 100f);
        sheetCurrent.setText(j.current == null || j.current.length() == 0 ? "Preparing\u2026" : j.current);
        if (nDone != null) nDone.setText(String.valueOf(j.done));
        if (nSkipped != null) nSkipped.setText(String.valueOf(j.skipped));
        if (nFailed != null) nFailed.setText(String.valueOf(j.failed));
        if (nSaved != null) nSaved.setText(j.savedBytes > 0 ? Ui.size(j.savedBytes) : "0 MB");
        if (stopBtn != null) {
            if (j.stopRequested) {
                stopBtn.setText("Stopping after this one\u2026");
                stopBtn.setEnabled(false);
            } else {
                stopBtn.setText("Stop");
                stopBtn.setEnabled(true);
            }
        }
        appendLog(j);
    }

    private void appendLog(CompressService.Job j) {
        if (sheetLog == null) return;
        while (appliedLog < j.log.size()) {
            CompressService.Entry e = j.log.get(appliedLog);
            appliedLog++;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 4));
            TextView name = Ui.text(this, e.name, 12, Ui.TEXT, false);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            String word = e.status == CompressService.ST_DONE ? "done"
                    : (e.status == CompressService.ST_SKIPPED ? "already small" : "failed");
            TextView st = Ui.text(this, word, 11, statusColor(e.status), true);
            st.setPadding(Ui.dp(this, 10), 0, 0, 0);
            row.addView(st);
            sheetLog.addView(row);
            markRow(appliedLog - 1, e.note, e.status);
        }
        if (sheetLogScroll != null) sheetLogScroll.post(scrollLog);
    }

    private final Runnable scrollLog = new Runnable() {
        public void run() {
            if (sheetLogScroll != null && sheetLog != null) {
                sheetLogScroll.smoothScrollTo(0, sheetLog.getHeight());
            }
        }
    };

    private void buildSummaryBody(CompressService.Job j) {
        if (sheetBody == null) return;
        summaryShown = true;
        sheetBody.removeAllViews();
        boolean stopped = j.stopRequested;
        sheetTitle.setText(stopped ? "Stopped" : "Finished");

        TextView big = Ui.text(this, stopped ? ("Stopped at " + j.processed() + " of " + j.total)
                : ("All " + j.total + " handled"), 22, Ui.TEXT, true);
        sheetBody.addView(big);

        TextView sub = Ui.text(this, CompressService.summaryText(j), 13, Ui.DIM, false);
        sub.setPadding(0, Ui.dp(this, 6), 0, 0);
        sheetBody.addView(sub);

        LinearLayout stats = new LinearLayout(this);
        stats.setOrientation(LinearLayout.HORIZONTAL);
        stats.setBackground(Ui.round(Ui.SURFACE2, 16, this));
        stats.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 12));
        ((TextView) statCell(stats, "Done", 17)).setText(String.valueOf(j.done));
        ((TextView) statCell(stats, "Skipped", 17)).setText(String.valueOf(j.skipped));
        ((TextView) statCell(stats, "Failed", 17)).setText(String.valueOf(j.failed));
        ((TextView) statCell(stats, "Saved", 15)).setText(j.savedBytes > 0 ? Ui.size(j.savedBytes) : "0 MB");
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.setMargins(0, Ui.dp(this, 14), 0, 0);
        sheetBody.addView(stats, slp);

        // everything skipped: one tap to force the copies instead of leaving him at a dead end
        if (j.done == 0 && j.failed == 0 && j.skipped > 0) {
            final List<MediaItem> again = new ArrayList<MediaItem>();
            for (int i = 0; i < j.log.size(); i++) {
                CompressService.Entry e = j.log.get(i);
                if (e.status == CompressService.ST_SKIPPED && e.item != null) again.add(e.item);
            }
            if (!again.isEmpty()) {
                TextView force = Ui.pillButton(this, "Compress anyway", false);
                force.setGravity(Gravity.CENTER);
                force.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        summarySeen = true;
                        hideSheet();
                        startRun(true, again);
                    }
                });
                LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                flp.setMargins(0, Ui.dp(this, 14), 0, 0);
                sheetBody.addView(force, flp);
            }
        }

        // the file that was just saved is one tap away, not something to go hunting for
        if (j.done > 0 && j.lastSavedUri != null) {
            final String savedUri = j.lastSavedUri;
            TextView open = Ui.pillButton(this, j.done == 1 ? "Open" : "Open last saved", false);
            open.setGravity(Gravity.CENTER);
            open.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    android.content.Intent i = new android.content.Intent(
                            CompressActivity.this, ViewerActivity.class);
                    i.putExtra("uri", savedUri);
                    startActivity(i);
                }
            });
            LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            olp.setMargins(0, Ui.dp(this, 14), 0, 0);
            sheetBody.addView(open, olp);
        }

        TextView done = Ui.pillButton(this, "Done", true);
        done.setGravity(Gravity.CENTER);
        done.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { summarySeen = true; hideSheet(); }
        });
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.setMargins(0, Ui.dp(this, 10), 0, 0);
        sheetBody.addView(done, dlp);
    }

    private int statusColor(int status) {
        if (status == CompressService.ST_DONE) return 0xFF6EE7B7;
        if (status == CompressService.ST_FAILED) return 0xFFFF8A8A;
        return Ui.DIM;
    }

    private int overallPct(CompressService.Job j) {
        if (j.total <= 0) return 0;
        float per = 100f / j.total;
        return Math.max(0, Math.min(100, Math.round(j.processed() * per + (j.itemPct / 100f) * per)));
    }

    private void stopJob() {
        CompressService.requestStop();
        CompressService.Job j = CompressService.JOB;
        if (j != null) updateSheet(j);
    }

    private void onSheetClose() {
        CompressService.Job j = CompressService.JOB;
        if (j != null && j.running) { stopJob(); return; }   // the same as Stop, never a silent dismiss
        summarySeen = true;
        hideSheet();
    }

    private byte[] readFile(java.io.File f) throws Exception {
        java.io.FileInputStream in = new java.io.FileInputStream(f);
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        in.close();
        return bo.toByteArray();
    }

    private void start() { startRun(false, ITEMS); }

    /** force: write a copy even when it is not smaller. items: the whole batch, or only the skipped ones. */
    private void startRun(boolean force, List<MediaItem> items) {
        if (CompressService.isRunning()) { showSheet(); return; }
        if (items == null || items.isEmpty()) return;
        running = true;
        summarySeen = false;
        appliedLog = 0;
        if (resultCard != null) resultCard.setVisibility(View.VISIBLE);
        action.setText("Compressing\u2026");
        CompressService.start(this, target, format, maxSave, stripMeta, force,
                new ArrayList<MediaItem>(items));
        showSheet();
    }

    private void markRow(final int index, final String text, final int status) {
        ui.post(new Runnable() {
            public void run() {
                if (index >= 0 && index < list.getChildCount()) {
                    LinearLayout row = (LinearLayout) list.getChildAt(index);
                    View v = row.findViewWithTag("state");
                    if (v instanceof TextView) {
                        ((TextView) v).setText(text);
                        ((TextView) v).setTextColor(statusColor(status));
                    }
                }
            }
        });
    }
}
