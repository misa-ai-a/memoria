package com.divya.memoria;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

public class CropOverlayView extends View {

    private final RectF rect = new RectF();
    private final Paint dim = new Paint();
    private final Paint border = new Paint();
    private final Paint grid = new Paint();
    private final Paint handle = new Paint();
    private float aspect = 0f;
    private int mode = 0;
    private float lastX, lastY;
    private boolean ready = false;
    private final int touch = Ui.dp(getContext(), 28);

    public CropOverlayView(Context c) {
        super(c);
        dim.setColor(0xAA000000);
        border.setColor(0xFFFFFFFF);
        border.setStyle(Paint.Style.STROKE);
        border.setStrokeWidth(Ui.dp(c, 1.5f));
        grid.setColor(0x55FFFFFF);
        grid.setStyle(Paint.Style.STROKE);
        grid.setStrokeWidth(Ui.dp(c, 1));
        handle.setColor(0xFFFFFFFF);
        handle.setStyle(Paint.Style.FILL);
    }

    public RectF cropRect() { return new RectF(rect); }

    /** Starts the box on a given area, used to line it up with the photo inside the view. */
    public void fitTo(RectF r) {
        if (r == null || r.width() < 8 || r.height() < 8) return;
        ready = true;
        aspect = 0f;
        rect.set(r);
        invalidate();
    }

    public void setAspect(float a) {
        aspect = a;
        if (a > 0 && ready) {
            float cx = rect.centerX(), cy = rect.centerY();
            float w = rect.width(), h = rect.height();
            if (w / h > a) w = h * a; else h = w / a;
            rect.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2);
            clampRect();
            invalidate();
        }
    }

    public void reset() {
        ready = true;
        rect.set(0, 0, getWidth(), getHeight());
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        if (!ready) { rect.set(0, 0, w, h); ready = true; }
        else clampRect();
    }

    private void clampRect() {
        float min = Ui.dp(getContext(), 48);
        if (rect.left < 0) rect.offset(-rect.left, 0);
        if (rect.top < 0) rect.offset(0, -rect.top);
        if (rect.right > getWidth()) rect.offset(getWidth() - rect.right, 0);
        if (rect.bottom > getHeight()) rect.offset(0, getHeight() - rect.bottom);
        if (rect.width() < min) rect.right = rect.left + min;
        if (rect.height() < min) rect.bottom = rect.top + min;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (!ready) return;
        canvas.drawRect(0, 0, getWidth(), rect.top, dim);
        canvas.drawRect(0, rect.bottom, getWidth(), getHeight(), dim);
        canvas.drawRect(0, rect.top, rect.left, rect.bottom, dim);
        canvas.drawRect(rect.right, rect.top, getWidth(), rect.bottom, dim);
        canvas.drawRect(rect, border);
        for (int i = 1; i < 3; i++) {
            float x = rect.left + rect.width() * i / 3f;
            float y = rect.top + rect.height() * i / 3f;
            canvas.drawLine(x, rect.top, x, rect.bottom, grid);
            canvas.drawLine(rect.left, y, rect.right, y, grid);
        }
        float r = Ui.dp(getContext(), 4);
        canvas.drawCircle(rect.left, rect.top, r, handle);
        canvas.drawCircle(rect.right, rect.top, r, handle);
        canvas.drawCircle(rect.left, rect.bottom, r, handle);
        canvas.drawCircle(rect.right, rect.bottom, r, handle);
    }

    private int hitTest(float x, float y) {
        if (Math.abs(x - rect.left) < touch && Math.abs(y - rect.top) < touch) return 1;
        if (Math.abs(x - rect.right) < touch && Math.abs(y - rect.top) < touch) return 2;
        if (Math.abs(x - rect.left) < touch && Math.abs(y - rect.bottom) < touch) return 3;
        if (Math.abs(x - rect.right) < touch && Math.abs(y - rect.bottom) < touch) return 4;
        if (Math.abs(x - rect.left) < touch) return 5;
        if (Math.abs(x - rect.right) < touch) return 6;
        if (Math.abs(y - rect.top) < touch) return 7;
        if (Math.abs(y - rect.bottom) < touch) return 8;
        if (rect.contains(x, y)) return 9;
        return 0;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mode = hitTest(x, y);
                lastX = x;
                lastY = y;
                return mode != 0;
            case MotionEvent.ACTION_MOVE:
                float dx = x - lastX, dy = y - lastY;
                lastX = x;
                lastY = y;
                if (mode == 0) return false;
                float min = Ui.dp(getContext(), 48);
                if (mode == 9) {
                    rect.offset(dx, dy);
                    clampRect();
                    invalidate();
                    return true;
                }
                float l = rect.left, t = rect.top, r = rect.right, b = rect.bottom;
                if (mode == 1) { l += dx; t += dy; }
                else if (mode == 2) { r += dx; t += dy; }
                else if (mode == 3) { l += dx; b += dy; }
                else if (mode == 4) { r += dx; b += dy; }
                else if (mode == 5) { l += dx; }
                else if (mode == 6) { r += dx; }
                else if (mode == 7) { t += dy; }
                else if (mode == 8) { b += dy; }
                if (r - l < min) { if (mode == 1 || mode == 3 || mode == 5) l = r - min; else r = l + min; }
                if (b - t < min) { if (mode == 1 || mode == 2 || mode == 7) t = b - min; else b = t + min; }
                if (aspect > 0) {
                    float w = r - l, h = b - t;
                    if (w / h > aspect) w = h * aspect; else h = w / aspect;
                    if (mode == 1) { l = r - w; t = b - h; }
                    else if (mode == 2) { r = l + w; t = b - h; }
                    else if (mode == 3) { l = r - w; b = t + h; }
                    else if (mode == 4) { r = l + w; b = t + h; }
                    else if (mode == 5) { l = r - w; }
                    else if (mode == 6) { r = l + w; }
                    else if (mode == 7) { t = b - h; }
                    else if (mode == 8) { b = t + h; }
                }
                rect.set(Math.max(0, l), Math.max(0, t), Math.min(getWidth(), r), Math.min(getHeight(), b));
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                mode = 0;
                return true;
        }
        return false;
    }
}
