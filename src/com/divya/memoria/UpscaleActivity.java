package com.divya.memoria;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Upscale: a bigger copy of a photo, made by resampling and sharpening. The screen says what that
 * means, shows the real result behind a drag handle, and never pretends new detail appeared.
 */
public class UpscaleActivity extends BaseActivity {

    public static List<MediaItem> ITEMS = null;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private MediaItem item;
    private BeforeAfterView compare;
    private LinearLayout multRow, targetRow;
    private TextView note, dims;
    private int srcW, srcH;
    private float mult = 2f;
    private int targetLongSide = 0;    // 0 = multiplier mode
    private int token;
    private boolean busy;
    private boolean again;

    @Override
    protected void onCreate(Bundle b) {
        Ui.BLUR = Prefs.blur(this);
        Ui.apply(Prefs.theme(this), Prefs.dark(this));
        setTheme(Prefs.dark(this) ? R.style.Theme_Memoria_Dark : R.style.Theme_Memoria_Light);
        super.onCreate(b);
        if (ITEMS == null || ITEMS.isEmpty()) {
            String uri = getIntent().getStringExtra("uri");
            if (uri == null) { Ui.toast(this, "No photo to enlarge"); finish(); return; }
            MediaItem m = new MediaItem();
            m.uri = Uri.parse(uri);
            m.name = "This photo";
            ITEMS = new ArrayList<MediaItem>();
            ITEMS.add(m);
        }
        item = ITEMS.get(0);
        build();
        measure();
    }

    private void build() {
        FrameLayout rootFrame = new FrameLayout(this);
        rootFrame.setBackground(Ui.background(this));

        ScrollView sc = new ScrollView(this);
        sc.setVerticalScrollBarEnabled(false);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 120));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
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
        titles.addView(Ui.heading(this, "Upscale"));
        dims = Ui.text(this, "Reading the photo…", 13, Ui.DIM, false);
        titles.addView(dims);
        head.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(head);

        compare = new BeforeAfterView(this);
        // nothing here is compressed: the right side is the upscaled copy
        compare.setLabels("Original", "Upscaled");
        compare.setBackground(Ui.round(Ui.SURFACE2, 18, this));
        compare.setClipToOutline(true);
        LinearLayout.LayoutParams cmpLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 280));
        cmpLp.setMargins(Ui.dp(this, 20), Ui.dp(this, 10), Ui.dp(this, 20), 0);
        root.addView(compare, cmpLp);

        multRow = new LinearLayout(this);
        multRow.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(group("Multiply", multRow));

        targetRow = new LinearLayout(this);
        targetRow.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(group("Or a target size", targetRow));

        note = Ui.text(this, "", 12, Ui.DIM, false);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.setMargins(Ui.dp(this, 24), Ui.dp(this, 14), Ui.dp(this, 24), 0);
        note.setLayoutParams(nlp);
        note.setLineSpacing(Ui.dp(this, 2), 1f);
        root.addView(note);

        TextView hint = Ui.text(this,
                "Bigger and sharper is not the same as more detail. This spreads the pixels you already "
                        + "have over a larger frame and tidies the edges. Nothing is invented and nothing leaves the phone.",
                11, Ui.DIM, false);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.setMargins(Ui.dp(this, 24), Ui.dp(this, 10), Ui.dp(this, 24), 0);
        hint.setLayoutParams(hlp);
        hint.setLineSpacing(Ui.dp(this, 2), 1f);
        root.addView(hint);

        sc.addView(root);
        rootFrame.addView(sc, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        saveBtn = Ui.pillButton(this, "Save a bigger copy", true);
        saveBtn.setTextSize(14);
        saveBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { save(); }
        });
        FrameLayout.LayoutParams alp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.gravity = Gravity.BOTTOM;
        alp.setMargins(Ui.dp(this, 20), 0, Ui.dp(this, 20), Ui.dp(this, 22));
        rootFrame.addView(saveBtn, alp);

        // the confirmation is something he can act on: the saved file opens from here
        resultBar = new LinearLayout(this);
        resultBar.setOrientation(LinearLayout.HORIZONTAL);
        resultBar.setGravity(Gravity.CENTER_VERTICAL);
        resultBar.setBackground(Ui.round(Ui.SURFACE_SOLID, 24, this));
        resultBar.setPadding(Ui.dp(this, 18), Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 10));
        resultBar.setVisibility(View.GONE);
        resultText = Ui.text(this, "", 13, Ui.TEXT, true);
        resultBar.addView(resultText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView openBtn = Ui.pillButton(this, "Open", false);
        openBtn.setTextSize(13);
        openBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (savedUri == null) return;
                Intent i = new Intent(UpscaleActivity.this, ViewerActivity.class);
                i.putExtra("uri", savedUri);
                startActivity(i);
            }
        });
        LinearLayout.LayoutParams obp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        obp.setMargins(Ui.dp(this, 10), 0, 0, 0);
        resultBar.addView(openBtn, obp);
        rootFrame.addView(resultBar, alp);

        // the same two gestures as Compress: tap for the photo alone, hold for both sides
        compare.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { openOriginalInViewer(); }
        });
        compare.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View v) { return openFullCompare(); }
        });

        setContentView(rootFrame);
        buildChips();
    }

    private View group(String label, LinearLayout row) {
        LinearLayout block = new LinearLayout(this);
        block.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(Ui.dp(this, 20), Ui.dp(this, 14), Ui.dp(this, 20), 0);
        block.setLayoutParams(lp);
        TextView t = Ui.text(this, label, 10, Ui.DIM, true);
        t.setPadding(Ui.dp(this, 4), 0, 0, Ui.dp(this, 5));
        block.addView(t);
        block.addView(row);
        return block;
    }

    private void buildChips() {
        multRow.removeAllViews();
        final float[] mults = {2f, 3f, 4f};
        String[] names = {"2x", "3x", "4x"};
        for (int i = 0; i < mults.length; i++) {
            final float mv = mults[i];
            boolean tooBig = srcW > 0 && Upscaler.tooBigForPhone(srcW, srcH, mv, 0);
            boolean active = !tooBig && targetLongSide == 0 && Math.abs(mult - mv) < 0.01f;
            String label = tooBig ? "too large" : (srcW > 0 ? dimsFor(srcW, srcH, mv, 0) : "");
            View box = tileView(names[i], label, active, new View.OnClickListener() {
                public void onClick(View v) {
                    if (Upscaler.tooBigForPhone(srcW, srcH, mv, 0)) {
                        Ui.toast(UpscaleActivity.this, "That size is too large for this phone");
                        return;
                    }
                    mult = mv;
                    targetLongSide = 0;
                    buildChips();
                    preview();
                }
            });
            if (tooBig) box.setAlpha(0.42f);
            multRow.addView(box);
        }

        targetRow.removeAllViews();
        final String[] tNames = {"1080p", "2K", "4K"};
        // one truth: a fixed size the phone cannot hold says so and cannot be chosen either
        if (targetLongSide > 0 && srcW > 0 && Upscaler.tooBigForPhone(srcW, srcH, 0, targetLongSide)) {
            targetLongSide = 0;
        }
        for (int i = 0; i < tNames.length; i++) {
            final String tn = tNames[i];
            final int ls = Upscaler.targetLongSide(tn);
            final boolean tooBig = srcW > 0 && Upscaler.tooBigForPhone(srcW, srcH, 0, ls);
            boolean active = !tooBig && targetLongSide == ls;
            View box = tileView(tn, tooBig ? "too large" : (srcW > 0 ? dimsFor(srcW, srcH, 0, ls) : ""), active,
                    new View.OnClickListener() {
                        public void onClick(View v) {
                            if (Upscaler.tooBigForPhone(srcW, srcH, 0, ls)) {
                                Ui.toast(UpscaleActivity.this, "That size is too large for this phone");
                                return;
                            }
                            targetLongSide = ls;
                            buildChips();
                            preview();
                        }
                    });
            if (tooBig) box.setAlpha(0.42f);
            targetRow.addView(box);
        }
    }

    private View tileView(String name, String size, boolean active, View.OnClickListener l) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8));
        box.setBackground(active ? Ui.pill(this) : Ui.pillGhost(this));
        TextView n = Ui.text(this, name, 12, active ? Ui.onAccent() : Ui.TEXT, true);
        n.setGravity(Gravity.CENTER);
        n.setSingleLine(true);
        TextView s = Ui.text(this, size, 9.5f, active ? Ui.alpha(Ui.onAccent(), 0.85f) : Ui.DIM, false);
        s.setGravity(Gravity.CENTER);
        s.setSingleLine(true);
        s.setPadding(0, Ui.dp(this, 3), 0, 0);
        box.addView(n);
        box.addView(s);
        box.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(0, 0, Ui.dp(this, 8), 0);
        box.setLayoutParams(lp);
        return box;
    }

    private String dimsFor(int w, int h, float m, int longSide) {
        int[] wh = Upscaler.sizeFor(w, h, m, longSide);
        return wh[0] + "\u00D7" + wh[1];
    }

    private void measure() {
        new Thread(new Runnable() {
            public void run() {
                int[] wh = Upscaler.bounds(UpscaleActivity.this, item.uri);
                final int w = wh[0];
                final int h = wh[1];
                ui.post(new Runnable() {
                    public void run() {
                        srcW = w;
                        srcH = h;
                        if (w == 0) {
                            dims.setText("This photo could not be read");
                            note.setText("");
                            return;
                        }
                        dims.setText(w + "\u00D7" + h + " now");
                        if (targetLongSide == 0 && Upscaler.tooBigForPhone(w, h, mult, 0)) {
                            targetLongSide = Upscaler.targetLongSide("4K");
                        }
                        buildChips();
                        preview();
                    }
                });
            }
        }).start();
    }

    private void openOriginalInViewer() {
        if (item == null || item.uri == null) return;
        Intent i = new Intent(this, ViewerActivity.class);
        i.putExtra("uri", item.uri.toString());
        startActivity(i);
    }

    private boolean openFullCompare() {
        if (pvBefore == null || pvAfter == null) return false;
        CompareActivity.BEFORE = pvBefore;
        CompareActivity.AFTER = pvAfter;
        CompareActivity.LABEL_A = "Original";
        CompareActivity.LABEL_B = "Upscaled";
        startActivity(new Intent(this, CompareActivity.class));
        return true;
    }

    private int[] outputSize() {
        return Upscaler.sizeFor(srcW, srcH, mult, targetLongSide);
    }

    /** The comparison runs the same steps at a size the screen can hold, then shows both sides. */
    private void preview() {
        if (srcW <= 0) return;
        final int myToken = ++token;
        final int[] out = outputSize();
        MemoriaLog.log("upscale", "target " + out[0] + "x" + out[1] + " from " + srcW + "x" + srcH);
        MemoriaLog.memory("upscale", "before run");
        updateNote(out);
        if (busy) { again = true; return; }
        busy = true;
        new Thread(new Runnable() {
            public void run() {
                int[] wh = outputSize();
                int maxSide = 1500;
                float k = Math.min(1f, maxSide / (float) Math.max(wh[0], wh[1]));
                int pw = Math.max(1, Math.round(wh[0] * k));
                int ph = Math.max(1, Math.round(wh[1] * k));
                Bitmap small = Upscaler.decode(UpscaleActivity.this, item.uri, Upscaler.SOURCE_MAX_PIXELS);
                Bitmap before = null, after = null;
                if (small != null) {
                    before = Bitmap.createScaledBitmap(small, pw, ph, true);
                    Bitmap up = Bitmap.createScaledBitmap(small, pw, ph, true);
                    after = EditorOps.sharpen(up, 28);
                    if (after != up) up.recycle();
                    small.recycle();
                }
                if (after != null) {
                    try {
                        java.io.File f = new java.io.File(getCacheDir(), "upscale_preview.jpg");
                        java.io.FileOutputStream fo = new java.io.FileOutputStream(f);
                        after.compress(Bitmap.CompressFormat.JPEG, 92, fo);
                        fo.close();
                        previewFile = f;
                    } catch (Throwable ignored) { }
                }
                pvBefore = before;
                pvAfter = after;
                final Bitmap fb = before, fa = after;
                ui.post(new Runnable() {
                    public void run() {
                        busy = false;
                        if (myToken != token) return;
                        compare.setBefore(fb);
                        compare.setAfter(fa);
                        if (again) { again = false; preview(); }
                    }
                });
            }
        }).start();
    }

    /** Says plainly when the chosen size is mostly made up of stretched pixels. */
    private void updateNote(int[] out) {
        long srcPx = (long) srcW * srcH;
        long outPx = (long) out[0] * out[1];
        dims.setText(srcW + "\u00D7" + srcH + " now \u2192 " + out[0] + "\u00D7" + out[1]);
        if (srcPx <= 0) { note.setText(""); return; }
        double ratio = outPx / (double) srcPx;
        if (ratio >= 3.0) {
            note.setText("That is " + Math.round(ratio) + " times the pixels this photo actually has. "
                    + "The detail will not increase, only the size.");
        } else if (ratio > 1.05) {
            note.setText("A " + String.format("%.1f", ratio) + " times bigger copy. Edges are sharpened a little, "
                    + "but no new detail is added.");
        } else {
            note.setText("This size is about the same as the photo already is, so there is nothing to gain.");
        }
    }

    /** The button carries the work, so a long upscale is never a dead screen with a toast. */
    private void setBusy(boolean on) {
        if (saveBtn == null) return;
        saveBtn.setText(on ? "Working\u2026" : "Save a bigger copy");
        saveBtn.setEnabled(!on);
        saveBtn.setAlpha(on ? 0.6f : 1f);
    }

    private TextView saveBtn;
    private LinearLayout resultBar;
    private TextView resultText;
    /** The preview-scale upscaled image on disk, so a long press can show both sides large. */
    private java.io.File previewFile;
    private Bitmap pvBefore, pvAfter;
    private String savedUri;

    private void save() {
        if (srcW <= 0) { Ui.toast(this, "No photo to upscale"); return; }
        final int[] out = outputSize();
        Ui.toast(this, "Working on " + out[0] + "\u00D7" + out[1] + "…");
        new Thread(new Runnable() {
            public void run() {
                final Upscaler.Result res = Upscaler.upscale(UpscaleActivity.this, item.uri, out[0], out[1]);
                ui.post(new Runnable() {
                    public void run() {
                        if (res.error != null) { Ui.toast(UpscaleActivity.this, res.error); return; }
                        Uri saved = Save.bytes(UpscaleActivity.this, res.data,
                                "Memoria_big_" + Save.stamp() + ".jpg");
                        if (saved == null) {
                            Ui.toast(UpscaleActivity.this, "Could not save. Check storage space.");
                            return;
                        }
                        MediaRepo.NEEDS_RELOAD = true;
                        savedUri = saved.toString();
                        resultText.setText("Saved " + res.width + "\u00D7" + res.height);
                        // if this phone could not make the size asked for, say so: the header
                        // would otherwise promise one size and the file be another
                        if (res.cappedNote != null) note.setText(res.cappedNote);
                        saveBtn.setVisibility(View.GONE);
                        resultBar.setVisibility(View.VISIBLE);
                        Ui.toast(UpscaleActivity.this, "Saved to Pictures/Memoria");
                    }
                });
            }
        }).start();
    }

    @Override
    protected void onDestroy() {
        ITEMS = null;  // no draft kept after the screen closes
        super.onDestroy();
    }
}
