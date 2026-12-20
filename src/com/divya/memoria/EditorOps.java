package com.divya.memoria;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;

/**
 * The photo maths behind the editor. Every adjustment is a plain, local image operation:
 * no model, no inference, nothing that needs a server. Each one is a field in State, so
 * undo is simply "put the previous State back and render again", and every slider can be
 * reversed exactly by returning its value to zero.
 */
public class EditorOps {

    public static class State {
        public int brightness, contrast, saturation;      // -100..100, 0 = untouched
        public int warmth, tint;                          // -100..100
        public int highlights, shadows, whites, blacks;   // -100..100
        public int tone;                                  // -100..100, S curve strength
        public int blueTone, skinTone;                    // -100..100
        public int pop, sharpen, denoise, vignette;       // 0..100
        public int filter;                                // 0 none, 1..6 presets
        public int rotate;                                // 0, 90, 180, 270
        public boolean mirror;
        public float straighten;                          // -15..15 degrees
        public RectF crop;                                // normalised 0..1, null = full frame
        public float[] quad;                              // 8 numbers, the four corners, null = square on

        public State copy() {
            State s = new State();
            s.brightness = brightness; s.contrast = contrast; s.saturation = saturation;
            s.warmth = warmth; s.tint = tint;
            s.highlights = highlights; s.shadows = shadows; s.whites = whites; s.blacks = blacks;
            s.tone = tone; s.blueTone = blueTone; s.skinTone = skinTone;
            s.pop = pop; s.sharpen = sharpen; s.denoise = denoise; s.vignette = vignette;
            s.filter = filter; s.rotate = rotate; s.mirror = mirror; s.straighten = straighten;
            s.crop = crop == null ? null : new RectF(crop);
            s.quad = quad == null ? null : quad.clone();
            return s;
        }

        public boolean isNeutral() {
            return brightness == 0 && contrast == 0 && saturation == 0 && warmth == 0 && tint == 0
                    && highlights == 0 && shadows == 0 && whites == 0 && blacks == 0 && tone == 0
                    && blueTone == 0 && skinTone == 0 && pop == 0 && sharpen == 0 && denoise == 0
                    && vignette == 0 && filter == 0 && rotate == 0 && !mirror && straighten == 0f
                    && crop == null && quad == null;
        }
    }

    /** Applies every setting to a fresh copy of the source. maxSide keeps the work small on a 4 GB phone. */
    public static Bitmap render(Bitmap src, State s, int maxSide) {
        if (src == null) return null;
        Bitmap out = src;
        if (s == null) return out;

        // 1. geometry first, so tone work happens on the final framing
        if (s.rotate != 0 || s.mirror || s.straighten != 0f || s.crop != null) {
            out = geometry(out, s);
        }

        // 2. colour matrix work: cheap, exact, reversible
        boolean matrix = s.brightness != 0 || s.contrast != 0 || s.saturation != 0
                || s.warmth != 0 || s.tint != 0 || s.pop != 0 || s.filter != 0;
        if (matrix) {
            out = applyMatrix(out, buildMatrix(s));
        }

        // 3. per pixel tone work
        boolean tone = s.highlights != 0 || s.shadows != 0 || s.whites != 0 || s.blacks != 0
                || s.tone != 0 || s.blueTone != 0 || s.skinTone != 0;
        if (tone) out = applyTone(out, s);

        // 4. neighbourhood work, only when asked for
        if (s.denoise > 0) out = blur(out, s.denoise);
        if (s.sharpen > 0) out = sharpen(out, s.sharpen);
        if (s.vignette > 0) out = vignette(out, s.vignette);

        if (maxSide > 0 && Math.max(out.getWidth(), out.getHeight()) > maxSide) {
            float k = maxSide / (float) Math.max(out.getWidth(), out.getHeight());
            out = Bitmap.createScaledBitmap(out, Math.round(out.getWidth() * k),
                    Math.round(out.getHeight() * k), true);
        }
        return out;
    }

    private static Bitmap geometry(Bitmap src, State s) {
        Matrix m = new Matrix();
        if (s.rotate != 0) m.postRotate(s.rotate);
        if (s.mirror) m.postScale(-1f, 1f);
        if (s.straighten != 0f) m.postRotate(s.straighten);
        Bitmap turned = src;
        if (!m.isIdentity()) {
            turned = Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), m, true);
        }
        if (s.quad != null) turned = warp(turned, s.quad);
        if (s.crop != null) {
            int x = Math.round(s.crop.left * turned.getWidth());
            int y = Math.round(s.crop.top * turned.getHeight());
            int w = Math.round(s.crop.width() * turned.getWidth());
            int h = Math.round(s.crop.height() * turned.getHeight());
            x = Math.max(0, Math.min(x, turned.getWidth() - 8));
            y = Math.max(0, Math.min(y, turned.getHeight() - 8));
            w = Math.max(8, Math.min(w, turned.getWidth() - x));
            h = Math.max(8, Math.min(h, turned.getHeight() - y));
            turned = Bitmap.createBitmap(turned, x, y, w, h);
        }
        return turned;
    }

    /** Pulls the four corners of the frame to wherever the handles were put. */
    private static Bitmap warp(Bitmap src, float[] q) {
        if (q == null || q.length < 8) return src;
        int w = src.getWidth(), h = src.getHeight();
        float[] from = new float[]{0, 0, w, 0, w, h, 0, h};
        float[] to = new float[]{
                q[0] * w, q[1] * h,
                q[2] * w, q[3] * h,
                q[4] * w, q[5] * h,
                q[6] * w, q[7] * h};
        Matrix m = new Matrix();
        if (!m.setPolyToPoly(from, 0, to, 0, 4)) return src;
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.drawColor(0xFF000000);
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        c.drawBitmap(src, m, p);
        return out;
    }

    private static ColorMatrix buildMatrix(State s) {
        ColorMatrix m = new ColorMatrix();
        if (s.brightness != 0) {
            float b = s.brightness * 2.2f; // in 0..255 units
            m.postConcat(new ColorMatrix(new float[]{
                    1, 0, 0, 0, b,
                    0, 1, 0, 0, b,
                    0, 0, 1, 0, b,
                    0, 0, 0, 1, 0}));
        }
        if (s.contrast != 0) {
            float c = 1f + s.contrast / 100f;
            float t = (1f - c) * 127.5f;
            m.postConcat(new ColorMatrix(new float[]{
                    c, 0, 0, 0, t,
                    0, c, 0, 0, t,
                    0, 0, c, 0, t,
                    0, 0, 0, 1, 0}));
        }
        if (s.saturation != 0) {
            float sat = 1f + s.saturation / 100f;
            ColorMatrix sm = new ColorMatrix();
            sm.setSaturation(Math.max(0f, sat));
            m.postConcat(sm);
        }
        if (s.warmth != 0) {
            float w = s.warmth / 100f;
            m.postConcat(new ColorMatrix(new float[]{
                    1 + w * 0.18f, 0, 0, 0, 0,
                    0, 1 + w * 0.04f, 0, 0, 0,
                    0, 0, 1 - w * 0.16f, 0, 0,
                    0, 0, 0, 1, 0}));
        }
        if (s.tint != 0) {
            float t = s.tint / 100f;
            m.postConcat(new ColorMatrix(new float[]{
                    1 + t * 0.10f, 0, 0, 0, 0,
                    0, 1 - t * 0.12f, 0, 0, 0,
                    0, 0, 1 + t * 0.10f, 0, 0,
                    0, 0, 0, 1, 0}));
        }
        if (s.pop != 0) {
            float p = s.pop / 100f;
            ColorMatrix pm = new ColorMatrix();
            pm.setSaturation(1f + p * 0.55f);
            m.postConcat(pm);
            m.postConcat(new ColorMatrix(new float[]{
                    1 + p * 0.10f, 0, 0, 0, 0,
                    0, 1 + p * 0.10f, 0, 0, 0,
                    0, 0, 1 + p * 0.10f, 0, 0,
                    0, 0, 0, 1, 0}));
        }
        if (s.filter > 0) {
            ColorMatrix fm = filterMatrix(s.filter);
            m.postConcat(fm);
        }
        return m;
    }

    /** Six plain looks: none of them is a model, they are fixed curves. */
    public static String filterName(int i) {
        switch (i) {
            case 1: return "Warm";
            case 2: return "Cool";
            case 3: return "Mono";
            case 4: return "Fade";
            case 5: return "Punch";
            case 6: return "Film";
            default: return "None";
        }
    }

    private static ColorMatrix filterMatrix(int i) {
        ColorMatrix m = new ColorMatrix();
        switch (i) {
            case 1:
                m.set(new float[]{1.10f, 0, 0, 0, 8, 0, 1.02f, 0, 0, 2, 0, 0, 0.92f, 0, 0, 0, 0, 0, 1, 0});
                break;
            case 2:
                m.set(new float[]{0.92f, 0, 0, 0, 0, 0, 1.00f, 0, 0, 2, 0, 0, 1.12f, 0, 8, 0, 0, 0, 1, 0});
                break;
            case 3:
                m.setSaturation(0f);
                m.postConcat(new ColorMatrix(new float[]{1.06f, 0, 0, 0, 4, 0, 1.06f, 0, 0, 4, 0, 0, 1.06f, 0, 4, 0, 0, 0, 1, 0}));
                break;
            case 4:
                m.set(new float[]{0.90f, 0.05f, 0.05f, 0, 16, 0.05f, 0.90f, 0.05f, 0, 16, 0.05f, 0.05f, 0.90f, 0, 16, 0, 0, 0, 1, 0});
                break;
            case 5:
                m.setSaturation(1.25f);
                m.postConcat(new ColorMatrix(new float[]{1.10f, 0, 0, 0, -10, 0, 1.10f, 0, 0, -10, 0, 0, 1.10f, 0, -10, 0, 0, 0, 1, 0}));
                break;
            case 6:
                m.set(new float[]{1.04f, 0.02f, 0.02f, 0, 10, 0.02f, 1.00f, 0.02f, 0, 10, 0.02f, 0.02f, 0.94f, 0, 14, 0, 0, 0, 1, 0});
                break;
            default:
                break;
        }
        return m;
    }

    private static Bitmap applyMatrix(Bitmap src, ColorMatrix m) {
        Bitmap out = Bitmap.createBitmap(src.getWidth(), src.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
        p.setColorFilter(new ColorMatrixColorFilter(m));
        c.drawBitmap(src, 0, 0, p);
        return out;
    }

    private static Bitmap applyTone(Bitmap src, State s) {
        int w = src.getWidth(), h = src.getHeight();
        int[] px = new int[w * h];
        src.getPixels(px, 0, w, 0, 0, w, h);
        float hi = s.highlights / 100f, sh = s.shadows / 100f;
        float wh = s.whites / 100f, bl = s.blacks / 100f;
        float tone = s.tone / 100f, blue = s.blueTone / 100f, skin = s.skinTone / 100f;
        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            int a = (c >>> 24) & 0xFF;
            int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
            float l = (0.299f * r + 0.587f * g + 0.114f * b) / 255f;

            if (hi != 0f) {
                float wgt = Math.max(0f, (l - 0.5f) * 2f);
                float d = hi * 40f * wgt;
                r += d; g += d; b += d;
            }
            if (sh != 0f) {
                float wgt = Math.max(0f, (0.5f - l) * 2f);
                float d = sh * 44f * wgt;
                r += d; g += d; b += d;
            }
            if (wh != 0f) {
                float wgt = Math.max(0f, (l - 0.75f) * 4f);
                float d = wh * 34f * wgt;
                r += d; g += d; b += d;
            }
            if (bl != 0f) {
                float wgt = Math.max(0f, (0.25f - l) * 4f);
                float d = bl * 34f * wgt;
                r += d; g += d; b += d;
            }
            if (tone != 0f) {
                // gentle S curve around the midpoint, the same shape either way
                float t = l - 0.5f;
                float curved = t + tone * 0.55f * (t * t * t) * 4f;
                float d = (curved - t) * 255f;
                r += d; g += d; b += d;
            }
            if (blue != 0f) {
                float wgt = Math.max(0f, (0.6f - l) * 1.6f);
                b += blue * 30f * wgt;
                r -= blue * 8f * wgt;
            }
            if (skin != 0f) {
                int max = Math.max(r, Math.max(g, b));
                int min = Math.min(r, Math.min(g, b));
                int delta = max - min;
                if (delta > 12 && r == max) {
                    float hue = 60f * ((g - b) / (float) delta);
                    if (hue >= 8f && hue <= 46f) {
                        r += skin * 14f;
                        g += skin * 7f;
                        b += skin * 4f;
                    }
                }
            }
            px[i] = (a << 24) | (clamp(r) << 16) | (clamp(g) << 8) | clamp(b);
        }
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        out.setPixels(px, 0, w, 0, 0, w, h);
        return out;
    }

    private static int clamp(int v) { return v < 0 ? 0 : (v > 255 ? 255 : v); }

    /** A small box blur, blended back in, which is what "denoise" honestly means here. */
    private static Bitmap blur(Bitmap src, int strength) {
        int w = src.getWidth(), h = src.getHeight();
        int radius = 1 + Math.round(strength / 45f);
        Bitmap small = Bitmap.createScaledBitmap(src, Math.max(1, w / (radius * 2 + 1)),
                Math.max(1, h / (radius * 2 + 1)), true);
        Bitmap smooth = Bitmap.createScaledBitmap(small, w, h, true);
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.drawBitmap(src, 0, 0, null);
        Paint p = new Paint();
        p.setAlpha(Math.min(255, 60 + strength * 2));
        c.drawBitmap(smooth, 0, 0, p);
        return out;
    }

    /** Unsharp mask: the original plus a scaled difference from a blurred copy. */
    /** Public so the upscaler can reuse exactly the same unsharp mask the editor uses. */
    public static Bitmap sharpen(Bitmap src, int strength) {
        int w = src.getWidth(), h = src.getHeight();
        Bitmap small = Bitmap.createScaledBitmap(src, Math.max(1, w / 3), Math.max(1, h / 3), true);
        Bitmap smooth = Bitmap.createScaledBitmap(small, w, h, true);
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.drawBitmap(src, 0, 0, null);
        Paint p = new Paint();
        p.setAlpha(Math.min(255, 40 + strength));
        p.setColorFilter(new ColorMatrixColorFilter(new ColorMatrix(new float[]{
                -1, 0, 0, 0, 255,
                0, -1, 0, 0, 255,
                0, 0, -1, 0, 255,
                0, 0, 0, 1, 0})));
        c.drawBitmap(smooth, 0, 0, p);
        return out;
    }

    private static Bitmap vignette(Bitmap src, int strength) {
        int w = src.getWidth(), h = src.getHeight();
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.drawBitmap(src, 0, 0, null);
        float r = (float) Math.hypot(w, h) / 2f;
        RadialGradient g = new RadialGradient(w / 2f, h / 2f, r,
                new int[]{0x00000000, 0x00000000, ((int) (strength * 1.7f)) << 24},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
        Paint p = new Paint();
        p.setShader(g);
        c.drawRect(0, 0, w, h, p);
        return out;
    }

    /** The two presets that are just local work, so they are in. */
    public static State presetEnhance(State base) {
        State s = base.copy();
        s.pop = 35;
        s.shadows = 18;
        s.highlights = -12;
        s.saturation = 8;
        return s;
    }

    public static State presetDynamic(State base) {
        State s = base.copy();
        s.pop = 60;
        s.contrast = 14;
        s.saturation = 22;
        s.highlights = -18;
        s.shadows = 22;
        return s;
    }
}
