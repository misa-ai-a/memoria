package com.divya.memoria;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/**
 * Four corner handles for perspective correction. The corners are stored normalised against the
 * photo, so the same numbers drive the preview and the saved file.
 */
public class PerspectiveView extends View {

    private final float[] q = new float[]{0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f};
    private final RectF imageRect = new RectF();
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handle = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shade = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private float aspect = 1f;
    private int dragging = -1;
    private float radius;

    public PerspectiveView(Context c) {
        super(c);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(Ui.dp(c, 1.5f));
        line.setColor(0xFFFFFFFF);
        shade.setStyle(Paint.Style.FILL);
        shade.setColor(0x66000000);
        handle.setStyle(Paint.Style.FILL);
        handle.setColor(0xFFFFFFFF);
        radius = Ui.dp(c, 11);
    }

    public void setAspect(float a) { if (a > 0.01f) aspect = a; invalidate(); }

    public void reset() {
        q[0] = 0; q[1] = 0; q[2] = 1; q[3] = 0; q[4] = 1; q[5] = 1; q[6] = 0; q[7] = 1;
        invalidate();
    }

    public float[] quad() {
        float[] out = new float[8];
        for (int i = 0; i < 8; i++) out[i] = q[i];
        return out;
    }

    public void setQuad(float[] v) {
        if (v == null || v.length < 8) { reset(); return; }
        for (int i = 0; i < 8; i++) q[i] = v[i];
        invalidate();
    }

    private RectF fit() {
        float w = getWidth(), h = getHeight();
        float iw, ih;
        if (w / h > aspect) { ih = h; iw = h * aspect; } else { iw = w; ih = w / aspect; }
        imageRect.set((w - iw) / 2f, (h - ih) / 2f, (w + iw) / 2f, (h + ih) / 2f);
        return imageRect;
    }

    @Override
    protected void onDraw(Canvas c) {
        RectF r = fit();
        path.reset();
        for (int i = 0; i < 4; i++) {
            float x = r.left + q[i * 2] * r.width();
            float y = r.top + q[i * 2 + 1] * r.height();
            if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
        }
        path.close();
        c.drawPath(path, line);
        for (int i = 0; i < 4; i++) {
            float x = r.left + q[i * 2] * r.width();
            float y = r.top + q[i * 2 + 1] * r.height();
            c.drawCircle(x, y, radius + Ui.dp(getContext(), 2), shade);
            c.drawCircle(x, y, radius, handle);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        RectF r = fit();
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragging = -1;
                float best = radius * 2.4f;
                for (int i = 0; i < 4; i++) {
                    float hx = r.left + q[i * 2] * r.width();
                    float hy = r.top + q[i * 2 + 1] * r.height();
                    float d = (float) Math.hypot(hx - x, hy - y);
                    if (d < best) { best = d; dragging = i; }
                }
                if (dragging >= 0) getParent().requestDisallowInterceptTouchEvent(true);
                return dragging >= 0;
            case MotionEvent.ACTION_MOVE:
                if (dragging < 0) return false;
                float nx = r.width() > 0 ? (x - r.left) / r.width() : 0f;
                float ny = r.height() > 0 ? (y - r.top) / r.height() : 0f;
                q[dragging * 2] = Math.max(-0.2f, Math.min(1.2f, nx));
                q[dragging * 2 + 1] = Math.max(-0.2f, Math.min(1.2f, ny));
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragging = -1;
                return true;
        }
        return false;
    }
}
