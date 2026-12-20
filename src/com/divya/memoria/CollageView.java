package com.divya.memoria;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/** Draws the collage: same code path for the on-screen preview and the saved file. */
public class CollageView extends View {

    public static final int LAYOUT_GRID = 0;
    public static final int LAYOUT_SPLIT_V = 1;
    public static final int LAYOUT_SPLIT_H = 2;
    public static final int LAYOUT_STRIP = 3;

    /**
     * The four fixed shapes, as normalised cells. The four adaptive layouts above take any number
     * of photos; these four are drawn arrangements, so a photo past the last cell is left out.
     */
    public static final int TEMPLATE_BIG_LEFT = 4;
    public static final int TEMPLATE_WIDE_TOP = 5;
    public static final int TEMPLATE_TWO_OVER_ONE = 6;
    public static final int TEMPLATE_FIVE = 7;

    private static final float[][][] SHAPES = {
            null, null, null, null,
            {{0f, 0f, 0.62f, 1f}, {0.62f, 0f, 1f, 0.5f}, {0.62f, 0.5f, 1f, 1f}},
            {{0f, 0f, 1f, 0.55f}, {0f, 0.55f, 0.34f, 1f}, {0.34f, 0.55f, 0.67f, 1f}, {0.67f, 0.55f, 1f, 1f}},
            {{0f, 0f, 0.5f, 0.55f}, {0.5f, 0f, 1f, 0.55f}, {0f, 0.55f, 1f, 1f}},
            {{0f, 0f, 0.5f, 0.5f}, {0.5f, 0f, 1f, 0.5f}, {0f, 0.5f, 0.34f, 1f}, {0.34f, 0.5f, 0.67f, 1f}, {0.67f, 0.5f, 1f, 1f}}
    };

    public static final String[] TEMPLATE_NAMES = {
            "Grid", "Split", "Rows", "Strip", "Big left", "Wide top", "Two over one", "Five"
    };

    /** How many photos this arrangement can hold. The four adaptive ones take any number. */
    public static int cellCount(int template) {
        float[][] shape = template >= 0 && template < SHAPES.length ? SHAPES[template] : null;
        return shape == null ? 0 : shape.length;
    }

    public static boolean isFixed(int template) { return cellCount(template) > 0; }

    public static final int BG_SURFACE = 0;
    public static final int BG_WHITE = 1;
    public static final int BG_BLACK = 2;
    public static final int BG_GRADIENT = 3;

    private final List<Bitmap> bitmaps = new ArrayList<Bitmap>();
    private int layout = LAYOUT_GRID;
    private int bg = BG_SURFACE;
    /**
     * Fit shows the whole photo inside its cell and lets the background show around it; Fill crops
     * to the cell. Fit is the default: a collage that cuts someone's face is not a collage he asked
     * for. Never a stretch - both modes keep the photo's own aspect ratio.
     */
    private boolean fit = true;
    private float spacingDp = 6f;
    private float radiusDp = 12f;
    private int ratioW = 1, ratioH = 1;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Path clip = new Path();
    private final RectF cell = new RectF();

    public CollageView(Context c) { super(c); }

    public void setBitmaps(List<Bitmap> list) {
        bitmaps.clear();
        bitmaps.addAll(list);
        invalidate();
    }

    public void setLayout(int l) { layout = l; framesDirty = true; invalidate(); }

    /** Template 0-3 are the adaptive layouts; 4-7 are the fixed shapes. */
    public void setTemplate(int t) { layout = t; framesDirty = true; invalidate(); }

    public int template() { return layout; }
    public void setBackground(int b) { bg = b; invalidate(); }
    public void setFit(boolean f) { fit = f; invalidate(); }
    public boolean isFit() { return fit; }
    public void setSpacing(float dp) { spacingDp = dp; invalidate(); }
    public void setRadius(float dp) { radiusDp = dp; invalidate(); }
    public void setRatio(int w, int h) { ratioW = w; ratioH = h; framesDirty = true; requestLayout(); invalidate(); }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        int h = (int) (w * (float) ratioH / (float) ratioW);
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        drawCollage(canvas, getWidth(), getHeight());
    }

    public Bitmap render(int outW) {
        int outH = (int) (outW * (float) ratioH / (float) ratioW);
        Bitmap out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        drawCollage(c, outW, outH);
        return out;
    }

    private void drawCollage(Canvas canvas, int w, int h) {
        float density = getResources().getDisplayMetrics().density;
        float spacing = spacingDp * density * (w / 1080f);
        float radius = radiusDp * density * (w / 1080f);

        // every background is drawn opaque here, because the same canvas becomes a JPEG and a
        // JPEG has no alpha: a translucent colour would be saved as whatever the encoder does with
        // the premultiplied pixels, not as what the screen showed.
        if (bg == BG_WHITE) canvas.drawColor(Color.WHITE);
        else if (bg == BG_BLACK) canvas.drawColor(Color.BLACK);
        else if (bg == BG_GRADIENT) {
            paint.setShader(new LinearGradient(0, 0, w, h, opaque(Ui.ACCENT), opaque(Ui.ACCENT2), Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, w, h, paint);
            paint.setShader(null);
        } else canvas.drawColor(opaque(Ui.SURFACE_SOLID));   // the glass colour laid on the theme, flat

        int n = bitmaps.size();
        if (n == 0) return;
        // the same cellRect() the Fit hint measures with, so a percentage it prints is the
        // percentage this loop draws
        lastSpacing = spacing;
        if (framesDirty) rebaseFrames(w, h, spacing);
        int count = cellCountAt(layout, n);
        for (int i = 0; i < count; i++) {
            cellRect(layout, n, i, w, h, spacing, cell);
            drawCell(canvas, bitmaps.get(i), cell, radius, i);
        }
    }

    private static int opaque(int c) { return 0xFF000000 | (c & 0x00FFFFFF); }

    /** How many cells a template draws when it holds n photos. */
    public static int cellCountAt(int template, int n) {
        float[][] shape = template >= 0 && template < SHAPES.length ? SHAPES[template] : null;
        return shape == null ? n : Math.min(shape.length, n);
    }

    /**
     * One cell, placed exactly as the collage draws it. This is the only definition of the
     * geometry: drawCollage draws from it and the Fit hint measures from it.
     */
    public static void cellRect(int template, int n, int index, float w, float h, float spacing, RectF out) {
        float[][] shape = template >= 0 && template < SHAPES.length ? SHAPES[template] : null;
        if (shape != null) {
            // a drawn arrangement: each cell is placed by its own normalised rect, so the gaps are
            // even everywhere and the shape survives any canvas ratio
            float half = spacing / 2f;
            float[] r = shape[Math.max(0, Math.min(index, shape.length - 1))];
            out.set(r[0] * w + half, r[1] * h + half, r[2] * w - half, r[3] * h - half);
            return;
        }
        int cols, rows;
        if (template == LAYOUT_STRIP) { cols = n; rows = 1; }
        else if (template == LAYOUT_SPLIT_V) { cols = Math.min(2, n); rows = (n + cols - 1) / cols; }
        else if (template == LAYOUT_SPLIT_H) { rows = Math.min(2, n); cols = (n + rows - 1) / rows; }
        else {
            cols = (int) Math.ceil(Math.sqrt(n));
            rows = (int) Math.ceil(n / (float) cols);
        }
        float ch = (h - spacing * (rows + 1)) / rows;
        int r = index / cols, c = index % cols;
        // a short last row spreads across the whole width, so no photo count leaves a hole
        int inRow = Math.min(cols, n - r * cols);
        if (inRow < 1) inRow = 1;
        float cw = (w - spacing * (inRow + 1)) / inRow;
        float left = spacing + c * (cw + spacing);
        float top = spacing + r * (ch + spacing);
        out.set(left, top, left + cw, top + ch);
    }

    /** The share of a cell a photo fills when it is fitted whole. Aspect ratio, never area. */
    public static float fitShare(RectF cell, float aspect) {
        if (cell.width() <= 0 || cell.height() <= 0 || aspect <= 0) return 0f;
        float r = cell.width() / cell.height();
        return Math.min(r / aspect, aspect / r);
    }

    /**
     * The worst cell of a template for these photos, fitted: what the emptiest cell keeps of
     * itself. 0 when the template would drop a photo, because then it is not a candidate.
     */
    public static float worstShare(int template, int n, float[] aspects, float w, float h, float spacing) {
        if (n <= 0 || aspects == null || aspects.length < n) return 0f;
        int count = cellCountAt(template, n);
        if (count < n) return 0f;
        float worst = 1f;
        RectF r = new RectF();
        for (int i = 0; i < count; i++) {
            cellRect(template, n, i, w, h, spacing, r);
            float s = fitShare(r, aspects[i]);
            if (s < worst) worst = s;
        }
        return worst;
    }

    /**
     * The one other template worth suggesting, or -1 when nothing is clearly better. A tie keeps
     * the lower index, so there is a single answer and never a menu.
     */
    public static int betterTemplate(int current, int n, float[] aspects, float w, float h, float spacing) {
        float now = worstShare(current, n, aspects, w, h, spacing);
        int best = -1;
        float bestShare = now + 0.05f;
        for (int t = 0; t < TEMPLATE_NAMES.length; t++) {
            if (t == current) continue;
            // a drawn arrangement is designed for its own cell count; using two of its five cells
            // scores well per cell and leaves half the canvas empty, so it is never suggested
            int cells = cellCount(t);
            if (cells > 0 && cells != n) continue;
            float s = worstShare(t, n, aspects, w, h, spacing);
            if (s > bestShare) { bestShare = s; best = t; }
        }
        return best;
    }

    private final RectF box = new RectF();

    /** 0 = follow the global Fit/Fill, 1 = the whole photo fitted, 2 = the crop rect he set. */
    private final int[] frameKind = new int[9];
    private final float[] frameRect = new float[9 * 4];
    private boolean framesDirty = false;
    private float lastSpacing = 18f;

    public void setFraming(int i, boolean whole, float[] rect) {
        if (i < 0 || i >= frameKind.length) return;
        if (whole || rect == null) {
            frameKind[i] = 1;                                  // the whole photo, for this cell
        } else {
            frameKind[i] = 2;
            System.arraycopy(rect, 0, frameRect, i * 4, 4);
        }
        invalidate();
    }

    public void clearFraming(int i) {
        if (i >= 0 && i < frameKind.length) { frameKind[i] = 0; invalidate(); }
    }

    public int framingKind(int i) { return i >= 0 && i < frameKind.length ? frameKind[i] : 0; }

    public float[] framingRect(int i) {
        if (i < 0 || i >= frameKind.length) return null;
        return new float[]{frameRect[i * 4], frameRect[i * 4 + 1], frameRect[i * 4 + 2], frameRect[i * 4 + 3]};
    }

    /** What this cell shows right now, as a rect of the photo, or null when it shows all of it. */
    public float[] shownFrame(int i) {
        if (i < 0 || i >= bitmaps.size()) return null;
        if (frameKind[i] == 2) return framingRect(i);
        if (frameKind[i] == 1 || fit) return null;
        Bitmap b = bitmaps.get(i);
        if (b == null) return null;
        float cellAspect = cellAspect(i);
        float a = b.getWidth() / (float) b.getHeight();
        float nw = 1f, nh = 1f, x0 = 0f, y0 = 0f;
        if (a > cellAspect) { nw = cellAspect / a; x0 = (1f - nw) / 2f; }
        else { nh = a / cellAspect; y0 = (1f - nh) / 2f; }
        return new float[]{x0, y0, x0 + nw, y0 + nh};
    }

    public float cellAspect(int i) {
        int n = bitmaps.size();
        if (n < 1) return 1f;
        RectF r = new RectF();
        cellRect(layout, n, Math.max(0, Math.min(i, n - 1)),
                getWidth() > 0 ? getWidth() : 1080f, getHeight() > 0 ? getHeight() : 1080f, lastSpacing, r);
        return r.height() <= 0 ? 1f : r.width() / r.height();
    }

    /**
     * A framing set for one shape is trimmed to fit another: never stretched, never dropped.
     * Returns how many cells lost more than 40% of what he framed, so the screen can say so
     * instead of quietly cutting his crop down to a sliver.
     */
    public int rebaseFrames(float w, float h, float spacing) {
        int n = bitmaps.size();
        framesDirty = false;
        int lost = 0;
        if (n == 0) return 0;
        int count = cellCountAt(layout, n);
        RectF r = new RectF();
        for (int i = 0; i < count && i < frameKind.length; i++) {
            if (frameKind[i] != 2) continue;
            Bitmap b = bitmaps.get(i);
            if (b == null) continue;
            cellRect(layout, n, i, w, h, spacing, r);
            int o = i * 4;
            float before = (frameRect[o + 2] - frameRect[o]) * (frameRect[o + 3] - frameRect[o + 1]);
            adapt(frameRect, i, b.getWidth() / (float) b.getHeight(), r.width() / r.height());
            float after = (frameRect[o + 2] - frameRect[o]) * (frameRect[o + 3] - frameRect[o + 1]);
            if (before > 0 && after < before * 0.6f) lost++;
        }
        return lost;
    }

    /** Runs the trim now, at the size the preview actually is, so the screen can report the loss. */
    public int rebaseNow() {
        int n = bitmaps.size();
        if (n == 0) return 0;
        float w = getWidth() > 0 ? getWidth() : 1080f;
        float h = getHeight() > 0 ? getHeight() : 1080f;
        float spacing = spacingDp * getResources().getDisplayMetrics().density * (w / 1080f);
        return rebaseFrames(w, h, spacing);
    }

    /** Trims a stored rect to a new cell shape about its centre, then keeps it inside the photo. */
    private static void adapt(float[] rects, int i, float photoAspect, float cellAspect) {
        if (photoAspect <= 0 || cellAspect <= 0) return;
        int o = i * 4;
        float x0 = rects[o], y0 = rects[o + 1], x1 = rects[o + 2], y1 = rects[o + 3];
        float w = x1 - x0, h = y1 - y0;
        if (w <= 0 || h <= 0) return;
        float cur = (w * photoAspect) / h;
        if (cur > cellAspect) {
            float nw = cellAspect * h / photoAspect;
            float c = (x0 + x1) / 2f;
            x0 = c - nw / 2f; x1 = c + nw / 2f;
        } else {
            float nh = w * photoAspect / cellAspect;
            float c = (y0 + y1) / 2f;
            y0 = c - nh / 2f; y1 = c + nh / 2f;
        }
        if (x0 < 0f) { x1 -= x0; x0 = 0f; }
        if (y0 < 0f) { y1 -= y0; y0 = 0f; }
        if (x1 > 1f) { x0 -= (x1 - 1f); x1 = 1f; }
        if (y1 > 1f) { y0 -= (y1 - 1f); y1 = 1f; }
        rects[o] = Math.max(0f, x0);
        rects[o + 1] = Math.max(0f, y0);
        rects[o + 2] = Math.min(1f, x1);
        rects[o + 3] = Math.min(1f, y1);
    }

    /** Tapping a cell opens it for adjusting: the point decides which cell, by the drawn cells. */
    public interface CellTap { void onCellTap(int index); }
    private CellTap cellTap;
    private float downX, downY;
    private boolean tapping = false;

    public void setOnCellTap(CellTap l) { cellTap = l; }

    public int cellAt(float x, float y) {
        int n = bitmaps.size();
        if (n < 1) return -1;
        RectF r = new RectF();
        int count = cellCountAt(layout, n);
        for (int i = 0; i < count; i++) {
            cellRect(layout, n, i, getWidth(), getHeight(), lastSpacing, r);
            if (r.contains(x, y)) return i;
        }
        return -1;
    }

    @Override
    public boolean onTouchEvent(android.view.MotionEvent e) {
        switch (e.getActionMasked()) {
            case android.view.MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                tapping = true;
                // the page may still scroll: a drag here becomes its scroll, not a tap
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                return true;
            case android.view.MotionEvent.ACTION_MOVE:
                if (Math.abs(e.getX() - downX) > Ui.dp(getContext(), 10)
                        || Math.abs(e.getY() - downY) > Ui.dp(getContext(), 10)) tapping = false;
                return true;
            case android.view.MotionEvent.ACTION_UP:
                if (tapping && cellTap != null) {
                    int i = cellAt(e.getX(), e.getY());
                    if (i >= 0) cellTap.onCellTap(i);
                }
                tapping = false;
                return true;
            case android.view.MotionEvent.ACTION_CANCEL:
                tapping = false;
                return true;
        }
        return super.onTouchEvent(e);
    }

    private void drawCell(Canvas canvas, Bitmap bmp, RectF dst, float radius, int index) {
        if (bmp == null) return;
        android.graphics.Rect src;
        int kind = index >= 0 && index < frameKind.length ? frameKind[index] : 0;
        if (kind == 2) {
            // his own framing: exactly that part of the photo, filling the cell
            float[] f = framingRect(index);
            box.set(dst);
            int l = (int) (f[0] * bmp.getWidth()), t = (int) (f[1] * bmp.getHeight());
            int rr = (int) Math.ceil(f[2] * bmp.getWidth()), bb = (int) Math.ceil(f[3] * bmp.getHeight());
            src = new android.graphics.Rect(l, t, Math.max(l + 1, rr), Math.max(t + 1, bb));
        } else if (kind == 1 || fit) {
            // contain: the smaller of the two scales, so the whole frame lands inside the cell and
            // the rest of the cell stays background. Aspect ratio is never touched.
            float s = Math.min(dst.width() / bmp.getWidth(), dst.height() / bmp.getHeight());
            float fw = bmp.getWidth() * s, fh = bmp.getHeight() * s;
            float left = dst.left + (dst.width() - fw) / 2f;
            float top = dst.top + (dst.height() - fh) / 2f;
            box.set(left, top, left + fw, top + fh);
            src = new android.graphics.Rect(0, 0, bmp.getWidth(), bmp.getHeight());
        } else {
            // fill: the larger scale, centred, so the cell is covered edge to edge and the overflow
            // is trimmed equally on both sides
            box.set(dst);
            float scale = Math.max(dst.width() / bmp.getWidth(), dst.height() / bmp.getHeight());
            float sw = dst.width() / scale, sh = dst.height() / scale;
            float sx = (bmp.getWidth() - sw) / 2f, sy = (bmp.getHeight() - sh) / 2f;
            src = new android.graphics.Rect((int) sx, (int) sy, (int) (sx + sw), (int) (sy + sh));
        }
        // a fitted photo can be shorter than the corner radius, so the radius follows the photo
        float rad = Math.min(radius, Math.min(box.width(), box.height()) / 2f);
        android.graphics.Rect dstI = new android.graphics.Rect((int) box.left, (int) box.top,
                (int) (box.right + 0.5f), (int) (box.bottom + 0.5f));
        clip.reset();
        clip.addRoundRect(box, rad, rad, Path.Direction.CW);
        canvas.save();
        canvas.clipPath(clip);
        canvas.drawBitmap(bmp, src, dstI, paint);
        canvas.restore();
    }
}
