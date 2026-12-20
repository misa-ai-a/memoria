package com.divya.memoria;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * Freehand markup drawn on top of the photo: pen, highlighter and marker.
 *
 * Points are stored normalised (0..1) against the photo itself, not the view, so the same
 * stroke lands in the same place in the small preview and in the saved full size image.
 */
public class MarkupView extends View {

    public static final int PEN = 0, HIGHLIGHTER = 1, MARKER = 2;

    public static class Stroke {
        public int mode;
        public int color;
        public float width;            // fraction of the photo's short side
        public final List<float[]> points = new ArrayList<float[]>();

        public Stroke copy() {
            Stroke s = new Stroke();
            s.mode = mode;
            s.color = color;
            s.width = width;
            for (int i = 0; i < points.size(); i++) {
                s.points.add(new float[]{points.get(i)[0], points.get(i)[1]});
            }
            return s;
        }
    }

    private final List<Stroke> strokes = new ArrayList<Stroke>();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF imageRect = new RectF();
    private float aspect = 1f;         // photo width / height
    private int mode = PEN;
    private int color = 0xFFFF4D8D;
    private float widthFrac = 0.010f;
    private boolean drawing;
    private boolean active = false;
    private OnStrokeListener listener;

    public interface OnStrokeListener {
        void onStrokeStart();
        void onStrokeEnd();
    }

    public MarkupView(Context c) {
        super(c);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
    }

    public void setOnStrokeListener(OnStrokeListener l) { listener = l; }

    public void setAspect(float a) {
        if (a > 0.01f) aspect = a;
        invalidate();
    }

    /** Only a brush tool that is open takes touches; otherwise the photo pans and zooms as usual. */
    public void setActive(boolean a) { active = a; }
    public boolean isActive() { return active; }

    public void setMode(int m) { mode = m; }
    public int getMode() { return mode; }
    public void setColor(int c) { color = c; }
    public int getColor() { return color; }
    public void setWidthFrac(float f) { widthFrac = f; }
    public float getWidthFrac() { return widthFrac; }

    public boolean isEmpty() { return strokes.isEmpty(); }

    public List<Stroke> copyStrokes() {
        List<Stroke> out = new ArrayList<Stroke>();
        for (int i = 0; i < strokes.size(); i++) out.add(strokes.get(i).copy());
        return out;
    }

    public void setStrokes(List<Stroke> list) {
        strokes.clear();
        if (list != null) for (int i = 0; i < list.size(); i++) strokes.add(list.get(i).copy());
        invalidate();
    }

    public void clearStrokes() {
        strokes.clear();
        invalidate();
    }

    private RectF fit() {
        float w = getWidth(), h = getHeight();
        float iw, ih;
        if (w / h > aspect) { ih = h; iw = h * aspect; } else { iw = w; ih = w / aspect; }
        imageRect.set((w - iw) / 2f, (h - ih) / 2f, (w + iw) / 2f, (h + ih) / 2f);
        return imageRect;
    }

    private float strokeWidthFor(RectF r, float frac) {
        return Math.max(1.5f, Math.min(r.width(), r.height()) * frac);
    }

    @Override
    protected void onDraw(Canvas c) {
        RectF r = fit();
        for (int i = 0; i < strokes.size(); i++) drawStroke(c, strokes.get(i), r);
        if (drawing && !strokes.isEmpty()) drawStroke(c, strokes.get(strokes.size() - 1), r);
    }

    private void drawStroke(Canvas c, Stroke s, RectF r) {
        if (s.points.isEmpty()) return;
        paint.setColor(s.color);
        paint.setStrokeWidth(strokeWidthFor(r, s.width));
        paint.setAlpha(s.mode == HIGHLIGHTER ? 110 : 255);
        path.reset();
        if (s.points.size() == 1) {
            float[] p = s.points.get(0);
            c.drawCircle(r.left + p[0] * r.width(), r.top + p[1] * r.height(),
                    strokeWidthFor(r, s.width) / 2f, dotPaint(s));
            return;
        }
        for (int i = 0; i < s.points.size(); i++) {
            float[] p = s.points.get(i);
            float x = r.left + p[0] * r.width();
            float y = r.top + p[1] * r.height();
            if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
        }
        c.drawPath(path, paint);
    }

    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);

    private Paint dotPaint(Stroke s) {
        dot.setColor(s.color);
        dot.setStyle(Paint.Style.FILL);
        dot.setAlpha(s.mode == HIGHLIGHTER ? 110 : 255);
        return dot;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (!active) return false;
        RectF r = fit();
        float x = e.getX(), y = e.getY();
        float nx = r.width() > 0 ? (x - r.left) / r.width() : 0f;
        float ny = r.height() > 0 ? (y - r.top) / r.height() : 0f;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (nx < -0.02f || nx > 1.02f || ny < -0.02f || ny > 1.02f) return false;
                if (listener != null) listener.onStrokeStart();
                Stroke s = new Stroke();
                s.mode = mode;
                s.color = color;
                s.width = mode == HIGHLIGHTER ? Math.max(widthFrac * 2.4f, 0.02f)
                        : (mode == MARKER ? widthFrac * 1.6f : widthFrac);
                s.points.add(new float[]{nx, ny});
                strokes.add(s);
                drawing = true;
                getParent().requestDisallowInterceptTouchEvent(true);
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!drawing || strokes.isEmpty()) return false;
                Stroke cur = strokes.get(strokes.size() - 1);
                float[] last = cur.points.get(cur.points.size() - 1);
                float dx = (nx - last[0]) * r.width();
                float dy = (ny - last[1]) * r.height();
                if (dx * dx + dy * dy < 4f) return true;
                cur.points.add(new float[]{nx, ny});
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (drawing) {
                    drawing = false;
                    if (listener != null) listener.onStrokeEnd();
                    invalidate();
                }
                return true;
        }
        return false;
    }

    /** Replays the strokes onto a full size canvas. */
    public static void drawOnto(Canvas c, int w, int h, List<Stroke> list) {
        if (list == null || list.isEmpty()) return;
        RectF r = new RectF(0, 0, w, h);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        Path path = new Path();
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setStyle(Paint.Style.FILL);
        float shortSide = Math.min(w, h);
        for (int i = 0; i < list.size(); i++) {
            Stroke s = list.get(i);
            if (s.points.isEmpty()) continue;
            float sw = Math.max(2f, shortSide * s.width);
            int alpha = s.mode == HIGHLIGHTER ? 110 : 255;
            p.setColor(s.color);
            p.setAlpha(alpha);
            p.setStrokeWidth(sw);
            if (s.points.size() == 1) {
                fill.setColor(s.color);
                fill.setAlpha(alpha);
                float[] pt = s.points.get(0);
                c.drawCircle(pt[0] * w, pt[1] * h, sw / 2f, fill);
                continue;
            }
            path.reset();
            for (int j = 0; j < s.points.size(); j++) {
                float[] pt = s.points.get(j);
                if (j == 0) path.moveTo(pt[0] * w, pt[1] * h);
                else path.lineTo(pt[0] * w, pt[1] * h);
            }
            c.drawPath(path, p);
        }
    }
}
