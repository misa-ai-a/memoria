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

    public void setLayout(int l) { layout = l; invalidate(); }

    /** Template 0-3 are the adaptive layouts; 4-7 are the fixed shapes. */
    public void setTemplate(int t) { layout = t; invalidate(); }

    public int template() { return layout; }
    public void setBackground(int b) { bg = b; invalidate(); }
    public void setFit(boolean f) { fit = f; invalidate(); }
    public boolean isFit() { return fit; }
    public void setSpacing(float dp) { spacingDp = dp; invalidate(); }
    public void setRadius(float dp) { radiusDp = dp; invalidate(); }
    public void setRatio(int w, int h) { ratioW = w; ratioH = h; requestLayout(); invalidate(); }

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

        if (bg == BG_WHITE) canvas.drawColor(Color.WHITE);
        else if (bg == BG_BLACK) canvas.drawColor(Color.BLACK);
        else if (bg == BG_GRADIENT) {
            paint.setShader(new LinearGradient(0, 0, w, h, Ui.ACCENT, Ui.ACCENT2, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, w, h, paint);
            paint.setShader(null);
        } else canvas.drawColor(Ui.SURFACE);

        int n = bitmaps.size();
        if (n == 0) return;
        float[][] shape = layout >= 0 && layout < SHAPES.length ? SHAPES[layout] : null;
        if (shape != null) {
            // a drawn arrangement: each cell is placed by its own normalised rect, so the gaps are
            // even everywhere and the shape survives any canvas ratio
            float half = spacing / 2f;
            for (int i = 0; i < shape.length && i < n; i++) {
                float[] r = shape[i];
                cell.set(r[0] * w + half, r[1] * h + half, r[2] * w - half, r[3] * h - half);
                drawCell(canvas, bitmaps.get(i), cell, radius);
            }
            return;
        }
        int cols, rows;
        if (layout == LAYOUT_STRIP) { cols = n; rows = 1; }
        else if (layout == LAYOUT_SPLIT_V) { cols = 2; rows = (n + 1) / 2; }
        else if (layout == LAYOUT_SPLIT_H) { rows = 2; cols = (n + 1) / 2; }
        else {
            cols = (int) Math.ceil(Math.sqrt(n));
            rows = (int) Math.ceil(n / (float) cols);
        }
        float cw = (w - spacing * (cols + 1)) / cols;
        float ch = (h - spacing * (rows + 1)) / rows;
        for (int i = 0; i < n; i++) {
            int r = i / cols, c = i % cols;
            float left = spacing + c * (cw + spacing);
            float top = spacing + r * (ch + spacing);
            cell.set(left, top, left + cw, top + ch);
            drawCell(canvas, bitmaps.get(i), cell, radius);
        }
    }

    private final RectF box = new RectF();

    private void drawCell(Canvas canvas, Bitmap bmp, RectF dst, float radius) {
        if (bmp == null) return;
        android.graphics.Rect src;
        if (fit) {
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
