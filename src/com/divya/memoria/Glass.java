package com.divya.memoria;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.View;

/**
 * Frosted panel: takes a small copy of what sits behind the card, blurs it, and paints it under a
 * translucent tint with a lit rim. Android 9 has no RenderEffect, so the blur is a box blur on a
 * 1/6-scale copy - a few milliseconds, run once when the panel is laid out.
 */
public class Glass extends Drawable {
    private Bitmap bg;
    private int offX, offY, rootW, rootH;
    private float radius;
    private int tintTop, tintBottom, rim;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint tint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clip = new Path();
    private final RectF r = new RectF();

    public static void apply(final Activity a, final View card, final float radiusDp) {
        final Glass g = new Glass();
        g.radius = Ui.dp(a, radiusDp);
        g.tintTop = Ui.blend(Ui.SURFACE, 0xFFFFFFFF, Ui.dark ? 0.06f : 0.50f);
        g.tintBottom = Ui.blend(Ui.SURFACE, Ui.ACCENT, 0.10f);
        g.rim = 0x40FFFFFF;
        g.tint.setShader(new LinearGradient(0, 0, 0, 1, g.tintTop, g.tintBottom, Shader.TileMode.CLAMP));
        g.line.setStyle(Paint.Style.STROKE);
        g.line.setStrokeWidth(Math.max(1, Ui.dp(a, 1)));
        g.line.setColor(g.rim);
        card.setBackground(g);
        g.attempt(a, card, radiusDp, 0);
    }

    /** Retries a few frames: a panel can be posted before the window is attached or laid out. */
    private void attempt(final Activity a, final View card, final float radiusDp, final int tries) {
        card.post(new Runnable() {
            public void run() {
                if (a.isFinishing()) return;
                if (!card.isAttachedToWindow()) {
                    card.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                        public void onViewAttachedToWindow(View v) {
                            v.removeOnAttachStateChangeListener(this);
                            attempt(a, card, radiusDp, tries + 1);
                        }
                        public void onViewDetachedFromWindow(View v) { }
                    });
                    return;
                }
                boolean ok = capture(a, card);
                if (!ok && tries < 3) {
                    card.postDelayed(new Runnable() {
                        public void run() { attempt(a, card, radiusDp, tries + 1); }
                    }, 120);
                } else if (!ok) {
                    card.setBackground(Ui.glass(a, radiusDp));
                }
            }
        });
    }

    private boolean capture(Activity a, View card) {
        try {
            if (a.isFinishing() || !card.isAttachedToWindow()) return false;
            View root = a.getWindow().getDecorView();
            int w = root.getWidth(), h = root.getHeight();
            if (w <= 0 || h <= 0) return false;
            int sw = Math.max(1, w / 6), sh = Math.max(1, h / 6);
            card.setVisibility(View.INVISIBLE);
            Bitmap small = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(small);
            c.scale(sw / (float) w, sh / (float) h);
            root.draw(c);
            card.setVisibility(View.VISIBLE);
            int rad = Math.round(Ui.BLUR / 25f);
            if (rad > 0) boxBlur(small, Math.min(5, rad), 2);
            int[] p = new int[2], rp = new int[2];
            card.getLocationInWindow(p);
            root.getLocationInWindow(rp);
            offX = p[0] - rp[0];
            offY = p[1] - rp[1];
            rootW = w;
            rootH = h;
            Bitmap old = bg;
            bg = small;
            invalidateSelf();
            if (old != null && old != small && !old.isRecycled()) {
                try { old.recycle(); } catch (Throwable ignored) { }
            }
            return true;
        } catch (Throwable t) {
            card.setVisibility(View.VISIBLE);
            return false;
        }
    }

    private static void boxBlur(Bitmap bmp, int radius, int passes) {
        int w = bmp.getWidth(), h = bmp.getHeight();
        int[] pix = new int[w * h];
        bmp.getPixels(pix, 0, w, 0, 0, w, h);
        int[] tmp = new int[w * h];
        for (int p = 0; p < passes; p++) {
            blurLine(pix, tmp, w, h, radius, true);
            blurLine(tmp, pix, w, h, radius, false);
        }
        bmp.setPixels(pix, 0, w, 0, 0, w, h);
    }

    private static void blurLine(int[] in, int[] out, int w, int h, int radius, boolean horiz) {
        int len = horiz ? w : h;
        int lines = horiz ? h : w;
        int div = radius * 2 + 1;
        for (int l = 0; l < lines; l++) {
            int rSum = 0, gSum = 0, bSum = 0, aSum = 0;
            for (int i = -radius; i <= radius; i++) {
                int idx = index(i, l, w, h, horiz, len);
                int px = in[idx];
                rSum += (px >> 16) & 0xFF; gSum += (px >> 8) & 0xFF; bSum += px & 0xFF; aSum += px >>> 24;
            }
            for (int i = 0; i < len; i++) {
                out[index(i, l, w, h, horiz, len)] = ((aSum / div) << 24) | ((rSum / div) << 16) | ((gSum / div) << 8) | (bSum / div);
                int add = index(Math.min(len - 1, i + radius + 1), l, w, h, horiz, len);
                int sub = index(Math.max(0, i - radius), l, w, h, horiz, len);
                int pa = in[add], ps = in[sub];
                rSum += ((pa >> 16) & 0xFF) - ((ps >> 16) & 0xFF);
                gSum += ((pa >> 8) & 0xFF) - ((ps >> 8) & 0xFF);
                bSum += (pa & 0xFF) - (ps & 0xFF);
                aSum += (pa >>> 24) - (ps >>> 24);
            }
        }
    }

    private static int index(int i, int l, int w, int h, boolean horiz, int len) {
        int x = horiz ? Math.max(0, Math.min(w - 1, i)) : l;
        int y = horiz ? l : Math.max(0, Math.min(h - 1, i));
        return y * w + x;
    }

    public void draw(Canvas canvas) {
        r.set(getBounds());
        clip.reset();
        clip.addRoundRect(r, radius, radius, Path.Direction.CW);
        canvas.save();
        canvas.clipPath(clip);
        if (bg != null) {
            canvas.save();
            canvas.translate(-offX, -offY);
            canvas.scale(rootW / (float) bg.getWidth(), rootH / (float) bg.getHeight());
            canvas.drawBitmap(bg, 0, 0, paint);
            canvas.restore();
        }
        tint.setShader(new LinearGradient(0, r.top, 0, r.bottom, tintTop, tintBottom, Shader.TileMode.CLAMP));
        canvas.drawRect(r, tint);
        canvas.restore();
        r.inset(1, 1);
        canvas.drawRoundRect(r, radius, radius, line);
    }

    public void setAlpha(int alpha) {}
    public void setColorFilter(android.graphics.ColorFilter cf) {}
    public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
}
