package com.divya.memoria;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.VideoView;

import java.io.File;

/** Video editor: trim and compress, both on the file you opened. */
public class VideoEditorActivity extends BaseActivity {

    private Uri uri;
    private long durationMs = 0;
    private int startMs = 0, endMs = 0;
    private int mode = 0; // 0 trim, 1 compress
    private boolean maxSave = false;

    private VideoView video;
    private LinearLayout controls, toolRow;
    private TextView applyButton, rangeLabel, posLabel;
    private FilmStripView strip;
    private Bitmap[] frames = new Bitmap[0];
    private boolean framesLoading = false;
    private volatile boolean cancelFlag = false;
    private AlertDialog dialog;
    private ProgressBar bar;
    private TextView dialogLabel;
    private boolean busy = false;

    @Override
    protected void onCreate(Bundle b) {
        Ui.BLUR = Prefs.blur(this);
        Ui.apply(Prefs.theme(this), Prefs.dark(this));
        setTheme(Prefs.dark(this) ? R.style.Theme_Memoria_Dark : R.style.Theme_Memoria_Light);
        super.onCreate(b);
        String s = getIntent().getStringExtra("uri");
        if (s == null) { Ui.toast(this, "No video to edit"); finish(); return; }
        uri = Uri.parse(s);
        // read the real duration from the file; the caller's extra is only a fallback
        long real = 0;
        try { real = VideoTools.durationOf(this, uri); } catch (Throwable ignored) { }
        if (real <= 0) real = getIntent().getLongExtra("duration", 0);
        durationMs = Math.max(1000, real);
        endMs = (int) durationMs;
        build();
        setMode(0);
    }

    private void build() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(Ui.background(this));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 16), Ui.dp(this, 8));
        android.widget.ImageView close = Ui.icon(this, R.drawable.ic_close, Ui.TEXT, 20);
        close.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
        close.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { finish(); }
        });
        top.addView(close);
        TextView title = Ui.text(this, "Edit video", 15, Ui.TEXT, true);
        title.setPadding(Ui.dp(this, 8), 0, 0, 0);
        top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(top);

        FrameLayout stage = new FrameLayout(this);
        stage.setBackgroundColor(Ui.photoBackdrop());
        video = new VideoView(this);
        stage.addView(video, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        android.widget.ImageView play = Ui.icon(this, R.drawable.ic_play, 0xFFFFFFFF, 30);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(Ui.dp(this, 30), Ui.dp(this, 30));
        plp.gravity = Gravity.CENTER;
        stage.addView(play, plp);
        play.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (video.isPlaying()) video.pause(); else video.start();
            }
        });
        // current position / total, bottom-left over the picture
        posLabel = Ui.text(this, "0:00 / " + time((int) durationMs), 11, 0xFFFFFFFF, true);
        android.graphics.drawable.GradientDrawable posBg = new android.graphics.drawable.GradientDrawable();
        posBg.setColor(0x99000000);
        posBg.setCornerRadius(Ui.dp(this, 10));
        posLabel.setBackground(posBg);
        posLabel.setPadding(Ui.dp(this, 8), Ui.dp(this, 4), Ui.dp(this, 8), Ui.dp(this, 4));
        FrameLayout.LayoutParams posLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        posLp.gravity = Gravity.BOTTOM | Gravity.START;
        posLp.setMargins(Ui.dp(this, 12), 0, 0, Ui.dp(this, 12));
        stage.addView(posLabel, posLp);
        video.setVideoURI(uri);
        video.setOnPreparedListener(new android.media.MediaPlayer.OnPreparedListener() {
            public void onPrepared(android.media.MediaPlayer mp) { tickPlayhead(); }
        });
        root.addView(stage, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        Glass.apply(this, sheet, 24);
        sheet.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 14));

        toolRow = new LinearLayout(this);
        toolRow.setOrientation(LinearLayout.HORIZONTAL);
        sheet.addView(toolRow);

        controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);
        controls.setPadding(0, Ui.dp(this, 12), 0, 0);
        sheet.addView(controls);

        applyButton = Ui.text(this, "Save a copy", 15, 0xFFFFFFFF, true);
        applyButton.setGravity(Gravity.CENTER);
        applyButton.setBackground(Ui.pill(this));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 48));
        alp.setMargins(0, Ui.dp(this, 14), 0, 0);
        applyButton.setLayoutParams(alp);
        applyButton.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { apply(); }
        });
        sheet.addView(applyButton);

        root.addView(sheet);
        setContentView(root);
    }

    private void buildTools() {
        toolRow.removeAllViews();
        String[] names = {"Trim", "Compress"};
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            TextView chip = Ui.chip(this, names[i], mode == i);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, Ui.dp(this, 8), 0);
            chip.setLayoutParams(lp);
            chip.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { setMode(idx); }
            });
            toolRow.addView(chip);
        }
    }

    private void setMode(int m) {
        mode = m;
        buildTools();
        controls.removeAllViews();
        if (m == 0) {
            rangeLabel = Ui.text(this, "Whole video · " + time(startMs) + " to " + time(endMs), 12, Ui.DIM, false);
            controls.addView(rangeLabel);

            // One timeline: frames, one selection between two handles, one playhead.
            strip = new FilmStripView(this);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 64));
            slp.setMargins(0, Ui.dp(this, 10), 0, Ui.dp(this, 4));
            strip.setLayoutParams(slp);
            strip.setDuration(durationMs);
            strip.setSelection(startMs, endMs);
            strip.setFrames(frames);
            strip.setListener(new FilmStripView.Listener() {
                public void onSelection(long s, long e) {
                    startMs = (int) s;
                    endMs = (int) e;
                    updateRangeLabel();
                }
                public void onScrub(long ms) {
                    try { video.seekTo((int) ms); } catch (Throwable ignored) { }
                    if (posLabel != null) posLabel.setText(time((int) ms) + " / " + time((int) durationMs));
                }
            });
            controls.addView(strip);
            if (frames.length == 0) loadFrames();
            applyButton.setText("Save trimmed copy");
        } else {
            final boolean[] presets = {false, true};
            String[] names = {"High quality preserved", "Max save"};
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int i = 0; i < names.length; i++) {
                final boolean ms = presets[i];
                TextView chip = Ui.chip(this, names[i], maxSave == ms);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.setMargins(0, 0, Ui.dp(this, 8), 0);
                chip.setLayoutParams(lp);
                chip.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) { maxSave = ms; setMode(1); }
                });
                row.addView(chip);
            }
            controls.addView(row);
            TextView note = Ui.text(this, VideoCompressor.describe(maxSave), 11, Ui.DIM, false);
            note.setPadding(0, Ui.dp(this, 10), 0, 0);
            controls.addView(note);
            applyButton.setText("Save compressed copy");
        }
    }

    private void updateRangeLabel() {
        if (rangeLabel == null) return;
        boolean whole = startMs <= 0 && endMs >= (int) durationMs;
        rangeLabel.setText((whole ? "Whole video · " : "Trimmed · ") + time(startMs) + " to " + time(endMs));
    }

    /** Decodes a small strip of frames for the timeline. Downsampled hard: 10 frames, 120x96 each. */
    private void loadFrames() {
        if (framesLoading) return;
        framesLoading = true;
        final int count = 10;
        new Thread(new Runnable() {
            public void run() {
                MediaMetadataRetriever r = new MediaMetadataRetriever();
                final Bitmap[] out = new Bitmap[count];
                try {
                    r.setDataSource(VideoEditorActivity.this, uri);
                    for (int i = 0; i < count; i++) {
                        long t = (long) (durationMs * (i + 0.5) / count) * 1000L;
                        Bitmap b = null;
                        if (android.os.Build.VERSION.SDK_INT >= 27) {
                            try { b = r.getScaledFrameAtTime(t, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 120, 96); }
                            catch (Throwable ignored) { }
                        }
                        if (b == null) {
                            try {
                                Bitmap full = r.getFrameAtTime(t, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                                if (full != null) {
                                    b = Bitmap.createScaledBitmap(full, 120, 96, true);
                                    if (b != full) full.recycle();
                                }
                            } catch (Throwable ignored) { }
                        }
                        out[i] = b;
                    }
                } catch (Throwable ignored) {
                } finally {
                    try { r.release(); } catch (Throwable ignored) { }
                }
                runOnUiThread(new Runnable() {
                    public void run() {
                        framesLoading = false;
                        if (isFinishing() || isDestroyed()) {
                            for (Bitmap b : out) if (b != null) b.recycle();
                            return;
                        }
                        frames = out;
                        if (strip != null) strip.setFrames(frames);
                    }
                });
            }
        }).start();
    }

    /** Moves the playhead and the position readout while the video plays. */
    private void tickPlayhead() {
        if (posLabel == null) return;
        posLabel.postDelayed(new Runnable() {
            public void run() {
                if (isFinishing() || isDestroyed()) return;
                int p = 0;
                try { p = video.getCurrentPosition(); } catch (Throwable ignored) { }
                if (strip != null) strip.setPlayhead(p);
                posLabel.setText(time(p) + " / " + time((int) durationMs));
                if (video.isPlaying()) posLabel.postDelayed(this, 250);
            }
        }, 250);
    }

    @Override
    protected void onDestroy() {
        if (strip != null) strip.release();
        for (Bitmap b : frames) if (b != null && !b.isRecycled()) b.recycle();
        frames = new Bitmap[0];
        super.onDestroy();
    }

    private String time(int ms) {
        int total = ms / 1000;
        int h = total / 3600, m = (total % 3600) / 60, sec = total % 60;
        if (h > 0) return h + ":" + String.format("%02d:%02d", m, sec);
        return m + ":" + String.format("%02d", sec);
    }

    private void showProgress(String title) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 20), Ui.dp(this, 18), Ui.dp(this, 20), Ui.dp(this, 10));
        dialogLabel = Ui.text(this, title, 13, Ui.TEXT, true);
        box.addView(dialogLabel);
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 6));
        plp.setMargins(0, Ui.dp(this, 14), 0, Ui.dp(this, 8));
        box.addView(bar, plp);
        TextView cancel = Ui.chip(this, "Cancel", false);
        cancel.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { cancelFlag = true; if (dialogLabel != null) dialogLabel.setText("Stopping…"); }
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.setMargins(0, Ui.dp(this, 10), 0, 0);
        box.addView(cancel, clp);
        dialog = new AlertDialog.Builder(this).setView(box).setCancelable(false).create();
        dialog.show();
    }

    private void closeProgress() {
        runOnUiThread(new Runnable() {
            public void run() {
                if (dialog != null) { dialog.dismiss(); dialog = null; }
            }
        });
    }

    private void apply() {
        if (busy) return;
        if (mode == 0 && endMs - startMs < 300) {
            Ui.toast(this, "Select at least half a second");
            return;
        }
        busy = true;
        cancelFlag = false;
        final boolean trimOnly = mode == 0;
        showProgress(trimOnly ? "Trimming" : "Compressing");
        new Thread(new Runnable() {
            public void run() {
                File cache = new File(getCacheDir(), "ve_" + System.currentTimeMillis() + ".mp4");
                try {
                    if (trimOnly) {
                        VideoTools.mux(VideoEditorActivity.this, uri, cache, startMs * 1000L, endMs * 1000L);
                        if (cancelFlag) throw new VideoCompressor.Cancelled();
                    } else {
                        VideoCompressor.Result r = VideoCompressor.compress(VideoEditorActivity.this, uri, maxSave,
                                new VideoCompressor.Callback() {
                                    public boolean isCancelled() { return cancelFlag; }
                                    public void onProgress(int pct, String stage) {
                                        final int p = pct;
                                        runOnUiThread(new Runnable() {
                                            public void run() {
                                                if (bar != null) bar.setProgress(p);
                                                if (dialogLabel != null) dialogLabel.setText("Encoding · " + p + "%");
                                            }
                                        });
                                    }
                                });
                        cache = r.file;
                    }
                    String name = "Memoria_" + (trimOnly ? "trim_" : "compressed_") + Save.stamp() + ".mp4";
                    // Stream the file across; reading a whole video into a byte[] is what kills the heap.
                    Uri saved = Save.file(VideoEditorActivity.this, cache, name);
                    try { cache.delete(); } catch (Throwable ignored) { }
                    closeProgress();
                    busy = false;
                    final boolean ok = saved != null;
                    final long before = VideoTools.sizeOf(VideoEditorActivity.this, uri), after = saved != null ? VideoTools.sizeOf(VideoEditorActivity.this, saved) : 0;
                    final String where = saved == null ? null : saved.toString();
                    runOnUiThread(new Runnable() {
                        public void run() {
                            if (!ok) {
                                Ui.toast(VideoEditorActivity.this, "Could not save");
                                return;
                            }
                            String line;
                            if (before > 0 && after > 0 && after < before) {
                                int pct = (int) Math.round((before - after) * 100.0 / before);
                                line = "Saved \u00B7 " + Ui.size(before) + " \u2192 " + Ui.size(after) + " (" + pct + "% smaller)";
                            } else {
                                line = "Saved to Movies/Memoria";
                            }
                            MediaRepo.NEEDS_RELOAD = true;
                            SavedBar.show(VideoEditorActivity.this, line, where);
                        }
                    });
                } catch (VideoCompressor.Cancelled ce) {
                    try { cache.delete(); } catch (Throwable ignored) { }
                    closeProgress();
                    busy = false;
                } catch (Throwable t) {
                    try { cache.delete(); } catch (Throwable ignored) { }
                    closeProgress();
                    busy = false;
                    runOnUiThread(new Runnable() {
                        public void run() { Ui.toast(VideoEditorActivity.this, "Could not process this video"); }
                    });
                }
            }
        }).start();
    }
}
