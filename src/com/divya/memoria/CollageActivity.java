package com.divya.memoria;

import android.app.Activity;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

public class CollageActivity extends BaseActivity {

    public static List<MediaItem> ITEMS = new ArrayList<MediaItem>();

    private final Handler ui = new Handler(Looper.getMainLooper());
    private CollageView preview;
    private int layout = CollageView.LAYOUT_GRID;
    private int bg = CollageView.BG_SURFACE;
    /** remembered across collages, so Fit stays on until he asks for Fill. */
    private boolean fit = true;
    /** width/height of each photo as loaded, so the Fit hint measures his photos, not an assumption. */
    private float[] aspects;
    /** the bitmaps actually loaded, so adjust can open one of them */
    private final List<Bitmap> loaded = new ArrayList<Bitmap>();
    private FrameLayout rootFrame;
    private View adjustOverlay;
    private int ratioW = 1, ratioH = 1;
    private TextView saveBtn;
    private boolean saving = false;
    private boolean ready = false;

    @Override
    protected void onCreate(Bundle b) {
        Ui.BLUR = Prefs.blur(this);
        Ui.apply(Prefs.theme(this), Prefs.dark(this));
        setTheme(Prefs.dark(this) ? R.style.Theme_Memoria_Dark : R.style.Theme_Memoria_Light);
        super.onCreate(b);
        if (ITEMS == null || ITEMS.isEmpty()) { Ui.toast(this, "Pick photos to start a collage"); finish(); return; }
        fit = Prefs.collageFit(this);
        build();
        loadBitmaps();
    }

    private void build() {
        rootFrame = new FrameLayout(this);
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
        titles.setPadding(Ui.dp(this, 10), 0, 0, 0);
        titles.addView(Ui.heading(this, "Collage"));
        titles.addView(Ui.text(this, Ui.count(ITEMS.size(), "photo", "photos"), 12, Ui.DIM, false));
        head.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(head);

        preview = new CollageView(this);
        preview.setFit(fit);
        preview.setOnCellTap(new CollageView.CellTap() {
            public void onCellTap(int index) { openAdjust(index); }
        });
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.setMargins(Ui.dp(this, 20), Ui.dp(this, 10), Ui.dp(this, 20), Ui.dp(this, 6));
        preview.setLayoutParams(plp);
        root.addView(preview);

        root.addView(templateStrip());
        root.addView(chipSection("Canvas", new String[]{"1:1", "4:5", "9:16"}, new int[]{0, 1, 2}, 1, 0));
        root.addView(chipSection("Background", new String[]{"Glass", "White", "Black", "Gradient"}, new int[]{CollageView.BG_SURFACE, CollageView.BG_WHITE, CollageView.BG_BLACK, CollageView.BG_GRADIENT}, 2, 0));
        root.addView(chipSection("Photos", new String[]{"Fit", "Fill"}, new int[]{0, 1}, 3, fit ? 0 : 1));
        // the control says what it will do to his photos, in words, right under itself
        TextView fitNote = Ui.text(this, "Fit keeps the whole photo and shows the background around it. Fill covers the cell and trims the edges.", 11, Ui.DIM, false);
        fitNote.setPadding(Ui.dp(this, 20), Ui.dp(this, 6), Ui.dp(this, 20), 0);
        root.addView(fitNote);

        LinearLayout sliders = new LinearLayout(this);
        sliders.setOrientation(LinearLayout.VERTICAL);
        sliders.setPadding(Ui.dp(this, 20), Ui.dp(this, 6), Ui.dp(this, 20), 0);
        sliders.addView(slider("Spacing", 0, 40, 6, new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean u) { preview.setSpacing(p); }
            public void onStartTrackingTouch(SeekBar s) { }
            public void onStopTrackingTouch(SeekBar s) { }
        }));
        sliders.addView(slider("Corner radius", 0, 60, 12, new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean u) { preview.setRadius(p); }
            public void onStartTrackingTouch(SeekBar s) { }
            public void onStopTrackingTouch(SeekBar s) { }
        }));
        root.addView(sliders);

        rootFrame.addView(sc, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        saveBtn = Ui.pillButton(this, "Preparing\u2026", true);
        saveBtn.setEnabled(false);
        saveBtn.setAlpha(0.6f);
        saveBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { save(); }
        });
        FrameLayout.LayoutParams alp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.gravity = Gravity.BOTTOM;
        alp.setMargins(Ui.dp(this, 20), 0, Ui.dp(this, 20), Ui.dp(this, 22));
        rootFrame.addView(saveBtn, alp);

        setContentView(rootFrame);
        applyTemplateUsability(Math.min(9, ITEMS.size()));
        styleTemplates();
        updateTemplateNote();
    }

    /** Eight arrangements as shapes, not words: you pick the one that looks like what you want. */
    private View templateStrip() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 20), Ui.dp(this, 12), 0, 0);
        box.addView(Ui.micro(this, "Template"));

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setPadding(0, Ui.dp(this, 8), Ui.dp(this, 20), 0);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        templateRow = row;
        for (int i = 0; i < CollageView.TEMPLATE_NAMES.length; i++) {
            final int t = i;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER_HORIZONTAL);
            TemplateThumb thumb = new TemplateThumb(this, i);
            item.addView(thumb, new LinearLayout.LayoutParams(Ui.dp(this, 62), Ui.dp(this, 62)));
            TextView label = Ui.text(this, CollageView.TEMPLATE_NAMES[i], 9.5f, Ui.DIM, false);
            label.setGravity(Gravity.CENTER);
            label.setMaxLines(2);
            label.setMinLines(2);   // every item reserves two lines, so one long name cannot shift the strip
            label.setPadding(0, Ui.dp(this, 4), 0, 0);
            item.addView(label, new LinearLayout.LayoutParams(Ui.dp(this, 74),
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            item.setTag(new Object[]{thumb, label});
            item.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    layout = t;
                    preview.setTemplate(t);
                    styleTemplates();
                    updateTemplateNote();
                    updateHint();
                    noticeIfTrimmed();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    Ui.dp(this, 74), ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, Ui.dp(this, 10), 0);
            row.addView(item, lp);
        }
        hs.addView(row);
        box.addView(hs);

        templateNote = Ui.text(this, "", 11, Ui.DIM, false);
        templateNote.setPadding(0, Ui.dp(this, 8), Ui.dp(this, 20), 0);
        box.addView(templateNote);

        // one line, one suggestion, tappable. It only appears when Fit is leaving a cell mostly empty.
        fitHint = Ui.text(this, "", 12, Ui.ACCENT, true);
        // a tap target, not just a line of text: 12 sp plus 10 dp above and below
        fitHint.setPadding(0, Ui.dp(this, 10), Ui.dp(this, 20), Ui.dp(this, 10));
        fitHint.setVisibility(View.GONE);
        fitHint.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (hintTemplate < 0) return;
                layout = hintTemplate;
                preview.setTemplate(hintTemplate);
                styleTemplates();
                updateTemplateNote();
                updateHint();
                noticeIfTrimmed();
            }
        });
        box.addView(fitHint);
        return box;
    }

    private LinearLayout templateRow;
    private TextView templateNote;
    private TextView fitHint;
    private int hintTemplate = -1;

    /** Only the chosen arrangement carries the accent, so the strip has one answer, not eight. */
    private void styleTemplates() {
        if (templateRow == null) return;
        for (int i = 0; i < templateRow.getChildCount(); i++) {
            View item = templateRow.getChildAt(i);
            Object[] tag = (Object[]) item.getTag();
            TemplateThumb thumb = (TemplateThumb) tag[0];
            TextView label = (TextView) tag[1];
            boolean on = i == layout;
            thumb.setOn(on);
            label.setTextColor(on ? Ui.ACCENT : Ui.DIM);
            label.setTypeface(null, on ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        }
    }

    /** Says plainly when the chosen shape cannot hold every photo, instead of dropping them quietly. */
    private void updateTemplateNote() {
        if (templateNote == null) return;
        int cells = CollageView.cellCount(layout);
        int have = Math.min(9, ITEMS.size());
        if (cells == 0) {
            templateNote.setText("Holds " + Ui.count(have, "photo", "photos"));
        } else if (have > cells) {
            templateNote.setText("Holds " + cells + " photos \u00B7 the first " + cells + " of " + have + " are used");
        } else {
            templateNote.setText("Holds up to " + cells + " photos");
        }
    }

    /**
     * A drawn arrangement is only offered when it holds exactly the photos he has. Two of its five
     * cells would leave an empty hole, and a shape that leaves a hole is not a choice worth making.
     */
    private void applyTemplateUsability(int n) {
        if (templateRow == null || n < 1) return;
        boolean currentOk = true;
        for (int i = 0; i < templateRow.getChildCount(); i++) {
            View item = templateRow.getChildAt(i);
            Object[] tag = (Object[]) item.getTag();
            TextView label = (TextView) tag[1];
            int cells = CollageView.cellCount(i);
            boolean ok = cells == 0 || cells == n;
            item.setEnabled(ok);
            item.setClickable(ok);
            item.setAlpha(ok ? 1f : 0.38f);
            label.setText(ok ? CollageView.TEMPLATE_NAMES[i]
                    : CollageView.TEMPLATE_NAMES[i] + "\nneeds " + cells);
            if (i == layout && !ok) currentOk = false;
        }
        if (!currentOk) {
            layout = CollageView.LAYOUT_GRID;      // the one shape that always holds what he brought
            preview.setTemplate(layout);
            styleTemplates();
            updateTemplateNote();
        }
    }

    /**
     * One cell, full screen: pinch to zoom, drag to place, the cell's edges as the crop window,
     * Reset for the whole photo, Done to keep it. It covers the page, so no gesture here can
     * fight the page scroll.
     */
    private void openAdjust(int index) {
        if (adjustOverlay != null || index < 0 || index >= loaded.size()) return;
        final Bitmap b = loaded.get(index);
        if (b == null) return;
        final int cell = index;

        FrameLayout overlay = new FrameLayout(this);
        overlay.setBackgroundColor(0xF507070B);
        overlay.setClickable(true);                 // nothing behind it takes a touch

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.dp(this, 20), Ui.dp(this, 14), Ui.dp(this, 20), Ui.dp(this, 16));

        TextView title = Ui.heading(this, "Adjust photo " + (index + 1) + " of " + loaded.size());
        col.addView(title);
        TextView sub = Ui.text(this, "Pinch to zoom, drag to place. The outline is what the cell keeps.", 12, Ui.DIM, false);
        sub.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 10));
        col.addView(sub);

        final CellAdjustView view = new CellAdjustView(this, b, preview.cellAspect(index));
        float[] shown = preview.shownFrame(index);
        if (shown != null) view.setFraming(shown);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        col.addView(view, vlp);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setPadding(0, Ui.dp(this, 12), 0, 0);
        TextView reset = Ui.pillButton(this, "Reset", false);
        reset.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { view.resetToWhole(); }
        });
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        rlp.setMargins(0, 0, Ui.dp(this, 10), 0);
        buttons.addView(reset, rlp);
        TextView done = Ui.pillButton(this, "Done", true);
        done.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                boolean whole = view.isWhole();
                float[] kept = view.visibleRect();
                preview.setFraming(cell, whole, kept);
                MemoriaLog.log("collage", "adjust kept: cell " + cell + (whole ? " whole photo" : " crop"));
                closeAdjust();
            }
        });
        buttons.addView(done, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        col.addView(buttons);

        overlay.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        rootFrame.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        adjustOverlay = overlay;
        MemoriaLog.log("collage", "adjust open: photo " + (index + 1) + " of " + loaded.size()
                + ", cell " + index + " " + Math.round(preview.cellAspect(index) * 100) / 100f);
    }

    /** Says one line when a shape change has thrown away most of a framing, rather than slivering it quietly. */
    private void noticeIfTrimmed() {
        if (preview == null) return;
        int lost = preview.rebaseNow();
        if (lost > 0) {
            Ui.toast(this, Ui.count(lost, "photo", "photos")
                    + " kept only part of the framing when the shape changed. Tap a cell to adjust it.");
        }
    }

    private void closeAdjust() {
        if (adjustOverlay == null) return;
        MemoriaLog.log("collage", "adjust close");
        rootFrame.removeView(adjustOverlay);
        adjustOverlay = null;
    }

    @Override
    public void onBackPressed() {
        if (adjustOverlay != null) { closeAdjust(); return; }
        super.onBackPressed();
    }

    /**
     * Says one thing, once: when Fit leaves the emptiest cell under 60% of itself, name the one
     * other arrangement that fits these photos better and let a tap switch to it. Every number
     * here comes from CollageView's own cell geometry over the photos actually loaded, at the
     * canvas he has chosen - nothing is assumed about portrait or landscape.
     */
    private void updateHint() {
        if (fitHint == null) return;
        hintTemplate = -1;
        if (!fit || aspects == null || aspects.length < 2) { fitHint.setVisibility(View.GONE); return; }
        int n = aspects.length;
        if (CollageView.cellCountAt(layout, n) < n) { fitHint.setVisibility(View.GONE); return; }   // it drops photos; the note above already says so
        float w = 1080f, h = w * ratioH / (float) ratioW;
        float spacing = 6f * getResources().getDisplayMetrics().density * (w / 1080f);
        float now = CollageView.worstShare(layout, n, aspects, w, h, spacing);
        if (now >= 0.60f) { fitHint.setVisibility(View.GONE); return; }
        int better = CollageView.betterTemplate(layout, n, aspects, w, h, spacing);
        if (better < 0) { fitHint.setVisibility(View.GONE); return; }
        float then = CollageView.worstShare(better, n, aspects, w, h, spacing);
        hintTemplate = better;
        fitHint.setText(CollageView.TEMPLATE_NAMES[better] + " fits these "
                + Ui.count(n, "photo", "photos") + " better: " + Math.round(then * 100)
                + "% of each cell instead of " + Math.round(now * 100) + "%. Tap to switch.");
        fitHint.setVisibility(View.VISIBLE);
    }

    /** One arrangement, drawn as the cells it will make. */
    private class TemplateThumb extends android.view.View {
        private final int template;
        private boolean on;
        private final android.graphics.Paint fill = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Paint rim = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.RectF r = new android.graphics.RectF();

        TemplateThumb(android.content.Context c, int template) {
            super(c);
            this.template = template;
            rim.setStyle(android.graphics.Paint.Style.STROKE);
            rim.setStrokeWidth(Ui.dp(c, 2));
            fill.setColor(Ui.dark ? 0xAAFFFFFF : 0x55000000);   // the cells must read at 62 dp
        }

        void setOn(boolean v) {
            on = v;
            invalidate();
        }

        @Override
        protected void onDraw(android.graphics.Canvas cv) {
            int w = getWidth(), h = getHeight();
            float pad = Ui.dp(getContext(), 6);
            float rad = Ui.dp(getContext(), 6);
            cv.drawRoundRect(new android.graphics.RectF(0, 0, w, h), rad, rad,
                    on ? accentBg() : neutralBg());
            float gap = Ui.dp(getContext(), 2.6f);
            float[][] cells = cellsFor(template);
            float innerW = w - pad * 2, innerH = h - pad * 2;
            for (float[] c : cells) {
                r.set(pad + c[0] * innerW, pad + c[1] * innerH, pad + c[2] * innerW - gap, pad + c[3] * innerH - gap);
                cv.drawRoundRect(r, gap, gap, fill);
            }
            if (on) cv.drawRoundRect(new android.graphics.RectF(0, 0, w, h), rad, rad, accentRim());
        }

        private android.graphics.Paint accentBg() {
            android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            p.setColor((0x2E << 24) | (Ui.ACCENT & 0x00FFFFFF));
            return p;
        }

        private android.graphics.Paint neutralBg() {
            android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            p.setColor(Ui.SURFACE2);
            return p;
        }

        private android.graphics.Paint accentRim() {
            android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            p.setStyle(android.graphics.Paint.Style.STROKE);
            p.setStrokeWidth(Ui.dp(getContext(), 1.5f));
            p.setColor(Ui.ACCENT);
            return p;
        }

        /** The same shapes the collage will use, and a fair sample for the four adaptive layouts. */
        private float[][] cellsFor(int t) {
            switch (t) {
                case CollageView.LAYOUT_GRID:
                    return new float[][]{{0, 0, .5f, .5f}, {.5f, 0, 1, .5f}, {0, .5f, .5f, 1}, {.5f, .5f, 1, 1}};
                case CollageView.LAYOUT_SPLIT_V:
                    return new float[][]{{0, 0, .5f, 1}, {.5f, 0, 1, 1}};
                case CollageView.LAYOUT_SPLIT_H:
                    return new float[][]{{0, 0, 1, .5f}, {0, .5f, 1, 1}};
                case CollageView.LAYOUT_STRIP:
                    return new float[][]{{0, 0, 1f / 3f, 1}, {1f / 3f, 0, 2f / 3f, 1}, {2f / 3f, 0, 1, 1}};
                case CollageView.TEMPLATE_BIG_LEFT:
                    return new float[][]{{0, 0, .62f, 1}, {.62f, 0, 1, .5f}, {.62f, .5f, 1, 1}};
                case CollageView.TEMPLATE_WIDE_TOP:
                    return new float[][]{{0, 0, 1, .55f}, {0, .55f, .34f, 1}, {.34f, .55f, .67f, 1}, {.67f, .55f, 1, 1}};
                case CollageView.TEMPLATE_TWO_OVER_ONE:
                    return new float[][]{{0, 0, .5f, .55f}, {.5f, 0, 1, .55f}, {0, .55f, 1, 1}};
                default:
                    return new float[][]{{0, 0, .5f, .5f}, {.5f, 0, 1, .5f}, {0, .5f, .34f, 1}, {.34f, .5f, .67f, 1}, {.67f, .5f, 1, 1}};
            }
        }
    }

    private View chipSection(String label, final String[] names, final int[] values, final int kind, int selected) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 20), Ui.dp(this, 10), Ui.dp(this, 20), 0);
        box.addView(Ui.micro(this, label));
        final LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, Ui.dp(this, 8), 0, 0);
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            TextView chip = Ui.chip(this, names[i], i == selected);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, Ui.dp(this, 8), 0);
            chip.setLayoutParams(lp);
            chip.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    for (int j = 0; j < row.getChildCount(); j++) {
                        TextView t = (TextView) row.getChildAt(j);
                        t.setBackground(j == idx ? Ui.pill(CollageActivity.this) : Ui.pillGhost(CollageActivity.this));
                        t.setTextColor(j == idx ? 0xFFFFFFFF : Ui.DIM);
                    }
                    if (kind == 0) preview.setLayout(values[idx]);
                    else if (kind == 3) {
                        fit = idx == 0;
                        preview.setFit(fit);
                        Prefs.setCollageFit(CollageActivity.this, fit);   // remembered for the next collage too
                    }
                    else if (kind == 1) {
                        if (idx == 0) { ratioW = 1; ratioH = 1; }
                        else if (idx == 1) { ratioW = 4; ratioH = 5; }
                        else { ratioW = 9; ratioH = 16; }
                        preview.setRatio(ratioW, ratioH);
                        noticeIfTrimmed();
                    } else preview.setBackground(values[idx]);
                    if (kind == 1 || kind == 3) updateHint();
                }
            });
            row.addView(chip);
        }
        box.addView(row);
        return box;
    }

    private View slider(String label, int min, int max, int value, SeekBar.OnSeekBarChangeListener l) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, Ui.dp(this, 10), 0, 0);
        // the number is on the row, the same way the editor shows "+18" beside its slider
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(Ui.text(this, label, 13, Ui.TEXT, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final TextView valueView = Ui.text(this, String.valueOf(value), 13, Ui.ACCENT, true);
        head.addView(valueView);
        box.addView(head);
        final SeekBar sb = new SeekBar(this);
        try {
            sb.setProgressTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
            sb.setThumbTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT_2));
        } catch (Throwable ignored) { }
        sb.setMax(max - min);
        sb.setProgress(value - min);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar bar, int p, boolean fromUser) {
                valueView.setText(String.valueOf(p + min));
                l.onProgressChanged(bar, p, fromUser);
            }
            public void onStartTrackingTouch(SeekBar bar) { l.onStartTrackingTouch(bar); }
            public void onStopTrackingTouch(SeekBar bar) { l.onStopTrackingTouch(bar); }
        });
        box.addView(sb);
        return box;
    }

    private void loadBitmaps() {
        new Thread(new Runnable() {
            public void run() {
                final List<Bitmap> bmps = new ArrayList<Bitmap>();
                int limit = Math.min(9, ITEMS.size());
                for (int i = 0; i < limit; i++) {
                    Bitmap b = Img.load(CollageActivity.this, ITEMS.get(i).uri, 900);
                    if (b != null) bmps.add(b);
                }
                ui.post(new Runnable() {
                    public void run() {
                        loaded.clear();
                        loaded.addAll(bmps);
                        preview.setBitmaps(bmps);
                        preview.setRatio(ratioW, ratioH);
                        aspects = new float[bmps.size()];
                        for (int i = 0; i < bmps.size(); i++) {
                            aspects[i] = bmps.get(i).getWidth() / (float) bmps.get(i).getHeight();
                        }
                        updateHint();
                        // an empty collage is not a collage: saving waits for the photos
                        ready = !bmps.isEmpty();
                        if (saveBtn != null) {
                            saveBtn.setText(ready ? "Save copy" : "No photos could be read");
                            saveBtn.setEnabled(ready);
                            saveBtn.setAlpha(ready ? 1f : 0.6f);
                        }
                    }
                });
            }
        }).start();
    }

    private void save() {
        if (!ready || saving) return;
        saving = true;
        saveBtn.setText("Saving\u2026");
        saveBtn.setEnabled(false);
        saveBtn.setAlpha(0.6f);
        // rendering 1080 px and writing the file both belong off the UI thread: on this phone the
        // encode alone is long enough to freeze the screen
        new Thread(new Runnable() {
            public void run() {
                String err = null;
                android.net.Uri saved = null;
                try {
                    Bitmap out = preview.render(1080);
                    saved = out == null ? null : Save.bitmap(CollageActivity.this, out,
                            "Memoria_collage_" + Save.stamp() + ".jpg");
                    if (saved == null) {
                        err = "Could not save. Check storage space.";
                    }
                } catch (OutOfMemoryError e) {
                    err = "Not enough memory for a collage this size";
                } catch (Throwable t) {
                    err = "Could not create the collage";
                }
                final String msg = err;
                final String where = saved == null ? null : saved.toString();
                ui.post(new Runnable() {
                    public void run() {
                        saving = false;
                        saveBtn.setText("Save another copy");
                        saveBtn.setEnabled(true);
                        saveBtn.setAlpha(1f);
                        if (msg != null) {
                            Ui.toast(CollageActivity.this, msg);
                            return;
                        }
                        MediaRepo.NEEDS_RELOAD = true;
                        SavedBar.show(CollageActivity.this, "Saved collage", where);
                    }
                });
            }
        }).start();
    }

    @Override
    protected void onDestroy() {
        ITEMS = new ArrayList<MediaItem>();  // a collage draft does not outlive the screen
        super.onDestroy();
    }
}
