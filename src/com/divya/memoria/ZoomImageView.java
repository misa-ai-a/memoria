package com.divya.memoria;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

public class ZoomImageView extends View {

    public interface Listener {
        void onSwipe(int direction);
        void onTap();
    }

    private Bitmap bmp;
    private final Matrix matrix = new Matrix();
    private final Matrix base = new Matrix();
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private ScaleGestureDetector scaleDetector;
    private GestureDetector gestureDetector;
    private float scale = 1f;
    private boolean scaling;
    private Listener listener;

    public ZoomImageView(Context c) {
        super(c);
        setBackgroundColor(0x00000000);   // the screen behind decides the backdrop colour
        scaleDetector = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScaleBegin(ScaleGestureDetector d) {
                scaling = true;
                return true;
            }
            @Override
            public void onScaleEnd(ScaleGestureDetector d) {
                scaling = false;
                clamp();
                invalidate();
            }
            @Override
            public boolean onScale(ScaleGestureDetector d) {
                float f = d.getScaleFactor();
                float target = scale * f;
                if (target < 1f) { f = 1f / scale; target = 1f; }
                if (target > 6f) { f = 6f / scale; target = 6f; }
                scale = target;
                matrix.postScale(f, f, d.getFocusX(), d.getFocusY());
                clamp();
                invalidate();
                return true;
            }
        });
        gestureDetector = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onScroll(MotionEvent e1, MotionEvent e2, float dx, float dy) {
                if (scale > 1.02f) {
                    matrix.postTranslate(-dx, -dy);
                    clamp();
                    invalidate();
                    return true;
                }
                return false;
            }
            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (scale > 1.02f || e1 == null) return false;
                float dx = e2.getX() - e1.getX();
                if (Math.abs(vx) > 350 && Math.abs(dx) > 40) {
                    if (listener != null) listener.onSwipe(dx < 0 ? 1 : -1);
                    return true;
                }
                return false;
            }
            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
                if (listener != null) listener.onTap();
                return true;
            }
            @Override
            public boolean onDoubleTap(MotionEvent e) {
                if (scale > 1.05f) {
                    matrix.set(base);
                    scale = 1f;
                } else {
                    matrix.postScale(2.5f, 2.5f, e.getX(), e.getY());
                    scale = 2.5f;
                    clamp();
                }
                invalidate();
                return true;
            }
        });
    }

    public void setListener(Listener l) { this.listener = l; }

    public void setBitmap(Bitmap b) {
        bmp = b;
        scale = 1f;
        fit();
        invalidate();
    }

    public boolean isZoomed() { return scale > 1.05f; }

    private void fit() {
        base.reset();
        if (bmp == null || getWidth() == 0) { matrix.set(base); return; }
        float sx = (float) getWidth() / bmp.getWidth();
        float sy = (float) getHeight() / bmp.getHeight();
        float s = Math.min(sx, sy);
        float dx = (getWidth() - bmp.getWidth() * s) / 2f;
        float dy = (getHeight() - bmp.getHeight() * s) / 2f;
        base.postScale(s, s);
        base.postTranslate(dx, dy);
        matrix.set(base);
        scale = 1f;
    }

    private void clamp() {
        if (bmp == null) return;
        RectF r = new RectF(0, 0, bmp.getWidth(), bmp.getHeight());
        matrix.mapRect(r);
        float dx = 0, dy = 0;
        if (r.width() <= getWidth()) {
            if (!scaling) dx = (getWidth() - r.width()) / 2f - r.left;
        }
        else if (r.left > 0) dx = -r.left;
        else if (r.right < getWidth()) dx = getWidth() - r.right;
        if (r.height() <= getHeight()) {
            if (!scaling) dy = (getHeight() - r.height()) / 2f - r.top;
        }
        else if (r.top > 0) dy = -r.top;
        else if (r.bottom < getHeight()) dy = getHeight() - r.bottom;
        if (dx != 0 || dy != 0) matrix.postTranslate(dx, dy);
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        fit();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (bmp == null) return;
        canvas.drawBitmap(bmp, matrix, paint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        scaleDetector.onTouchEvent(e);
        gestureDetector.onTouchEvent(e);
        return true;
    }
}
