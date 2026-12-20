package com.divya.memoria;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

public class Ui {
    public static final String[] THEME_NAMES = {"Aurora", "Midnight", "Sunset", "Graphite"};

    public static int ACCENT_2;
    public static int BG, BG2, SURFACE, SURFACE2, TEXT, DIM, ACCENT, ACCENT2, STROKE;
    /** The card colour at full opacity, for panels that sit over a photo and must not tint from it. */
    public static int SURFACE_SOLID = 0xFF14141A;
    public static int GLOW1, GLOW2, GLOW3, GLOW4;
    public static boolean dark = true;
    public static volatile boolean NEEDS_RECREATE = false;

    private static final int[][] DARK = {
            // bg, bg2, glass, chip, text, dim, accent, accent2, stroke, g1, g2, g3, g4
            {0xFF07070B, 0xFF0B0918, 0x14FFFFFF, 0x14FFFFFF, 0xFFF5F3FF, 0xFF8C89A3, 0xFF8B5CF6, 0xFFEC4899, 0x1FFFFFFF,
                    0x667B5BFF, 0x4DFF3D9A, 0x3D22D3EE, 0x2EA3E635},
            {0xFF05070C, 0xFF071722, 0x14FFFFFF, 0x14FFFFFF, 0xFFEFF6FF, 0xFF7E93AA, 0xFF38BDF8, 0xFF22D3EE, 0x1FFFFFFF,
                    0x5538BDF8, 0x3322D3EE, 0x3D0EA5E9, 0x227BE0C8},
            {0xFF100608, 0xFF1E0A10, 0x14FFFFFF, 0x14FFFFFF, 0xFFFFF3EC, 0xFFB99A93, 0xFFFF7A45, 0xFFFFC24B, 0x1FFFFFFF,
                    0x66FF7A45, 0x44FFC24B, 0x3DFF3D6E, 0x22F59E0B},
            {0xFF08080A, 0xFF121216, 0x14FFFFFF, 0x14FFFFFF, 0xFFF5F5F7, 0xFF95959E, 0xFFB9A7FF, 0xFF7BE0C8, 0x1FFFFFFF,
                    0x44B9A7FF, 0x2E7BE0C8, 0x33FFFFFF, 0x1AFFFFFF}
    };

    private static final int[][] LIGHT = {
            {0xFFF2EFFB, 0xFFFCEBF3, 0xF2FFFFFF, 0x14000000, 0xFF0D0B14, 0xFF524F63, 0xFF5B21B6, 0xFFBE185D, 0x1F000000,
                    0x2E7B5BFF, 0x26FF3D9A, 0x2222D3EE, 0x1AA3E635},
            {0xFFEDF5FF, 0xFFE6F5F8, 0xF2FFFFFF, 0x14000000, 0xFF07131C, 0xFF4A5F70, 0xFF075985, 0xFF0E7490, 0x1F000000,
                    0x2E38BDF8, 0x2222D3EE, 0x1A0EA5E9, 0x147BE0C8},
            {0xFFFFF3EA, 0xFFFFE4D3, 0xF2FFFFFF, 0x14000000, 0xFF1B0E08, 0xFF7A5B4E, 0xFF9A3412, 0xFF92400E, 0x1F000000,
                    0x2EFF7A45, 0x22FFC24B, 0x1AFF3D6E, 0x14F59E0B},
            {0xFFF4F4F7, 0xFFEAEAEF, 0xF2FFFFFF, 0x14000000, 0xFF0C0C0F, 0xFF565660, 0xFF4B3FD6, 0xFF0F766E, 0x1F000000,
                    0x225B4BE8, 0x1A0E9E96, 0x1A000000, 0x0F000000}
    };

    public static void apply(int theme, boolean d) {
        dark = d;
        int i = Math.max(0, Math.min(THEME_NAMES.length - 1, theme));
        int[] p = d ? DARK[i] : LIGHT[i];
        BG = p[0]; BG2 = p[1]; SURFACE = withBlurAlpha(p[2]); SURFACE2 = p[3];
        // the surface colours are translucent by design; the solid version is that colour laid
        // over the theme background at full opacity, never a white slab with the alpha stripped
        int sa = (p[2] >>> 24) & 0xFF;
        SURFACE_SOLID = blend(p[0], 0xFF000000 | (p[2] & 0x00FFFFFF), sa / 255f);
        TEXT = p[4]; DIM = p[5]; ACCENT = p[6]; ACCENT2 = p[7]; STROKE = p[8];
        ACCENT_2 = p[7];
        GLOW1 = p[9]; GLOW2 = p[10]; GLOW3 = p[11]; GLOW4 = p[12];
    }

    /** The blur slider thins the glass surfaces on slower phones. */
    private static int withBlurAlpha(int color) {
        int a = (color >>> 24) & 0xFF;
        float f = 0.35f + 0.65f * (Math.max(0, Math.min(100, BLUR)) / 100f);
        int na = Math.max(0x10, Math.min(0xFF, (int) (a * f)));
        return (na << 24) | (color & 0x00FFFFFF);
    }

    public static int BLUR = 70;

    public static int[] preview(int theme, boolean d) {
        int i = Math.max(0, Math.min(THEME_NAMES.length - 1, theme));
        int[] p = d ? DARK[i] : LIGHT[i];
        return new int[]{p[0], p[1], p[6], p[7]};
    }

    public static GlowBackground background(Context c) {
        return new GlowBackground(BG, BG2, GLOW1, GLOW2, GLOW3, GLOW4, dp(c, 20));
    }

    /** The surface a photo sits on: black in the dark theme, a soft neutral in the light one. */
    public static int photoBackdrop() {
        if (dark) return 0xFF000000;
        return blend(SURFACE2, 0xFFFFFFFF, 0.55f);
    }

    // One icon scale for the whole app. A screen may not invent a fifth size.
    public static final float ICON_LEADING = 20f;   // in front of a label
    public static final float ICON_TRAILING = 16f;  // after a label, or inside a chip
    public static final float ICON_ACTION = 24f;    // a button that does something
    public static final float ICON_NAV = 28f;       // the bottom navigation
    public static final float ICON_TARGET = 48f;    // the touch area, whatever the glyph size

    /** A round action button: 48 dp of touch area, glyph centred optically, one shared shape. */
    public static View actionIcon(Context c, int res, int tint, float glyphDp, View.OnClickListener l) {
        android.widget.FrameLayout box = new android.widget.FrameLayout(c);
        box.setBackground(glass(c, 999));
        box.setClickable(true);
        box.setFocusable(true);
        box.setOnClickListener(l);
        ImageView iv = icon(c, res, tint, glyphDp);
        android.widget.FrameLayout.LayoutParams ip = new android.widget.FrameLayout.LayoutParams(
                dp(c, glyphDp), dp(c, glyphDp));
        ip.gravity = android.view.Gravity.CENTER;
        box.addView(iv, ip);
        android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(
                dp(c, ICON_TARGET), dp(c, ICON_TARGET));
        box.setLayoutParams(lp);
        return box;
    }

    public static int dp(Context c, float v) {
        return (int) (v * c.getResources().getDisplayMetrics().density + 0.5f);
    }

    public static GradientDrawable round(int color, float radiusDp, Context c) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    public static GradientDrawable roundStroke(int color, float radiusDp, int strokeColor, Context c) {
        GradientDrawable g = round(color, radiusDp, c);
        g.setStroke(Math.max(1, dp(c, 1)), strokeColor);
        return g;
    }

    public static GradientDrawable glass(Context c, float radiusDp) {
        // layered read: lighter top edge, deeper bottom, brighter rim so the edge catches light
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{blend(SURFACE, 0xFFFFFFFF, dark ? 0.07f : 0.55f),
                        SURFACE,
                        blend(SURFACE, ACCENT, 0.10f)});
        g.setCornerRadius(dp(c, radiusDp));
        g.setStroke(Math.max(1, dp(c, 1)), dark ? 0x40FFFFFF : 0x40FFFFFF);
        return g;
    }

    public static GradientDrawable glass(Context c) { return glass(c, 20); }

    public static GradientDrawable pill(Context c) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{ACCENT, ACCENT2});
        g.setCornerRadius(dp(c, 999));
        return g;
    }

    public static GradientDrawable pillYellow(Context c) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0xFFFDE047, 0xFFF59E0B});
        g.setCornerRadius(dp(c, 999));
        return g;
    }

    public static GradientDrawable pillGhost(Context c) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(SURFACE2);
        g.setCornerRadius(dp(c, 999));
        g.setStroke(Math.max(1, dp(c, 1)), STROKE);
        return g;
    }

    /** WCAG relative luminance, so a contrast question is answered by arithmetic and not by eye. */
    public static float luminance(int c) {
        float[] v = new float[3];
        for (int i = 0; i < 3; i++) {
            float x = ((c >> (16 - i * 8)) & 0xFF) / 255f;
            v[i] = x <= 0.03928f ? x / 12.92f : (float) Math.pow((x + 0.055) / 1.055, 2.4);
        }
        return 0.2126f * v[0] + 0.7152f * v[1] + 0.0722f * v[2];
    }

    /** The contrast ratio between two opaque colours, 1.0 to 21.0. */
    public static float contrast(int a, int b) {
        float la = luminance(a), lb = luminance(b);
        if (la < lb) { float t = la; la = lb; lb = t; }
        return (la + 0.05f) / (lb + 0.05f);
    }

    /**
     * Text and glyphs that sit on the accent pill. The accent is a different lightness in every
     * theme - a deep violet in one, a pale sky blue in another - so white cannot be assumed. This
     * picks whichever of white and near-black reads better across both ends of the gradient.
     */
    public static int onAccent() {
        float white = Math.min(contrast(0xFFFFFFFF, ACCENT), contrast(0xFFFFFFFF, ACCENT2));
        if (white >= 3f) return 0xFFFFFFFF;                 // white already reads on both ends
        float dark = Math.min(contrast(0xFF0B0B10, ACCENT), contrast(0xFF0B0B10, ACCENT2));
        return dark >= 3f ? 0xFF0B0B10 : 0xFFFFFFFF;        // a pale accent takes dark text instead
    }

    /** The same colour at a lower alpha, for a second line that must still be legible. */
    public static int alpha(int c, float f) {
        int a = Math.max(0, Math.min(255, (int) (((c >>> 24) & 0xFF) * f)));
        return (a << 24) | (c & 0x00FFFFFF);
    }

    public static int blend(int a, int b, float t) {
        int aa = (a >>> 24) & 0xFF, ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        int r = (int) (ar + (br - ar) * t), gg = (int) (ag + (bg - ag) * t), bl = (int) (ab + (bb - ab) * t);
        return (aa << 24) | (r << 16) | (gg << 8) | bl;
    }

    public static GradientDrawable circle(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        return g;
    }

    public static TextView text(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        return t;
    }

    public static TextView heading(Context c, String s) {
        TextView t = text(c, s, 27, TEXT, true);
        t.setLetterSpacing(-0.02f);
        return t;
    }

    public static TextView micro(Context c, String s) {
        TextView t = text(c, s.toUpperCase(), 10.5f, DIM, true);
        t.setLetterSpacing(0.16f);
        return t;
    }

    public static ImageView icon(Context c, int res, int tint, float sizeDp) {
        ImageView iv = new ImageView(c);
        iv.setImageResource(res);
        iv.setColorFilter(tint);
        int s = dp(c, sizeDp);
        iv.setLayoutParams(new LinearLayout.LayoutParams(s, s));
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        return iv;
    }

    public static View iconButton(Context c, int res, int tint, float sizeDp, View.OnClickListener l) {
        LinearLayout box = new LinearLayout(c);
        box.setGravity(Gravity.CENTER);
        box.setBackground(glass(c, 14));
        int s = dp(c, sizeDp);
        box.addView(icon(c, res, tint, sizeDp * 0.5f));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(s, s);
        lp.setMargins(dp(c, 4), 0, dp(c, 4), 0);
        box.setLayoutParams(lp);
        box.setOnClickListener(l);
        return box;
    }

    public static TextView pillButton(Context c, String label, boolean filled) {
        TextView t = text(c, label, 15, filled ? onAccent() : TEXT, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(c, 22), dp(c, 15), dp(c, 22), dp(c, 15));
        t.setBackground(filled ? pill(c) : pillGhost(c));
        return t;
    }

    public static View spacer(Context c, int wDp, int hDp) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(c, wDp), dp(c, hDp)));
        return v;
    }

    /** The one colour for a destructive action, readable on both a dark and a light surface. */
    public static int danger() { return dark ? 0xFFFF8FB4 : 0xFFB3261E; }

    public static int dangerBg() { return dark ? 0x33FF6B9A : 0x1FB3261E; }

    public static void toast(Context c, String s) {
        try { Toast.makeText(c, s, Toast.LENGTH_SHORT).show(); } catch (Throwable t) { }
    }

    /** "1 item" / "3 items" - one place so a count can never read "1 items". */
    public static String count(int n, String one, String many) {
        return n + " " + (n == 1 ? one : many);
    }

    public static String size(long bytes) {
        if (bytes < 0) return "";
        if (bytes == 0) return "0 B";   // a known-zero size is a fact; blank looked like missing data
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024L * 1024) return (bytes / 1024) + " KB";
        if (bytes < 1024L * 1024 * 1024) return String.format(java.util.Locale.ENGLISH, "%.1f MB", bytes / 1048576.0);
        return String.format(java.util.Locale.ENGLISH, "%.1f GB", bytes / 1073741824.0);
    }

    public static String duration(long ms) {
        long total = ms / 1000;
        long m = total / 60, s = total % 60;
        if (m >= 60) {
            long h = m / 60; m = m % 60;
            return String.format(java.util.Locale.ENGLISH, "%d:%02d:%02d", h, m, s);
        }
        return String.format(java.util.Locale.ENGLISH, "%d:%02d", m, s);
    }

    /** Body copy that is quieter than TEXT but still has to be read: the theme's text colour at 78%
     *  instead of DIM, which is too pale to read on a light surface. Dark mode keeps DIM. */
    public static int muted() {
        return dark ? DIM : ((TEXT & 0x00FFFFFF) | 0xC7000000);
    }

    public static TextView chip(Context c, String label, boolean active) {
        // an unselected chip has to stay readable on a light surface: DIM is too pale there, so the
        // label keeps the theme's text colour at 78% instead of dropping to the dim tone
        int rest = active ? onAccent() : muted();
        TextView t = text(c, label, 12, rest, active);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setPadding(dp(c, 13), dp(c, 8), dp(c, 13), dp(c, 8));
        t.setBackground(active ? pill(c) : pillGhost(c));
        return t;
    }


    /**
     * The one search field in the app, in the shape Google Photos uses: a full width glass pill
     * with a magnifier and a placeholder. Photos, Collections and Albums all use this, so a search
     * entry point can never look different from screen to screen.
     */
    public static View searchBar(Context c, String placeholder, View.OnClickListener l) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(glass(c, 999));
        row.setPadding(dp(c, 16), 0, dp(c, 16), 0);
        row.setClickable(true);
        row.setFocusable(true);
        row.setOnClickListener(l);
        row.addView(icon(c, R.drawable.ic_search, DIM, ICON_LEADING));
        TextView t = text(c, placeholder, 14, DIM, false);
        t.setPadding(dp(c, 10), 0, 0, 0);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    /** The one progress line in the app: a thin track with the accent fill, drawn, not a stock bar. */
    public static class ProgressLine extends View {
        private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float p = 0f;

        public ProgressLine(Context c) {
            super(c);
            track.setColor(SURFACE2);
        }

        public void setProgress(float v) {
            p = Math.max(0f, Math.min(1f, v));
            invalidate();
        }

        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            super.onSizeChanged(w, h, ow, oh);
            if (w > 0) fill.setShader(new LinearGradient(0, 0, w, 0, ACCENT, ACCENT2, Shader.TileMode.CLAMP));
        }

        @Override
        protected void onDraw(Canvas cv) {
            int w = getWidth(), h = getHeight();
            float r = h / 2f;
            cv.drawRoundRect(0, 0, w, h, r, r, track);
            if (p <= 0f) return;
            float fw = Math.max(h, w * p);
            cv.drawRoundRect(0, 0, fw, h, r, r, fill);
        }
    }

    public static LinearLayout bar(Context c, int bg) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setBackgroundColor(bg);
        return l;
    }
}
