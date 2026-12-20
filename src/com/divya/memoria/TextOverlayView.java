package com.divya.memoria;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/** Draggable text layer for the editor. Coordinates are normalised to the photo, not the view. */
public class TextOverlayView extends View {

    private String text = "";
    private int color = 0xFFFFFFFF;
    private float sizeFrac = 0.085f;
    private float rotationDeg = 0f;
    private float cx = 0.5f, cy = 0.5f;
    private float aspect = 1f;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float downX, downY, startCx, startCy;
    private boolean dragging;

    public TextOverlayView(Context c) {
        super(c);
        paint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        paint.setTextAlign(Paint.Align.CENTER);
        shadow.setTypeface(paint.getTypeface());
        shadow.setTextAlign(Paint.Align.CENTER);
        shadow.setColor(0x66000000);
    }

    public void setText(String t) { text = t == null ? "" : t; invalidate(); }
    public void setColor(int c) { color = c; invalidate(); }
    public void setSizeFrac(float f) { sizeFrac = f; invalidate(); }
    public void setAspect(float a) { if (a > 0.05f) aspect = a; invalidate(); }
    public void setRotationDeg(float d) { rotationDeg = d; invalidate(); }

    /** Puts the words back where they were, used when undo restores a state. */
    public void place(float x, float y) {
        cx = clamp(x);
        cy = clamp(y);
        invalidate();
    }
    public float getRotationDeg() { return rotationDeg; }
    public float getCx() { return cx; }
    public float getCy() { return cy; }

    private RectF photoRect() {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return new RectF(0, 0, w, h);
        float viewAspect = w / h;
        if (aspect > viewAspect) {
            float ph = w / aspect;
            float top = (h - ph) / 2f;
            return new RectF(0, top, w, top + ph);
        }
        float pw = h * aspect;
        float left = (w - pw) / 2f;
        return new RectF(left, 0, left + pw, h);
    }

    private static List<String> wrap(String raw, Paint p, float maxWidth) {
        List<String> lines = new ArrayList<String>();
        if (raw == null) return lines;
        for (String para : raw.split("\n", -1)) {
            String[] words = para.trim().split("\\s+");
            StringBuilder line = new StringBuilder();
            for (String word : words) {
                if (word.length() == 0) continue;
                String candidate = line.length() == 0 ? word : line + " " + word;
                if (p.measureText(candidate) <= maxWidth || line.length() == 0) {
                    line.setLength(0);
                    line.append(candidate);
                } else {
                    lines.add(line.toString());
                    line.setLength(0);
                    line.append(word);
                }
            }
            lines.add(line.toString());
        }
        return lines;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (text.trim().length() == 0) return;
        RectF r = photoRect();
        float size = sizeFrac * r.width();
        paint.setTextSize(size);
        shadow.setTextSize(size);
        float maxWidth = r.width() * 0.88f;
        List<String> lines = wrap(text, paint, maxWidth);
        Paint.FontMetrics fm = paint.getFontMetrics();
        float lineHeight = (fm.descent - fm.ascent) * 1.16f;
        float totalHeight = lineHeight * lines.size();
        float baseY = r.top + cy * r.height() - totalHeight / 2f - fm.ascent;
        float x = r.left + cx * r.width();
        canvas.save();
        canvas.rotate(rotationDeg, x, r.top + cy * r.height());
        for (int i = 0; i < lines.size(); i++) {
            float y = baseY + i * lineHeight;
            canvas.drawText(lines.get(i), x + size * 0.03f, y + size * 0.03f, shadow);
            paint.setColor(color);
            canvas.drawText(lines.get(i), x, y, paint);
        }
        canvas.restore();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        RectF r = photoRect();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX(); downY = e.getY();
                startCx = cx; startCy = cy;
                dragging = true;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!dragging || r.width() <= 0 || r.height() <= 0) return false;
                cx = clamp(startCx + (e.getX() - downX) / r.width());
                cy = clamp(startCy + (e.getY() - downY) / r.height());
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                return true;
        }
        return false;
    }

    private static float clamp(float v) { return Math.max(0.04f, Math.min(0.96f, v)); }

    /** Bakes the layer onto a bitmap of the given size using the same maths as the on-screen preview. */
    public static void drawOnto(Canvas canvas, int w, int h, String text, int color, float sizeFrac,
                                float cx, float cy, float rotationDeg) {
        if (text == null || text.trim().length() == 0 || w <= 0 || h <= 0) return;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        p.setTextAlign(Paint.Align.CENTER);
        p.setColor(color);
        float size = sizeFrac * w;
        p.setTextSize(size);
        Paint sh = new Paint(p);
        sh.setColor(0x66000000);
        List<String> lines = wrap(text, p, w * 0.88f);
        Paint.FontMetrics fm = p.getFontMetrics();
        float lineHeight = (fm.descent - fm.ascent) * 1.16f;
        float totalHeight = lineHeight * lines.size();
        float baseY = cy * h - totalHeight / 2f - fm.ascent;
        float x = cx * w;
        canvas.save();
        canvas.rotate(rotationDeg, x, cy * h);
        for (int i = 0; i < lines.size(); i++) {
            float y = baseY + i * lineHeight;
            canvas.drawText(lines.get(i), x + size * 0.03f, y + size * 0.03f, sh);
            canvas.drawText(lines.get(i), x, y, p);
        }
        canvas.restore();
    }
}
