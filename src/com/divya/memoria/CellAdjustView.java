package com.divya.memoria;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

/**
 * One photo inside one cell: pinch to zoom, drag to place it, and the cell's edges are drawn as
 * the crop window so he can see exactly what will be kept. Two states only - the whole photo,
 * letterboxed the way Fit shows it, or a framing that covers the cell. Nothing is ever stretched.
 */
public class CellAdjustView extends View {

    private static final float MAX_ZOOM = 8f;

    private final Bitmap bmp;
    private final float cellAspect;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint scrim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF window = new RectF();
    private final RectF dest = new RectF();

    /** 1 = the photo exactly covers the window; below that we are showing the whole photo. */
    private float zoom = 1f;
    /** the point of the photo that sits at the centre of the window, 0..1 */
    private float cx = 0.5f, cy = 0.5f;
    /** the whole photo, letterboxed inside the window: what Fit shows and what Reset returns to */
    private boolean whole = true;
    private float fitZoom = 1f;

    private final ScaleGestureDetector scaleDetector;
    private float lastX, lastY;
    private boolean dragging = false;

    public CellAdjustView(Context c, Bitmap b, float cellAspect) {
        super(c);
        this.bmp = b;
        this.cellAspect = cellAspect <= 0 ? 1f : cellAspect;
        scrim.setColor(0xC8000000);
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(Ui.dp(c, 2));
        rim.setColor(Ui.ACCENT);
        scaleDetector = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector d) { return applyScale(d.getScaleFactor(), d.getFocusX(), d.getFocusY()); }
        });
        setLayerType(View.LAYER_TYPE_SOFTWARE, null);   // the scrim is plain rects, but keep it cheap and predictable
    }

    public boolean isWhole() { return whole; }

    /** Opens on a framing he already has, so Done without a touch changes nothing. */
    public void setFraming(float[] rect) {
        if (rect == null) { resetToWhole(); return; }
        whole = false;
        zoom = 1f;
        cx = (rect[0] + rect[2]) / 2f;
        cy = (rect[1] + rect[3]) / 2f;
        invalidate();
    }

    /** The part of the photo that will be kept, or null when the whole photo is shown. */
    public float[] visibleRect() {
        if (whole || bmp == null) return null;
        float s = drawScale();
        float dw = bmp.getWidth() * s, dh = bmp.getHeight() * s;
        float hw = window.width() / 2f / dw, hh = window.height() / 2f / dh;
        float x0 = cx - hw, x1 = cx + hw, y0 = cy - hh, y1 = cy + hh;
        if (x0 <= 0f && y0 <= 0f && x1 >= 1f && y1 >= 1f) return null;   // it is the whole photo after all
        return new float[]{clamp01(x0), clamp01(y0), clamp01(x1), clamp01(y1)};
    }

    public void resetToWhole() {
        whole = true;
        zoom = fitZoom;
        cx = 0.5f;
        cy = 0.5f;
        invalidate();
    }

    private static float clamp01(float v) { return v < 0f ? 0f : (v > 1f ? 1f : v); }

    private float drawScale() {
        if (bmp == null) return 1f;
        float cover = Math.max(window.width() / bmp.getWidth(), window.height() / bmp.getHeight());
        return cover * zoom;
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        // the window is the cell: its shape, as large as will fit
        float availW = Math.max(1, w - getPaddingLeft() - getPaddingRight());
        float availH = Math.max(1, h - getPaddingTop() - getPaddingBottom());
        float ww = availW, wh = ww / cellAspect;
        if (wh > availH) { wh = availH; ww = wh * cellAspect; }
        float left = getPaddingLeft() + (availW - ww) / 2f;
        float top = getPaddingTop() + (availH - wh) / 2f;
        window.set(left, top, left + ww, top + wh);
        if (bmp != null) {
            float cover = Math.max(window.width() / bmp.getWidth(), window.height() / bmp.getHeight());
            float fit = Math.min(window.width() / bmp.getWidth(), window.height() / bmp.getHeight());
            fitZoom = fit / cover;
        }
        if (whole) zoom = fitZoom;
    }

    @Override
    protected void onDraw(Canvas cv) {
        if (bmp == null || window.width() <= 0) return;
        float s = drawScale();
        float dw = bmp.getWidth() * s, dh = bmp.getHeight() * s;
        clampCentre(dw, dh);
        dest.set(window.centerX() - cx * dw, window.centerY() - cy * dh,
                window.centerX() + (1f - cx) * dw, window.centerY() + (1f - cy) * dh);
        cv.drawBitmap(bmp, null, dest, paint);
        // everything outside the cell is dimmed, so the crop edge is the only bright thing
        cv.drawRect(0, 0, getWidth(), window.top, scrim);
        cv.drawRect(0, window.bottom, getWidth(), getHeight(), scrim);
        cv.drawRect(0, window.top, window.left, window.bottom, scrim);
        cv.drawRect(window.right, window.top, getWidth(), window.bottom, scrim);
        cv.drawRect(window, rim);
    }

    /** A photo smaller than the window in a direction sits centred; otherwise it cannot show a gap. */
    private void clampCentre(float dw, float dh) {
        if (dw <= window.width()) cx = 0.5f;
        else {
            float hw = window.width() / 2f / dw;
            cx = Math.max(hw, Math.min(1f - hw, cx));
        }
        if (dh <= window.height()) cy = 0.5f;
        else {
            float hh = window.height() / 2f / dh;
            cy = Math.max(hh, Math.min(1f - hh, cy));
        }
    }

    private boolean applyScale(float factor, float focusX, float focusY) {
        if (bmp == null || window.width() <= 0) return false;
        float old = drawScale();
        float nz = zoom * factor;
        if (whole) {
            if (factor <= 1f) return true;          // already showing everything
            whole = false;
            zoom = 1f;                              // from the whole photo straight to a full cover
        } else if (nz < 0.95f) {
            resetToWhole();                         // pinching out past the cover returns the whole photo
            return true;
        } else {
            zoom = Math.max(1f, Math.min(MAX_ZOOM, nz));
        }
        // keep the photo point under his fingers where it was, so the zoom feels anchored
        float dw0 = bmp.getWidth() * old, dh0 = bmp.getHeight() * old;
        float ux = cx + (focusX - window.centerX()) / dw0;
        float uy = cy + (focusY - window.centerY()) / dh0;
        float s = drawScale();
        float dw = bmp.getWidth() * s, dh = bmp.getHeight() * s;
        cx = ux - (focusX - window.centerX()) / dw;
        cy = uy - (focusY - window.centerY()) / dh;
        clampCentre(dw, dh);
        invalidate();
        return true;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        scaleDetector.onTouchEvent(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                lastX = e.getX();
                lastY = e.getY();
                dragging = true;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (dragging && !scaleDetector.isInProgress() && !whole) {
                    float s = drawScale();
                    float dw = bmp.getWidth() * s, dh = bmp.getHeight() * s;
                    cx -= (e.getX() - lastX) / dw;
                    cy -= (e.getY() - lastY) / dh;
                    clampCentre(dw, dh);
                    invalidate();
                }
                lastX = e.getX();
                lastY = e.getY();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                return true;
        }
        return true;
    }
}
