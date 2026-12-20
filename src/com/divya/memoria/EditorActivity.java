package com.divya.memoria;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * The photo editor. Every adjustment is a value in one EditorOps.State, so each tool is a
 * slider over that state, undo puts a whole earlier state back, and the saved file is the
 * same maths run at full size.
 */
public class EditorActivity extends BaseActivity {

    private static final int PREVIEW_MAX = 1000;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Object renderLock = new Object();

    private Bitmap original, preview;
    private EditorOps.State state = new EditorOps.State();
    private EditorOps.State pendingState;
    private boolean rendering;

    private ImageView canvas;
    private MarkupView markup;
    private CropOverlayView crop;
    private PerspectiveView persp;
    private int cropAspect = 0;
    private Runnable sheetDismiss = new Runnable() { public void run() { } };
    private boolean cropSession;
    private final java.util.Map<String, Integer> scrollMemo = new java.util.HashMap<String, Integer>();
    private TextOverlayView textOverlay;
    private FrameLayout imageArea;
    private ProgressBar spinner;
    private LinearLayout detail, chipRowBox;
    private TextView[] tabViews = new TextView[4];

    private ScaleGestureDetector zoomDetector;
    private float zoom = 1f, panX = 0f, panY = 0f, lastX = 0f, lastY = 0f;
    private boolean pinching;

    private String uriString;
    private String activeKey;
    private int activeTab = EditorTools.TAB_ADJUST;

    private String textValue = "";
    private int textColor = 0xFFFFFFFF;
    private float textSizeFrac = 0.085f;
    private float textRotation = 0f;

    private static class Snapshot {
        EditorOps.State st;
        List<MarkupView.Stroke> strokes;
        String text;
        int textColor;
        float textSize, textRot, tcx, tcy;
        boolean textOn;
    }

    private final ArrayDeque<Snapshot> undoStack = new ArrayDeque<Snapshot>();
    private final ArrayDeque<Snapshot> redoStack = new ArrayDeque<Snapshot>();

    @Override
    protected void onCreate(Bundle b) {
        Ui.BLUR = Prefs.blur(this);
        Ui.apply(Prefs.theme(this), Prefs.dark(this));
        setTheme(Prefs.dark(this) ? R.style.Theme_Memoria_Dark : R.style.Theme_Memoria_Light);
        super.onCreate(b);
        uriString = getIntent().getStringExtra("uri");
        if (uriString == null) { Ui.toast(this, "No photo to edit"); finish(); return; }
        try {
            build();
            load();
        } catch (Throwable t) {
            // an editor that cannot open must say so and leave, never take the app down
            Ui.toast(this, "Could not open the editor");
            finish();
        }
    }

    // ---------- shell ----------

    private void build() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(Ui.background(this));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 14), Ui.dp(this, 8));
        top.addView(Ui.actionIcon(this, R.drawable.ic_close, Ui.TEXT, Ui.ICON_ACTION, new View.OnClickListener() {
            public void onClick(View v) { onBackPressed(); }
        }));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(Ui.dp(this, 8), 0, 0, 0);
        titles.addView(Ui.text(this, "Edit photo", 17, Ui.TEXT, true));
        top.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        // undo and redo come from the same icon family as every other action, not a text arrow
        undoBtn = Ui.actionIcon(this, R.drawable.ic_undo, Ui.TEXT, Ui.ICON_ACTION, new View.OnClickListener() {
            public void onClick(View v) { undo(); }
        });
        redoBtn = Ui.actionIcon(this, R.drawable.ic_redo, Ui.TEXT, Ui.ICON_ACTION, new View.OnClickListener() {
            public void onClick(View v) { redo(); }
        });
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                Ui.dp(this, Ui.ICON_TARGET), Ui.dp(this, Ui.ICON_TARGET));
        hlp.setMargins(Ui.dp(this, 6), 0, 0, 0);
        top.addView(undoBtn, hlp);
        LinearLayout.LayoutParams hlp2 = new LinearLayout.LayoutParams(
                Ui.dp(this, Ui.ICON_TARGET), Ui.dp(this, Ui.ICON_TARGET));
        hlp2.setMargins(Ui.dp(this, 6), 0, 0, 0);
        top.addView(redoBtn, hlp2);
        refreshHistoryButtons();
        TextView save = Ui.pillButton(this, "Save copy", true);
        save.setTextSize(13);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.setMargins(Ui.dp(this, 10), 0, 0, 0);
        save.setLayoutParams(slp);
        save.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { save(); }
        });
        top.addView(save);
        root.addView(top);

        imageArea = new FrameLayout(this);
        imageArea.setBackgroundColor(Ui.photoBackdrop());
        root.addView(imageArea, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        canvas = new ImageView(this);
        canvas.setScaleType(ImageView.ScaleType.FIT_CENTER);
        zoomDetector = new ScaleGestureDetector(this, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScaleBegin(ScaleGestureDetector d) {
                if (crop.getVisibility() == View.VISIBLE) return false;
                pinching = true;
                return true;
            }
            @Override
            public boolean onScale(ScaleGestureDetector d) {
                float target = zoom * d.getScaleFactor();
                if (target < 1f) target = 1f;
                if (target > 6f) target = 6f;
                zoom = target;
                canvas.setPivotX(d.getFocusX());
                canvas.setPivotY(d.getFocusY());
                canvas.setScaleX(zoom);
                canvas.setScaleY(zoom);
                return true;
            }
            @Override
            public void onScaleEnd(ScaleGestureDetector d) {
                pinching = false;
                if (zoom <= 1.02f) resetZoom();
            }
        });
        canvas.setOnTouchListener(new View.OnTouchListener() {
            public boolean onTouch(View v, MotionEvent e) {
                if (zoomDetector != null) zoomDetector.onTouchEvent(e);
                int a = e.getActionMasked();
                if (zoom > 1.02f) {
                    if (a == MotionEvent.ACTION_DOWN) {
                        lastX = e.getX();
                        lastY = e.getY();
                    } else if (a == MotionEvent.ACTION_MOVE && !pinching) {
                        panX += e.getX() - lastX;
                        panY += e.getY() - lastY;
                        lastX = e.getX();
                        lastY = e.getY();
                        clampPan();
                    }
                    return true;
                }
                return false;
            }
        });
        imageArea.addView(canvas, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        markup = new MarkupView(this);
        markup.setOnStrokeListener(new MarkupView.OnStrokeListener() {
            public void onStrokeStart() { pushHistory(); }
            public void onStrokeEnd() { }
        });
        imageArea.addView(markup, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        persp = new PerspectiveView(this);
        persp.setVisibility(View.GONE);
        imageArea.addView(persp, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        textOverlay = new TextOverlayView(this);
        textOverlay.setVisibility(View.GONE);
        imageArea.addView(textOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        crop = new CropOverlayView(this);
        crop.setVisibility(View.GONE);
        imageArea.addView(crop, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        spinner = new ProgressBar(this);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40));
        plp.gravity = Gravity.CENTER;
        imageArea.addView(spinner, plp);

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.roundStroke(Ui.SURFACE_SOLID, 26, Ui.STROKE, this));
        panel.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 8));

        detail = new LinearLayout(this);
        detail.setOrientation(LinearLayout.VERTICAL);
        detail.setPadding(Ui.dp(this, 14), Ui.dp(this, 2), Ui.dp(this, 14), Ui.dp(this, 2));
        panel.addView(detail);

        chipRowBox = new LinearLayout(this);
        chipRowBox.setOrientation(LinearLayout.VERTICAL);
        panel.addView(chipRowBox);

        panel.addView(tabStrip());
        root.addView(panel);
        setContentView(root);
    }

    private View roundButton(String glyph, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(glyph);
        t.setTextSize(22);
        t.setTextColor(Ui.TEXT);
        t.setGravity(Gravity.CENTER);
        t.setBackground(Ui.glass(this, 999));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                Ui.dp(this, Ui.ICON_TARGET), Ui.dp(this, Ui.ICON_TARGET));
        lp.setMargins(Ui.dp(this, 6), 0, 0, 0);
        t.setLayoutParams(lp);
        t.setOnClickListener(l);
        return t;
    }

    private View tabStrip() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(this, 10), Ui.dp(this, 2), Ui.dp(this, 8), Ui.dp(this, 2));
        for (int i = 0; i < EditorTools.TABS.length; i++) {
            final int tab = i;
            TextView t = new TextView(this);
            t.setText(EditorTools.TABS[i]);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, Ui.dp(this, 9), 0, Ui.dp(this, 9));
            t.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { openTab(tab); }
            });
            row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            tabViews[i] = t;
        }
        View search = Ui.iconButton(this, R.drawable.ic_search, Ui.DIM, 30, new View.OnClickListener() {
            public void onClick(View v) { searchSheet(); }
        });
        row.addView(search);
        return row;
    }

    private void styleTabs() {
        // four tabs, one treatment: the open one takes the accent, the rest are the same ghost
        // pill at the same size, so no tab can look like a stray label
        for (int i = 0; i < tabViews.length; i++) {
            TextView t = tabViews[i];
            boolean on = i == activeTab;
            t.setTextSize(13f);
            t.setTextColor(on ? Ui.onAccent() : Ui.TEXT);
            t.setTypeface(null, android.graphics.Typeface.BOLD);
            t.setBackground(on ? Ui.pill(this) : Ui.pillGhost(this));
        }
    }

    // ---------- loading and rendering ----------

    private void load() {
        spinner.setVisibility(View.VISIBLE);
        new Thread(new Runnable() {
            public void run() {
                final Bitmap bmp = Img.load(EditorActivity.this, Uri.parse(uriString), 2400);
                ui.post(new Runnable() {
                    public void run() {
                        spinner.setVisibility(View.GONE);
                        if (bmp == null) {
                            Ui.toast(EditorActivity.this, "Could not open this photo");
                            finish();
                            return;
                        }
                        original = bmp;
                        preview = Bitmap.createScaledBitmap(bmp,
                                Math.max(1, Math.round(bmp.getWidth() * Math.min(1f, PREVIEW_MAX / (float) Math.max(bmp.getWidth(), bmp.getHeight())))),
                                Math.max(1, Math.round(bmp.getHeight() * Math.min(1f, PREVIEW_MAX / (float) Math.max(bmp.getWidth(), bmp.getHeight())))), true);
                        canvas.setImageBitmap(preview);
                        markup.setAspect(preview.getWidth() / (float) preview.getHeight());
                        openTab(EditorTools.TAB_ADJUST);
                    }
                });
            }
        }).start();
    }

    /** Renders the current state off the UI thread, coalescing slider drags into one pass. */
    private void requestRender() {
        synchronized (renderLock) {
            pendingState = state.copy();
            if (rendering) return;
            rendering = true;
        }
        new Thread(new Runnable() {
            public void run() {
                while (true) {
                    EditorOps.State s;
                    synchronized (renderLock) {
                        if (pendingState == null) { rendering = false; return; }
                        s = pendingState;
                        pendingState = null;
                    }
                    final Bitmap out = EditorOps.render(original, s, PREVIEW_MAX);
                    ui.post(new Runnable() {
                        public void run() { showPreview(out); }
                    });
                }
            }
        }).start();
    }

    private void showPreview(Bitmap bmp) {
        if (bmp == null) return;
        Bitmap old = preview;
        preview = bmp;
        canvas.setImageBitmap(preview);
        markup.setAspect(preview.getWidth() / (float) preview.getHeight());
        if (old != null && old != original && old != preview) {
            try { old.recycle(); } catch (Throwable ignored) { }
        }
    }

    private void resetZoom() {
        zoom = 1f;
        panX = 0f;
        panY = 0f;
        if (canvas == null) return;
        canvas.setScaleX(1f);
        canvas.setScaleY(1f);
        canvas.setTranslationX(0f);
        canvas.setTranslationY(0f);
        canvas.setPivotX(canvas.getWidth() / 2f);
        canvas.setPivotY(canvas.getHeight() / 2f);
    }

    private void clampPan() {
        if (canvas == null) return;
        float maxX = Math.max(0f, canvas.getWidth() * (zoom - 1f) / 2f);
        float maxY = Math.max(0f, canvas.getHeight() * (zoom - 1f) / 2f);
        if (panX > maxX) panX = maxX;
        if (panX < -maxX) panX = -maxX;
        if (panY > maxY) panY = maxY;
        if (panY < -maxY) panY = -maxY;
        canvas.setTranslationX(panX);
        canvas.setTranslationY(panY);
    }

    // ---------- history ----------

    private Snapshot snapshot() {
        Snapshot s = new Snapshot();
        s.st = state.copy();
        s.strokes = markup.copyStrokes();
        s.text = textValue;
        s.textColor = textColor;
        s.textSize = textSizeFrac;
        s.textRot = textRotation;
        s.textOn = textOverlay.getVisibility() == View.VISIBLE;
        s.tcx = textOverlay.getCx();
        s.tcy = textOverlay.getCy();
        return s;
    }

    private void pushHistory() {
        undoStack.push(snapshot());
        while (undoStack.size() > 24) undoStack.removeLast();
        redoStack.clear();
        refreshHistoryButtons();
    }

    private void restore(Snapshot s) {
        state = s.st.copy();
        markup.setStrokes(s.strokes);
        textValue = s.text;
        textColor = s.textColor;
        textSizeFrac = s.textSize;
        textRotation = s.textRot;
        if (s.textOn) {
            textOverlay.setVisibility(View.VISIBLE);
            textOverlay.setText(textValue);
            textOverlay.setColor(textColor);
            textOverlay.setSizeFrac(textSizeFrac);
            textOverlay.setRotationDeg(textRotation);
            textOverlay.place(s.tcx, s.tcy);
        } else {
            textOverlay.setVisibility(View.GONE);
        }
        requestRender();
        if (activeKey != null) openTool(activeKey, false);
    }

    private View undoBtn, redoBtn;

    /** Dim what cannot be used, so the screen never offers a button that does nothing. */
    private void refreshHistoryButtons() {
        if (undoBtn != null) undoBtn.setAlpha(undoStack.isEmpty() ? 0.35f : 1f);
        if (redoBtn != null) redoBtn.setAlpha(redoStack.isEmpty() ? 0.35f : 1f);
    }

    private void undo() {
        if (undoStack.isEmpty()) { Ui.toast(this, "Nothing to undo"); return; }
        redoStack.push(snapshot());
        restore(undoStack.pop());
        refreshHistoryButtons();
    }

    private void redo() {
        if (redoStack.isEmpty()) { Ui.toast(this, "Nothing to redo"); return; }
        undoStack.push(snapshot());
        restore(redoStack.pop());
        refreshHistoryButtons();
    }

    // ---------- tabs and tools ----------

    private void openTab(int tab) {
        activeTab = tab;
        styleTabs();
        activeKey = null;
        cropSession = false;
        crop.setVisibility(View.GONE);
        persp.setVisibility(View.GONE);
        markup.setActive(false);
        detail.removeAllViews();
        buildChipRow();
        if (tab == EditorTools.TAB_FILTERS) openTool("filter", true);
        if (tab == EditorTools.TAB_MARKUP) openTool("pen", true);
    }

    private void buildChipRow() {
        chipRowBox.removeAllViews();
        final String memoKey = "tab" + activeTab;
        final HorizontalScrollView sc = new HorizontalScrollView(this);
        sc.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(Ui.dp(this, 12), Ui.dp(this, 2), Ui.dp(this, 12), Ui.dp(this, 6));
        List<EditorTools.Tool> tools = EditorTools.forTab(activeTab);
        TextView selectedChip = null;
        for (int i = 0; i < tools.size(); i++) {
            final EditorTools.Tool t = tools.get(i);
            boolean on = t.key.equals(activeKey);
            TextView chip = Ui.chip(this, t.name, on);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, Ui.dp(this, 8), 0);
            chip.setLayoutParams(lp);
            chip.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { openTool(t.key, true); }
            });
            row.addView(chip);
            if (on) selectedChip = chip;
        }
        if (activeTab == EditorTools.TAB_ACTIONS) {
            TextView reset = Ui.chip(this, "Reset all", false);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(Ui.dp(this, 4), 0, 0, 0);
            reset.setLayoutParams(lp);
            reset.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { resetAll(); }
            });
            row.addView(reset);
        }
        sc.addView(row);
        chipRowBox.addView(sc);

        final TextView target = selectedChip;
        sc.post(new Runnable() {
            public void run() {
                Integer remembered = scrollMemo.get(memoKey);
                if (target != null) {
                    // the chosen tool is brought into view, the list itself is not rewound
                    int left = target.getLeft() - Ui.dp(EditorActivity.this, 12);
                    sc.smoothScrollTo(Math.max(0, left), 0);
                } else if (remembered != null) {
                    sc.scrollTo(remembered, 0);
                }
            }
        });
        sc.setOnTouchListener(new View.OnTouchListener() {
            public boolean onTouch(View v, MotionEvent e) {
                if (e.getActionMasked() == MotionEvent.ACTION_UP
                        || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                    scrollMemo.put(memoKey, sc.getScrollX());
                }
                return false;
            }
        });
    }

    private void resetAll() {
        pushHistory();
        state = new EditorOps.State();
        markup.clearStrokes();
        textValue = "";
        textOverlay.setVisibility(View.GONE);
        requestRender();
        if (activeKey != null) openTool(activeKey, false);
        Ui.toast(this, "Back to the original");
    }

    private void openTool(String key) { openTool(key, true); }

    private void openTool(String key, boolean switchTab) {
        EditorTools.Tool t = EditorTools.byKey(key);
        if (t == null) return;
        if (switchTab && t.tab != activeTab) {
            activeTab = t.tab;
            styleTabs();
        }
        if (activeKey == null || !key.equals(activeKey)) cropSession = false;
        activeKey = key;
        crop.setVisibility(View.GONE);
        persp.setVisibility(View.GONE);
        markup.setActive(false);
        detail.removeAllViews();
        buildChipRow();
        if (t.tab == EditorTools.TAB_ADJUST) showAdjustTool(t);
        else if (key.equals("filter")) showFilters();
        else if (key.equals("rotate")) showRotate();
        else if (key.equals("flip")) showFlip();
        else if (key.equals("straighten")) showStraighten();
        else if (key.equals("crop")) showCrop();
        else if (key.equals("perspective")) showPerspective();
        else if (key.equals("enhance")) showEnhance();
        else if (key.equals("text")) showText();
        else showBrush(t);
    }

    // ---------- detail panels ----------

    private LinearLayout header(String title, String value, View.OnClickListener reset) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(this, 2), 0, 0);
        TextView name = Ui.text(this, title, 13, Ui.TEXT, true);
        row.addView(name);
        TextView val = Ui.text(this, value, 12, Ui.DIM, false);
        val.setPadding(Ui.dp(this, 8), 0, 0, 0);
        row.addView(val, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView r = Ui.text(this, "Reset", 12, Ui.ACCENT, true);
        r.setPadding(Ui.dp(this, 10), Ui.dp(this, 2), 0, Ui.dp(this, 2));
        r.setOnClickListener(reset);
        row.addView(r);
        row.setTag(val);
        return row;
    }

    private void setHeaderValue(LinearLayout row, String v) {
        TextView t = (TextView) row.getTag();
        if (t != null) t.setText(v);
    }

    private int getVal(String key) {
        if (key.equals("brightness")) return state.brightness;
        if (key.equals("contrast")) return state.contrast;
        if (key.equals("saturation")) return state.saturation;
        if (key.equals("warmth")) return state.warmth;
        if (key.equals("tint")) return state.tint;
        if (key.equals("highlights")) return state.highlights;
        if (key.equals("shadows")) return state.shadows;
        if (key.equals("whites")) return state.whites;
        if (key.equals("blacks")) return state.blacks;
        if (key.equals("tone")) return state.tone;
        if (key.equals("bluetone")) return state.blueTone;
        if (key.equals("skintone")) return state.skinTone;
        if (key.equals("pop")) return state.pop;
        if (key.equals("sharpen")) return state.sharpen;
        if (key.equals("denoise")) return state.denoise;
        if (key.equals("vignette")) return state.vignette;
        return 0;
    }

    private void setVal(String key, int v) {
        if (key.equals("brightness")) state.brightness = v;
        else if (key.equals("contrast")) state.contrast = v;
        else if (key.equals("saturation")) state.saturation = v;
        else if (key.equals("warmth")) state.warmth = v;
        else if (key.equals("tint")) state.tint = v;
        else if (key.equals("highlights")) state.highlights = v;
        else if (key.equals("shadows")) state.shadows = v;
        else if (key.equals("whites")) state.whites = v;
        else if (key.equals("blacks")) state.blacks = v;
        else if (key.equals("tone")) state.tone = v;
        else if (key.equals("bluetone")) state.blueTone = v;
        else if (key.equals("skintone")) state.skinTone = v;
        else if (key.equals("pop")) state.pop = v;
        else if (key.equals("sharpen")) state.sharpen = v;
        else if (key.equals("denoise")) state.denoise = v;
        else if (key.equals("vignette")) state.vignette = v;
    }

    private static boolean isZeroBased(String key) {
        return key.equals("pop") || key.equals("sharpen") || key.equals("denoise") || key.equals("vignette");
    }

    private void showAdjustTool(EditorTools.Tool t) {
        final String key = t.key;
        final boolean zero = isZeroBased(key);
        detail.addView(Ui.text(this, t.name, 13, Ui.TEXT, true));
        detail.addView(Ui.text(this, t.desc, 11, Ui.DIM, false));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(this, 4), 0, 0);

        final TextView value = Ui.text(this, valueLabel(key, getVal(key)), 20, Ui.TEXT, true);
        value.setGravity(Gravity.CENTER_VERTICAL);
        value.setMinWidth(Ui.dp(this, 56));
        row.addView(value, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 40)));

        final SeekBar sb = new SeekBar(this);
        try {
            sb.setProgressTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
            sb.setThumbTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT2));
            sb.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(Ui.SURFACE2));
        } catch (Throwable ignored) { }
        if (zero) { sb.setMax(100); sb.setProgress(getVal(key)); }
        else { sb.setMax(200); sb.setProgress(getVal(key) + 100); }
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                int v = zero ? p : p - 100;
                setVal(key, v);
                value.setText(valueLabel(key, v));
                requestRender();
            }
            public void onStartTrackingTouch(SeekBar s) { pushHistory(); }
            public void onStopTrackingTouch(SeekBar s) { }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, Ui.dp(this, 34), 1f);
        slp.setMargins(Ui.dp(this, 4), 0, Ui.dp(this, 4), 0);
        row.addView(sb, slp);

        View reset = Ui.actionIcon(this, R.drawable.ic_reset, Ui.DIM, Ui.ICON_TRAILING, new View.OnClickListener() {
            public void onClick(View v) {
                pushHistory();
                setVal(key, 0);
                requestRender();
                openTool(key, false);
            }
        });
        row.addView(reset);
        detail.addView(row);
    }

    private String valueLabel(String key, int v) {
        if (isZeroBased(key)) return v == 0 ? "Off" : String.valueOf(v);
        if (v == 0) return "0";
        return (v > 0 ? "+" : "") + v;
    }

    private void showFilters() {
        detail.addView(Ui.text(this, "Filters", 13, Ui.TEXT, true));
        detail.addView(Ui.text(this, "Tap a look to apply it. Original puts it back.", 11, Ui.DIM, false));
        final HorizontalScrollView sc = new HorizontalScrollView(this);
        sc.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 4));
        Bitmap base = preview;
        View chosenTile = null;
        int side = Ui.dp(this, 62);
        for (int i = 0; i <= 6; i++) {
            final int idx = i;
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER);
            ImageView iv = new ImageView(this);
            EditorOps.State st = state.copy();
            st.filter = i;
            Bitmap thumb = null;
            try {
                Bitmap small = Bitmap.createScaledBitmap(base, side, side, true);
                thumb = EditorOps.render(small, st, 0);
            } catch (Throwable ignored) { }
            if (thumb != null) iv.setImageBitmap(thumb);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setBackground(Ui.round(i == state.filter ? Ui.ACCENT : Ui.SURFACE2, 14, this));
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(side, side);
            iv.setLayoutParams(ilp);
            cell.addView(iv);
            TextView label = Ui.text(this, EditorOps.filterName(i), 10,
                    i == state.filter ? Ui.TEXT : Ui.DIM, i == state.filter);
            label.setPadding(0, Ui.dp(this, 5), 0, 0);
            label.setGravity(Gravity.CENTER);
            cell.addView(label);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.setMargins(0, 0, Ui.dp(this, 12), 0);
            cell.setLayoutParams(clp);
            cell.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    pushHistory();
                    state.filter = idx;
                    requestRender();
                    openTool("filter", false);
                }
            });
            if (i == state.filter) chosenTile = cell;
            row.addView(cell);
        }
        sc.addView(row);
        detail.addView(sc);
        final View target = chosenTile;
        sc.post(new Runnable() {
            public void run() {
                Integer remembered = scrollMemo.get("filters");
                if (target != null) sc.smoothScrollTo(Math.max(0, target.getLeft() - Ui.dp(EditorActivity.this, 12)), 0);
                else if (remembered != null) sc.scrollTo(remembered, 0);
            }
        });
        sc.setOnTouchListener(new View.OnTouchListener() {
            public boolean onTouch(View v, MotionEvent e) {
                if (e.getActionMasked() == MotionEvent.ACTION_UP
                        || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                    scrollMemo.put("filters", sc.getScrollX());
                }
                return false;
            }
        });
    }

    private LinearLayout actionRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 4));
        return row;
    }

    private TextView actionChip(String label, boolean filled, View.OnClickListener l) {
        TextView chip = Ui.chip(this, label, filled);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, Ui.dp(this, 8), 0);
        chip.setLayoutParams(lp);
        chip.setOnClickListener(l);
        return chip;
    }

    private void showRotate() {
        detail.addView(Ui.text(this, "Rotate", 13, Ui.TEXT, true));
        detail.addView(Ui.text(this, "Quarter turns. Repeat to keep turning.", 11, Ui.DIM, false));
        LinearLayout row = actionRow();
        row.addView(actionChip("Left", false, new View.OnClickListener() {
            public void onClick(View v) {
                pushHistory();
                state.rotate = (state.rotate + 270) % 360;
                requestRender();
            }
        }));
        row.addView(actionChip("Right", false, new View.OnClickListener() {
            public void onClick(View v) {
                pushHistory();
                state.rotate = (state.rotate + 90) % 360;
                requestRender();
            }
        }));
        detail.addView(row);
    }

    private void showFlip() {
        detail.addView(Ui.text(this, "Flip", 13, Ui.TEXT, true));
        detail.addView(Ui.text(this, "Mirror the photo across or down.", 11, Ui.DIM, false));
        LinearLayout row = actionRow();
        row.addView(actionChip(state.mirror ? "Horizontal \u2713" : "Horizontal", state.mirror,
                new View.OnClickListener() {
            public void onClick(View v) {
                pushHistory();
                state.mirror = !state.mirror;
                requestRender();
                openTool("flip", false);
            }
        }));
        row.addView(actionChip("Turn over", false, new View.OnClickListener() {
            public void onClick(View v) {
                pushHistory();
                state.rotate = (state.rotate + 180) % 360;
                state.mirror = !state.mirror;
                requestRender();
                openTool("flip", false);
            }
        }));
        detail.addView(row);
    }

    private void showStraighten() {
        final LinearLayout head = header("Straighten", straightenLabel(), new View.OnClickListener() {
            public void onClick(View v) {
                pushHistory();
                state.straighten = 0f;
                requestRender();
                openTool("straighten", false);
            }
        });
        detail.addView(head);
        detail.addView(Ui.text(this, "Tilts the photo up to 15 degrees either way.", 11, Ui.DIM, false));
        SeekBar sb = new SeekBar(this);
        try {
            sb.setProgressTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
            sb.setThumbTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT2));
            sb.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(Ui.SURFACE2));
        } catch (Throwable ignored) { }
        sb.setMax(300);
        sb.setProgress(Math.round(state.straighten * 10f) + 150);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                state.straighten = (p - 150) / 10f;
                setHeaderValue(head, straightenLabel());
                requestRender();
            }
            public void onStartTrackingTouch(SeekBar s) { pushHistory(); }
            public void onStopTrackingTouch(SeekBar s) { }
        });
        detail.addView(sb, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 34)));
    }

    private String straightenLabel() {
        if (Math.abs(state.straighten) < 0.05f) return "0.0\u00B0";
        return (state.straighten > 0 ? "+" : "") + String.format("%.1f", state.straighten) + "\u00B0";
    }

    private RectF displayedRect() {
        int vw = imageArea.getWidth(), vh = imageArea.getHeight();
        if (preview == null || vw == 0 || vh == 0) return new RectF(0, 0, 1, 1);
        float s = Math.min((float) vw / preview.getWidth(), (float) vh / preview.getHeight());
        float w = preview.getWidth() * s, h = preview.getHeight() * s;
        float l = (vw - w) / 2f, t = (vh - h) / 2f;
        return new RectF(l, t, l + w, t + h);
    }

    /** The crop family sits in its own row, the way his reference does it. */
    private void subToolbar() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, 0, 0, Ui.dp(this, 2));
        String[] keys = {"crop", "straighten", "rotate", "perspective"};
        String[] names = {"Crop", "Straighten", "Rotate", "Perspective"};
        for (int i = 0; i < keys.length; i++) {
            final String key = keys[i];
            TextView t = Ui.text(this, names[i], 12, key.equals(activeKey) ? Ui.TEXT : Ui.DIM,
                    key.equals(activeKey));
            t.setGravity(Gravity.CENTER);
            t.setPadding(Ui.dp(this, 10), Ui.dp(this, 7), Ui.dp(this, 10), Ui.dp(this, 7));
            t.setBackground(key.equals(activeKey) ? Ui.pill(this) : null);
            t.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { openTool(key, false); }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMargins(0, 0, Ui.dp(this, 4), 0);
            row.addView(t, lp);
        }
        detail.addView(row);
    }

    private static final String[] ASPECT_NAMES = {
            "Freeform", "Original", "Square", "5:4", "4:3", "3:2", "16:9", "4:5", "3:4", "2:3", "9:16"};
    private static final float[] ASPECT_VALUES = {0f, -1f, 1f, 1.25f, 4f / 3f, 1.5f, 16f / 9f,
            0.8f, 0.75f, 2f / 3f, 9f / 16f};

    private float aspectFor(int i) {
        if (i == 1 && preview != null) return preview.getWidth() / (float) preview.getHeight();
        return ASPECT_VALUES[i];
    }

    private void showCrop() {
        subToolbar();
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 2));
        head.addView(Ui.text(this, "Aspect", 13, Ui.TEXT, true));
        TextView value = Ui.text(this, ASPECT_NAMES[cropAspect], 12, Ui.ACCENT, true);
        value.setPadding(Ui.dp(this, 10), 0, 0, 0);
        head.addView(value, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(Ui.icon(this, R.drawable.ic_chevron, Ui.DIM, 16));
        head.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { aspectSheet(); }
        });
        detail.addView(head);

        LinearLayout row2 = actionRow();
        row2.addView(actionChip("Apply crop", true, new View.OnClickListener() {
            public void onClick(View v) { applyCrop(); }
        }));
        row2.addView(actionChip("Reset box", false, new View.OnClickListener() {
            public void onClick(View v) {
                crop.fitTo(displayedRect());
            }
        }));
        detail.addView(row2);
        crop.setVisibility(View.VISIBLE);
        if (!cropSession) {
            crop.fitTo(displayedRect());
            cropSession = true;
        }
        if (cropAspect != 0) crop.setAspect(aspectFor(cropAspect));
    }

    private void aspectSheet() {
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < ASPECT_NAMES.length; i++) {
            final int which = i;
            boolean on = i == cropAspect;
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(Ui.dp(this, 4), Ui.dp(this, 11), Ui.dp(this, 4), Ui.dp(this, 11));
            TextView name = Ui.text(this, ASPECT_NAMES[i], 14, on ? Ui.TEXT : Ui.DIM, on);
            row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (on) row.addView(Ui.icon(this, R.drawable.ic_check, Ui.ACCENT, 16));
            row.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    cropAspect = which;
                    crop.setAspect(aspectFor(which));
                    sheetDismiss.run();
                    openTool("crop", false);
                }
            });
            list.addView(row);
        }
        final android.widget.ScrollView sc = new android.widget.ScrollView(this);
        sc.addView(list);
        final android.app.Dialog d = Sheet.show(this, "Aspect", sc);
        final int sel = cropAspect;
        sc.post(new Runnable() {
            public void run() {
                View v = list.getChildAt(sel);
                if (v != null) sc.smoothScrollTo(0, Math.max(0, v.getTop() - Ui.dp(EditorActivity.this, 8)));
            }
        });
        sheetDismiss = new Runnable() {
            public void run() { try { d.dismiss(); } catch (Throwable ignored) { } }
        };
    }

    private void showPerspective() {
        subToolbar();
        detail.addView(Ui.text(this, "Perspective", 13, Ui.TEXT, true));
        detail.addView(Ui.text(this, "Drag the four corners to pull the frame straight.", 11, Ui.DIM, false));
        LinearLayout row = actionRow();
        row.addView(actionChip("Apply", true, new View.OnClickListener() {
            public void onClick(View v) {
                pushHistory();
                state.quad = persp.quad();
                requestRender();
                persp.setVisibility(View.GONE);
                openTool("perspective", false);
                Ui.toast(EditorActivity.this, "Corners straightened");
            }
        }));
        row.addView(actionChip("Reset corners", false, new View.OnClickListener() {
            public void onClick(View v) { persp.reset(); }
        }));
        row.addView(actionChip("Cancel", false, new View.OnClickListener() {
            public void onClick(View v) {
                persp.setVisibility(View.GONE);
                openTool("perspective", false);
            }
        }));
        detail.addView(row);
        persp.setAspect(preview == null ? 1f : preview.getWidth() / (float) preview.getHeight());
        persp.setQuad(state.quad);
        persp.setVisibility(View.VISIBLE);
    }

    private void applyCrop() {
        try {
            RectF d = displayedRect();
            RectF c = crop.cropRect();
            float l = (c.left - d.left) / d.width();
            float t = (c.top - d.top) / d.height();
            float r = (c.right - d.left) / d.width();
            float b = (c.bottom - d.top) / d.height();
            l = Math.max(0f, Math.min(l, 0.98f));
            t = Math.max(0f, Math.min(t, 0.98f));
            r = Math.max(l + 0.02f, Math.min(r, 1f));
            b = Math.max(t + 0.02f, Math.min(b, 1f));
            pushHistory();
            if (state.crop != null) {
                RectF p = state.crop;
                RectF merged = new RectF(
                        p.left + l * p.width(), p.top + t * p.height(),
                        p.left + r * p.width(), p.top + b * p.height());
                state.crop = merged;
            } else {
                state.crop = new RectF(l, t, r, b);
            }
            requestRender();
            crop.setVisibility(View.GONE);
            openTool("crop", false);
        } catch (Throwable t) {
            Ui.toast(this, "Could not crop this photo");
        }
    }

    private void showEnhance() {
        detail.addView(Ui.text(this, "Enhance", 13, Ui.TEXT, true));
        detail.addView(Ui.text(this, "Lifts light and colour in one tap. Undo puts it back.", 11, Ui.DIM, false));
        LinearLayout row = actionRow();
        row.addView(actionChip("Enhance", false, new View.OnClickListener() {
            public void onClick(View v) {
                pushHistory();
                state = EditorOps.presetEnhance(state.copy());
                requestRender();
                openTool("enhance", false);
                Ui.toast(EditorActivity.this, "Light and colour lifted");
            }
        }));
        row.addView(actionChip("Strong", false, new View.OnClickListener() {
            public void onClick(View v) {
                pushHistory();
                state = EditorOps.presetDynamic(state.copy());
                requestRender();
                openTool("enhance", false);
                Ui.toast(EditorActivity.this, "Stronger lift applied");
            }
        }));
        detail.addView(row);
    }

    private void showBrush(EditorTools.Tool t) {
        final int mode = t.key.equals("pen") ? MarkupView.PEN
                : (t.key.equals("highlighter") ? MarkupView.HIGHLIGHTER : MarkupView.MARKER);
        markup.setMode(mode);
        markup.setActive(true);
        detail.addView(Ui.text(this, t.name, 13, Ui.TEXT, true));
        detail.addView(Ui.text(this, t.desc + ". Draw straight on the photo.", 11, Ui.DIM, false));
        final int[] palette = {0xFFFF4D8D, 0xFFB9A7FF, 0xFF22D3EE, 0xFFFFC24B, 0xFFFFFFFF, 0xFF111111};
        LinearLayout dots = new LinearLayout(this);
        dots.setOrientation(LinearLayout.HORIZONTAL);
        dots.setGravity(Gravity.CENTER_VERTICAL);
        dots.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 2));
        final List<TextView> dotViews = new ArrayList<TextView>();
        for (int i = 0; i < palette.length; i++) {
            final int c = palette[i];
            final TextView dot = new TextView(this);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Ui.dp(this, 28), Ui.dp(this, 28));
            dlp.setMargins(0, 0, Ui.dp(this, 10), 0);
            dot.setLayoutParams(dlp);
            dot.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    markup.setColor(c);
                    for (int j = 0; j < dotViews.size(); j++) {
                        boolean on = j == indexOfColor(palette, c);
                        dotViews.get(j).setBackground(on
                                ? Ui.roundStroke(c, 999, Ui.ACCENT, EditorActivity.this)
                                : Ui.roundStroke(c, 999, 0x55FFFFFF, EditorActivity.this));
                    }
                }
            });
            dots.addView(dot);
            dotViews.add(dot);
        }
        detail.addView(dots);
        markup.setColor(palette[0]);
        for (int j = 0; j < dotViews.size(); j++) {
            dotViews.get(j).setBackground(j == 0
                    ? Ui.roundStroke(palette[j], 999, Ui.ACCENT, this)
                    : Ui.roundStroke(palette[j], 999, 0x55FFFFFF, this));
        }
        final LinearLayout head = header("Thickness", thicknessLabel(), new View.OnClickListener() {
            public void onClick(View v) {
                markup.setWidthFrac(0.010f);
                openTool(activeKey, false);
            }
        });
        detail.addView(head);
        SeekBar sb = new SeekBar(this);
        try {
            sb.setProgressTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
            sb.setThumbTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT2));
        } catch (Throwable ignored) { }
        sb.setMax(100);
        sb.setProgress(Math.round((markup.getWidthFrac() - 0.004f) / 0.036f * 100f));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                markup.setWidthFrac(0.004f + p / 100f * 0.036f);
                setHeaderValue(head, thicknessLabel());
            }
            public void onStartTrackingTouch(SeekBar s) { }
            public void onStopTrackingTouch(SeekBar s) { }
        });
        detail.addView(sb, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 30)));
        LinearLayout row = actionRow();
        row.addView(actionChip("Undo stroke", false, new View.OnClickListener() {
            public void onClick(View v) { undo(); }
        }));
        row.addView(actionChip("Clear all", false, new View.OnClickListener() {
            public void onClick(View v) {
                pushHistory();
                markup.clearStrokes();
                Ui.toast(EditorActivity.this, "Drawing cleared");
            }
        }));
        detail.addView(row);
    }

    private int indexOfColor(int[] palette, int c) {
        for (int i = 0; i < palette.length; i++) if (palette[i] == c) return i;
        return 0;
    }

    private String thicknessLabel() {
        return Math.round(markup.getWidthFrac() * 1000f) + "";
    }

    private void showText() {
        markup.setActive(false);
        detail.addView(Ui.text(this, "Text", 13, Ui.TEXT, true));
        detail.addView(Ui.text(this, "Type, then drag the words on the photo.", 11, Ui.DIM, false));

        textOverlay.setVisibility(View.VISIBLE);
        textOverlay.setText(textValue);
        textOverlay.setColor(textColor);
        textOverlay.setSizeFrac(textSizeFrac);
        textOverlay.setRotationDeg(textRotation);

        final EditText et = new EditText(this);
        et.setText(textValue);
        et.setHint("Type your text");
        et.setTextSize(14);
        et.setMaxLines(2);
        et.setTextColor(Ui.TEXT);
        et.setHintTextColor(Ui.DIM);
        et.setBackground(Ui.glass(this, 14));
        et.setPadding(Ui.dp(this, 12), Ui.dp(this, 8), Ui.dp(this, 12), Ui.dp(this, 8));
        et.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable e) {
                textValue = e.toString();
                textOverlay.setText(textValue);
            }
        });
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        elp.setMargins(0, Ui.dp(this, 6), 0, Ui.dp(this, 4));
        detail.addView(et, elp);

        final int[] palette = {0xFFFFFFFF, 0xFF111111, 0xFFB9A7FF, 0xFFFF4D8D, 0xFF22D3EE, 0xFFFFC24B};
        final float[] sizes = {0.06f, 0.085f, 0.12f};
        final String[] sizeNames = {"Small", "Medium", "Large"};
        final float[] angles = {0f, 45f, 90f, 180f};
        final String[] angleNames = {"0\u00B0", "45\u00B0", "90\u00B0", "180\u00B0"};

        LinearLayout colorRow = actionRow();
        for (int i = 0; i < palette.length; i++) {
            final int c = palette[i];
            TextView dot = new TextView(this);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Ui.dp(this, 26), Ui.dp(this, 26));
            dlp.setMargins(0, 0, Ui.dp(this, 9), 0);
            dot.setLayoutParams(dlp);
            dot.setBackground(c == textColor
                    ? Ui.roundStroke(c, 999, Ui.ACCENT, this)
                    : Ui.roundStroke(c, 999, 0x55FFFFFF, this));
            dot.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    textColor = c;
                    textOverlay.setColor(c);
                    openTool("text", false);
                }
            });
            colorRow.addView(dot);
        }
        detail.addView(colorRow);

        LinearLayout sizeRow = actionRow();
        for (int i = 0; i < sizes.length; i++) {
            final float f = sizes[i];
            sizeRow.addView(actionChip(sizeNames[i], Math.abs(f - textSizeFrac) < 0.001f,
                    new View.OnClickListener() {
                public void onClick(View v) {
                    textSizeFrac = f;
                    textOverlay.setSizeFrac(f);
                    openTool("text", false);
                }
            }));
        }
        for (int i = 0; i < angles.length; i++) {
            final float deg = angles[i];
            sizeRow.addView(actionChip(angleNames[i], Math.abs(deg - textRotation) < 0.5f,
                    new View.OnClickListener() {
                public void onClick(View v) {
                    textRotation = deg;
                    textOverlay.setRotationDeg(deg);
                    openTool("text", false);
                }
            }));
        }
        HorizontalScrollView sc = new HorizontalScrollView(this);
        sc.setHorizontalScrollBarEnabled(false);
        sc.addView(sizeRow);
        detail.addView(sc);

        LinearLayout row = actionRow();
        row.addView(actionChip("Done", true, new View.OnClickListener() {
            public void onClick(View v) {
                pushHistory();
                Ui.toast(EditorActivity.this, "Text placed. Drag it to move.");
                openTool("text", false);
            }
        }));
        row.addView(actionChip("Remove", false, new View.OnClickListener() {
            public void onClick(View v) {
                pushHistory();
                textValue = "";
                textOverlay.setText("");
                textOverlay.setVisibility(View.GONE);
                openTool("text", false);
            }
        }));
        detail.addView(row);
    }

    // ---------- search ----------

    private void searchSheet() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 16), Ui.dp(this, 10), Ui.dp(this, 16), Ui.dp(this, 6));

        final EditText et = new EditText(this);
        et.setHint("Search tools");
        et.setTextSize(14);
        et.setSingleLine(true);
        et.setTextColor(Ui.TEXT);
        et.setHintTextColor(Ui.DIM);
        et.setBackground(Ui.glass(this, 14));
        et.setPadding(Ui.dp(this, 12), Ui.dp(this, 8), Ui.dp(this, 12), Ui.dp(this, 8));
        box.addView(et);

        final LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        ScrollView sc = new ScrollView(this);
        sc.addView(list);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 320));
        slp.setMargins(0, Ui.dp(this, 8), 0, 0);
        box.addView(sc, slp);

        final android.app.Dialog dlg = Sheet.show(this, "Search tools", box);
        final Runnable fill = new Runnable() {
            public void run() {
                list.removeAllViews();
                String q = et.getText().toString().trim().toLowerCase();
                List<EditorTools.Tool> found = EditorTools.search(q);
                // Compress sits above the tabs, not under them: it is the first thing he looks for
                // here, and it used to be the last row of the list, below Upscale.
                boolean wantCompress = q.length() == 0 || "compress".startsWith(q) || q.startsWith("compress")
                        || "shrink".startsWith(q) || q.startsWith("shrink") || q.startsWith("small");
                boolean wantUpscale = q.length() == 0 || "upscale".startsWith(q) || q.startsWith("upscale")
                        || q.startsWith("bigger") || q.startsWith("larger");
                if (wantCompress || wantUpscale) {
                    TextView head = Ui.text(EditorActivity.this, "Beyond the editor", 11, Ui.DIM, true);
                    head.setPadding(0, Ui.dp(EditorActivity.this, 4), 0, Ui.dp(EditorActivity.this, 4));
                    list.addView(head);
                    if (wantCompress) {
                        list.addView(otherRow("Compress", "Shrink this photo to a size you pick", new View.OnClickListener() {
                            public void onClick(View v) { dlg.dismiss(); openOther(false); }
                        }));
                    }
                    if (wantUpscale) {
                        list.addView(otherRow("Upscale", "Make a bigger copy of this photo", new View.OnClickListener() {
                            public void onClick(View v) { dlg.dismiss(); openOther(true); }
                        }));
                    }
                }
                if (found.isEmpty()) {
                    if (!wantCompress && !wantUpscale) {
                        list.addView(Ui.text(EditorActivity.this, "No tool by that name", 13, Ui.DIM, false));
                    }
                    return;
                }
                int lastTab = -1;
                for (int i = 0; i < found.size(); i++) {
                    final EditorTools.Tool t = found.get(i);
                    // a heading per tab, so it is obvious every tab is in here
                    if (t.tab != lastTab) {
                        lastTab = t.tab;
                        TextView head = Ui.text(EditorActivity.this, EditorTools.TABS[t.tab], 11, Ui.DIM, true);
                        head.setPadding(0, Ui.dp(EditorActivity.this, 12), 0, Ui.dp(EditorActivity.this, 4));
                        list.addView(head);
                    }
                    LinearLayout row = new LinearLayout(EditorActivity.this);
                    row.setOrientation(LinearLayout.VERTICAL);
                    row.setPadding(0, Ui.dp(EditorActivity.this, 8), 0, Ui.dp(EditorActivity.this, 8));
                    row.addView(Ui.text(EditorActivity.this, t.name, 14, Ui.TEXT, true));
                    row.addView(Ui.text(EditorActivity.this, t.desc, 11, Ui.DIM, false));
                    row.setOnClickListener(new View.OnClickListener() {
                        public void onClick(View v) {
                            dlg.dismiss();
                            openTool(t.key, true);
                        }
                    });
                    list.addView(row);
                }
            }
        };
        et.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable e) { fill.run(); }
        });
        fill.run();
    }

    private View otherRow(String name, String desc, View.OnClickListener l) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        row.addView(Ui.text(this, name, 14, Ui.TEXT, true));
        row.addView(Ui.text(this, desc, 11, Ui.DIM, false));
        row.setOnClickListener(l);
        return row;
    }

    /**
     * Upscale and Compress open straight away. If there are edits in progress they are written to a
     * temporary file in our own cache first, so the next screen works on exactly what is on screen
     * and he is never asked to save anything by hand. Old temporaries are cleared as we go.
     */
    private void openOther(final boolean upscale) {
        final boolean edited = !state.isNeutral() || !markup.isEmpty()
                || (textOverlay.getVisibility() == View.VISIBLE && textValue.trim().length() > 0);
        if (!edited) {
            launchOther(upscale, android.net.Uri.parse(uriString));
            return;
        }
        Ui.toast(this, "Taking your edit with you\u2026");
        final EditorOps.State snap = state.copy();
        final List<MarkupView.Stroke> strokes = markup.copyStrokes();
        final String tv = textValue;
        final int tc = textColor;
        final float ts = textSizeFrac, tr = textRotation;
        final float tcx = textOverlay.getCx(), tcy = textOverlay.getCy();
        final boolean textOn = textOverlay.getVisibility() == View.VISIBLE && tv.trim().length() > 0;
        new Thread(new Runnable() {
            public void run() {
                Uri made = null;
                try {
                    Bitmap rendered = EditorOps.render(original, snap, 2400);
                    Bitmap out = Bitmap.createBitmap(rendered.getWidth(), rendered.getHeight(), Bitmap.Config.ARGB_8888);
                    Canvas c = new Canvas(out);
                    c.drawBitmap(rendered, 0, 0, new Paint(Paint.FILTER_BITMAP_FLAG));
                    MarkupView.drawOnto(c, out.getWidth(), out.getHeight(), strokes);
                    if (textOn) TextOverlayView.drawOnto(c, out.getWidth(), out.getHeight(), tv, tc, ts, tcx, tcy, tr);
                    java.io.File dir = new java.io.File(getCacheDir(), "editor");
                    if (!dir.exists()) dir.mkdirs();
                    clearOldTemps(dir);
                    java.io.File f = new java.io.File(dir, "edit_" + System.currentTimeMillis() + ".jpg");
                    java.io.FileOutputStream fo = new java.io.FileOutputStream(f);
                    out.compress(Bitmap.CompressFormat.JPEG, 95, fo);
                    fo.close();
                    made = Uri.fromFile(f);
                } catch (Throwable t) {
                    made = null;
                }
                final Uri uri = made;
                ui.post(new Runnable() {
                    public void run() {
                        if (uri == null) {
                            Ui.toast(EditorActivity.this, "Could not prepare the edited copy");
                            return;
                        }
                        launchOther(upscale, uri);
                    }
                });
            }
        }).start();
    }

    /** Temporaries older than an hour are removed, so the cache cannot grow without limit. */
    private void clearOldTemps(java.io.File dir) {
        try {
            java.io.File[] files = dir.listFiles();
            if (files == null) return;
            long now = System.currentTimeMillis();
            for (java.io.File f : files) if (now - f.lastModified() > 60L * 60L * 1000L) f.delete();
        } catch (Throwable ignored) { }
    }

    private void launchOther(boolean upscale, Uri uri) {
        MediaItem m = new MediaItem();
        m.uri = uri;
        m.name = "This photo";
        java.util.List<MediaItem> one = new java.util.ArrayList<MediaItem>();
        one.add(m);
        if (upscale) {
            UpscaleActivity.ITEMS = one;
            startActivity(new Intent(this, UpscaleActivity.class));
        } else {
            CompressActivity.ITEMS = one;
            startActivity(new Intent(this, CompressActivity.class));
        }
    }

    // ---------- saving ----------

    private boolean saving = false;
    /** Once a copy is saved, backing out is not "discarding an edit" any more. */
    private boolean savedOnce = false;

    private void save() {
        if (original == null) return;
        if (saving) return;   // a second tap must not start a second full-size render
        saving = true;
        spinner.setVisibility(View.VISIBLE);
        final EditorOps.State snap = state.copy();
        final List<MarkupView.Stroke> strokes = markup.copyStrokes();
        final String tv = textValue;
        final int tc = textColor;
        final float ts = textSizeFrac, tr = textRotation;
        final float tcx = textOverlay.getCx(), tcy = textOverlay.getCy();
        final boolean textOn = textOverlay.getVisibility() == View.VISIBLE && tv.trim().length() > 0;
        new Thread(new Runnable() {
            public void run() {
                Bitmap out = null;
                android.net.Uri saved = null;
                String err = null;
                try {
                    Bitmap rendered = EditorOps.render(original, snap, 2400);
                    out = Bitmap.createBitmap(rendered.getWidth(), rendered.getHeight(), Bitmap.Config.ARGB_8888);
                    Canvas c = new Canvas(out);
                    c.drawBitmap(rendered, 0, 0, new Paint(Paint.FILTER_BITMAP_FLAG));
                    MarkupView.drawOnto(c, out.getWidth(), out.getHeight(), strokes);
                    if (textOn) {
                        TextOverlayView.drawOnto(c, out.getWidth(), out.getHeight(), tv, tc, ts, tcx, tcy, tr);
                    }
                    saved = Save.bitmap(EditorActivity.this, out, "Memoria_" + Save.stamp() + ".jpg");
                    if (saved == null) {
                        err = "Could not save. Check storage space.";
                    }
                } catch (OutOfMemoryError e) {
                    err = "Photo too large to save";
                } catch (Throwable t) {
                    err = "Could not save this photo";
                }
                final String msg = err;
                final String where = saved == null ? null : saved.toString();
                ui.post(new Runnable() {
                    public void run() {
                        saving = false;
                        spinner.setVisibility(View.GONE);
                        if (msg != null) { Ui.toast(EditorActivity.this, msg); return; }
                        MediaRepo.NEEDS_RELOAD = true;
                        savedOnce = true;
                        SavedBar.show(EditorActivity.this, "Saved a copy", where);
                    }
                });
            }
        }).start();
    }

    /** Back must not silently throw away an edit. */
    @Override
    public void onBackPressed() {
        boolean edited = !savedOnce && (!state.isNeutral() || !markup.isEmpty()
                || (textOverlay.getVisibility() == View.VISIBLE && textValue.trim().length() > 0));
        if (!edited) { super.onBackPressed(); return; }
        new AlertDialog.Builder(this)
                .setTitle("Discard this edit?")
                .setMessage("Nothing has been saved as a copy yet.")
                .setNegativeButton("Keep editing", null)
                .setPositiveButton("Discard", new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int w) { finish(); }
                }).show();
    }

    @Override
    protected void onDestroy() {
        try { if (preview != null && preview != original) preview.recycle(); } catch (Throwable ignored) { }
        super.onDestroy();
    }
}
