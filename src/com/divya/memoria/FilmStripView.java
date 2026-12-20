package com.divya.memoria;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/**
 * One timeline for a video: a row of frames with a bright selected span between two handles, and a
 * playhead. Dragging a handle changes the span; dragging inside the span scrubs.
 *
 * Frames are decoded small by the caller and handed in; this view never decodes anything itself and
 * never keeps a reference after release() so the strip cannot outlive the screen.
 */
public class FilmStripView extends View {

    public interface Listener {
        void onSelection(long startMs, long endMs);
        void onScrub(long ms);
    }

    private Bitmap[] frames = new Bitmap[0];
    private long durationMs = 1000;
    private long startMs = 0, endMs = 1000, playheadMs = 0;
    private int dragging = 0; // 0 none, 1 start handle, 2 end handle, 3 scrub
    private Listener listener;

    private final Paint bmpPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint dim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint accent = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint playPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect src = new Rect();
    private final RectF dst = new RectF();
    private final RectF tmp = new RectF();

    public FilmStripView(Context c) {
        super(c);
        dim.setColor(0x9E000000); // 62%: reads on both dark and light, and matches the drawing
        accent.setStyle(Paint.Style.STROKE);
        accent.setStrokeWidth(Ui.dp(c, 2));
        accent.setColor(Ui.ACCENT);
        handlePaint.setColor(Ui.ACCENT);
        playPaint.setColor(0xFFFFFFFF);
        playPaint.setStrokeWidth(Ui.dp(c, 1.5f));
    }

    public void setListener(Listener l) { listener = l; }

    public void setFrames(Bitmap[] f) { frames = f == null ? new Bitmap[0] : f; invalidate(); }

    public void setDuration(long ms) {
        durationMs = Math.max(1, ms);
        if (endMs > durationMs) endMs = durationMs;
        invalidate();
    }

    public void setSelection(long s, long e) {
        startMs = Math.max(0, Math.min(s, durationMs));
        endMs = Math.max(startMs + 500, Math.min(e, durationMs));
        invalidate();
    }

    public void setPlayhead(long ms) {
        playheadMs = Math.max(0, Math.min(ms, durationMs));
        invalidate();
    }

    /** Drops the frame bitmaps: called when the screen goes away. */
    public void release() {
        frames = new Bitmap[0];
        invalidate();
    }

    private float xOf(long ms) {
        return (float) (getWidth() * (ms / (double) durationMs));
    }

    private long msOf(float x) {
        long ms = (long) (durationMs * (x / (double) Math.max(1, getWidth())));
        return Math.max(0, Math.min(ms, durationMs));
    }

    @Override
    protected void onDraw(Canvas cv) {
        int w = getWidth(), h = getHeight();
        float rad = Ui.dp(getContext(), 10);
        // frames, centre-cropped into equal cells
        if (frames.length == 0) {
            tmp.set(0, 0, w, h);
            cv.drawRoundRect(tmp, rad, rad, frameBack());
        } else {
            float cell = w / (float) frames.length;
            for (int i = 0; i < frames.length; i++) {
                Bitmap b = frames[i];
                if (b == null || b.isRecycled()) continue;
                src.set(0, 0, b.getWidth(), b.getHeight());
                float cellL = i * cell, cellR = cellL + cell;
                // centre-crop the frame into its cell
                float cellAR = cell / (float) h;
                float bmpAR = b.getWidth() / (float) Math.max(1, b.getHeight());
                float sx = 0, sy = 0;
                if (bmpAR > cellAR) {
                    float keep = b.getHeight() * cellAR;
                    sx = (b.getWidth() - keep) / 2f;
                    src.set((int) sx, 0, (int) (sx + keep), b.getHeight());
                } else {
                    float keep = b.getWidth() / cellAR;
                    sy = (b.getHeight() - keep) / 2f;
                    src.set(0, (int) sy, b.getWidth(), (int) (sy + keep));
                }
                dst.set(cellL, 0, cellR, h);
                cv.drawBitmap(b, src, dst, bmpPaint);
            }
        }

        float xs = xOf(startMs), xe = xOf(endMs);
        // dim everything outside the selection
        cv.drawRect(0, 0, xs, h, dim);
        cv.drawRect(xe, 0, w, h, dim);

        // selection frame
        tmp.set(xs, Ui.dp(getContext(), 1), xe, h - Ui.dp(getContext(), 1));
        cv.drawRoundRect(tmp, rad, rad, accent);

        // handles: 4 dp bars, 24 dp tall, never clipped, and pinned visibly at either end
        drawHandle(cv, xs, startMs <= 0, h);
        drawHandle(cv, xe, endMs >= durationMs, h);

        // playhead
        float xp = xOf(playheadMs);
        cv.drawLine(xp, 0, xp, h, playPaint);
    }

    private void drawHandle(Canvas cv, float x, boolean atEdge, int h) {
        float bw = Math.max(Ui.dp(getContext(), 4), 1.5f);
        float hh = Math.min(h - Ui.dp(getContext(), 8), Ui.dp(getContext(), 24));
        float top = (h - hh) / 2f;
        // keep the whole bar inside the view so an end handle is never half drawn
        float cx = Math.max(bw / 2f + 1, Math.min(x, getWidth() - bw / 2f - 1));
        tmp.set(cx - bw / 2, top, cx + bw / 2, top + hh);
        cv.drawRoundRect(tmp, bw / 2, bw / 2, handlePaint);
        if (atEdge) {
            // resting state: a flush accent edge line, so "at the end" reads without moving it
            tmp.set(0, 0, Ui.dp(getContext(), 2.5f), h);
            if (x > getWidth() / 2f) tmp.set(getWidth() - Ui.dp(getContext(), 2.5f), 0, getWidth(), h);
            cv.drawRoundRect(tmp, 0, 0, handlePaint);
        }
    }

    private final Paint back = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Paint frameBack() {
        back.setColor(Ui.SURFACE2);
        return back;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX();
        float slop = Math.max(Ui.dp(getContext(), 18), getWidth() * 0.04f);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                float xs = xOf(startMs), xe = xOf(endMs);
                if (Math.abs(x - xs) <= slop && Math.abs(x - xs) <= Math.abs(x - xe)) dragging = 1;
                else if (Math.abs(x - xe) <= slop) dragging = 2;
                else dragging = 3;
                return true;
            case MotionEvent.ACTION_MOVE:
                long ms = msOf(x);
                if (dragging == 1) {
                    startMs = Math.max(0, Math.min(ms, endMs - 500));
                    if (listener != null) listener.onSelection(startMs, endMs);
                } else if (dragging == 2) {
                    endMs = Math.min(durationMs, Math.max(ms, startMs + 500));
                    if (listener != null) listener.onSelection(startMs, endMs);
                } else if (dragging == 3) {
                    playheadMs = ms;
                    if (listener != null) listener.onScrub(ms);
                }
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragging = 0;
                return true;
        }
        return super.onTouchEvent(e);
    }
}
