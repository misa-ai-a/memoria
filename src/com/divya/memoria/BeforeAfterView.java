package com.divya.memoria;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

/**
 * One photo, split down the middle: the untouched side on the left, the result on the right, with
 * a divider the finger can drag. Both sides are decoded from actual files, so what moves under the
 * divider is what the save will produce.
 *
 * The two labels describe what is on each side for the operation using it, and the handle's centre
 * reaches the image edges, so 0% and 100% are both reachable.
 */
public class BeforeAfterView extends View {

    private Bitmap before, after;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handle = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelBg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arrow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF imageRect = new RectF();
    private final Rect srcRect = new Rect();
    private float fraction = 0.5f;
    private float zoom = 1f, panX = 0f, panY = 0f;
    private boolean zoomEnabled = false;
    private boolean pinching;
    private float lastFocusX, lastFocusY;
    private ScaleGestureDetector scaler;
    private String labelBefore = "Original";
    private String labelAfter = "Compressed";
    private boolean dragging;
    private float radius;

    public BeforeAfterView(Context c) {
        super(c);
        line.setColor(0xFFFFFFFF);
        line.setStrokeWidth(Ui.dp(c, 2));
        handle.setColor(0xFFFFFFFF);
        labelBg.setColor(0xB3000000);
        labelText.setColor(0xFFFFFFFF);
        labelText.setTextSize(Ui.dp(c, 10.5f));
        labelText.setFakeBoldText(true);
        arrow.setColor(0xFF141418);
        arrow.setStyle(Paint.Style.STROKE);
        arrow.setStrokeWidth(Ui.dp(c, 1.6f));
        arrow.setStrokeCap(Paint.Cap.ROUND);
        radius = Ui.dp(c, 15);
        scaler = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector d) {
                float next = Math.max(1f, Math.min(8f, zoom * d.getScaleFactor()));
                zoom = next;
                clampPan();
                invalidate();
                return true;
            }
        });
    }

    /** Two fingers to zoom and pan, for judging detail at actual pixels. Off by default. */
    public void setZoomEnabled(boolean on) {
        zoomEnabled = on;
        if (!on) { zoom = 1f; panX = 0f; panY = 0f; }
        invalidate();
    }

    public void resetZoom() { zoom = 1f; panX = 0f; panY = 0f; clampPan(); invalidate(); }

    /** The words for the two sides: Original/Compressed in Compress, Original/Upscaled in Upscale. */
    public void setLabels(String before, String after) {
        labelBefore = before == null ? "" : before;
        labelAfter = after == null ? "" : after;
        invalidate();
    }

    public void setBefore(Bitmap b) { before = b; invalidate(); }

    public void setAfter(Bitmap b) { after = b; invalidate(); }

    /** Both sides at once, so the split can never show one item next to another. */
    public void setBoth(Bitmap b, Bitmap a) { before = b; after = a; invalidate(); }

    public void clear() { before = null; after = null; invalidate(); }

    private RectF fit() {
        float w = getWidth(), h = getHeight();
        float bw = before != null ? before.getWidth() : 1, bh = before != null ? before.getHeight() : 1;
        float aspect = bw / bh;
        float iw, ih;
        if (w / h > aspect) { ih = h; iw = h * aspect; } else { iw = w; ih = w / aspect; }
        imageRect.set((w - iw) / 2f, (h - ih) / 2f, (w + iw) / 2f, (h + ih) / 2f);
        return imageRect;
    }

    /** Where the photo is drawn: the fitted rect, zoomed about its centre and panned. */
    private RectF displayRect() {
        RectF r = new RectF(imageRect);
        float cx = r.centerX(), cy = r.centerY();
        float w = r.width() * zoom, h = r.height() * zoom;
        float left = cx - w / 2f + panX, top = cy - h / 2f + panY;
        return new RectF(left, top, left + w, top + h);
    }

    private void clampPan() {
        if (imageRect.width() <= 0) return;
        float w = imageRect.width() * zoom, h = imageRect.height() * zoom;
        float vw = getWidth(), vh = getHeight();
        if (w <= vw) panX = 0f;
        else {
            float maxX = (w - vw) / 2f;
            panX = Math.max(-maxX, Math.min(maxX, panX));
        }
        if (h <= vh) panY = 0f;
        else {
            float maxY = (h - vh) / 2f;
            panY = Math.max(-maxY, Math.min(maxY, panY));
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        RectF r = fit();
        if (before == null) {
            c.drawColor(Ui.SURFACE2);
            return;
        }
        srcRect.set(0, 0, before.getWidth(), before.getHeight());
        RectF d = displayRect();
        // the result side fills the frame, then the untouched side is laid over the left part
        if (after != null) {
            Rect ar = new Rect(0, 0, after.getWidth(), after.getHeight());
            c.drawBitmap(after, ar, d, paint);
        } else {
            c.drawBitmap(before, srcRect, d, paint);
        }
        // the divider runs the full width of the photo; the handle's centre is clamped so the
        // whole circle stays inside the photo at both ends, and it stops exactly where it is let go
        // the handle's centre travels the whole photo, so both edges can actually be reached
        float x = d.left + d.width() * fraction;
        float hx = Math.max(d.left, Math.min(d.right, x));
        if (fraction > 0.001f) {
            c.save();
            c.clipRect(d.left, d.top, hx, d.bottom);
            c.drawBitmap(before, srcRect, d, paint);
            c.restore();
        }

        if (after != null) {
            c.drawLine(hx, d.top, hx, d.bottom, line);
            float hy = d.centerY();
            c.drawCircle(hx, hy, radius, handle);
            float a = Ui.dp(getContext(), 4);
            arrow.setStyle(Paint.Style.STROKE);
            c.drawLine(hx - a, hy - a * 0.9f, hx - a * 2.1f, hy, arrow);
            c.drawLine(hx - a * 2.1f, hy, hx - a, hy + a * 0.9f, arrow);
            c.drawLine(hx + a, hy - a * 0.9f, hx + a * 2.1f, hy, arrow);
            c.drawLine(hx + a * 2.1f, hy, hx + a, hy + a * 0.9f, arrow);
        }

        // a label is hidden once its side has been dragged away, instead of sitting over nothing
        float pad = Ui.dp(getContext(), 16);
        float edge = Ui.dp(getContext(), 10);
        float y = Math.max(edge, d.top + edge);
        if (labelBefore.length() > 0 && hx - d.left > labelText.measureText(labelBefore) + pad) {
            pill(c, Math.max(edge, d.left + edge), y, labelBefore);
        }
        if (labelAfter.length() > 0 && d.right - hx > labelText.measureText(labelAfter) + pad) {
            float rx = Math.min(getWidth() - edge, d.right - edge) - labelText.measureText(labelAfter) - pad;
            pill(c, rx, y, labelAfter);
        }
    }

    private void pill(Canvas c, float x, float y, String text) {
        float pad = Ui.dp(getContext(), 8);
        float w = labelText.measureText(text) + pad * 2;
        float h = Ui.dp(getContext(), 21);
        c.drawRoundRect(new RectF(x, y, x + w, y + h), h / 2f, h / 2f, labelBg);
        c.drawText(text, x + pad, y + h * 0.7f, labelText);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (zoomEnabled) {
            scaler.onTouchEvent(e);
            if (e.getPointerCount() >= 2) {
                pinching = true;
                dragging = false;
                float fx = (e.getX(0) + e.getX(1)) / 2f, fy = (e.getY(0) + e.getY(1)) / 2f;
                if (e.getActionMasked() == MotionEvent.ACTION_POINTER_DOWN) {
                    lastFocusX = fx; lastFocusY = fy;
                } else if (e.getActionMasked() == MotionEvent.ACTION_MOVE) {
                    panX += fx - lastFocusX;
                    panY += fy - lastFocusY;
                    lastFocusX = fx; lastFocusY = fy;
                    clampPan();
                    invalidate();
                }
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            }
            if (e.getActionMasked() == MotionEvent.ACTION_POINTER_UP) return true;
        }
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragging = true;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                setFraction(e.getX());
                return true;
            case MotionEvent.ACTION_MOVE:
                if (pinching) return true;
                if (dragging) { setFraction(e.getX()); return true; }
                return false;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                pinching = false;
                invalidate();   // stays exactly where it was let go
                return true;
        }
        return false;
    }

    private void setFraction(float x) {
        RectF r = fit();
        RectF d = displayRect();
        if (d.width() <= 0) return;
        fraction = Math.max(0f, Math.min(1f, (x - d.left) / d.width()));
        invalidate();
    }
}
