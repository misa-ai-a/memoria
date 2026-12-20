package com.divya.memoria;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/** Dark base with soft neon glows and a faint grid, like the reference boards. */
public class GlowBackground extends Drawable {

    private final Paint base = new Paint();
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grid = new Paint();
    private final int c1, c2, g1, g2, g3, g4;
    private final float gridStep;

    public GlowBackground(int base1, int base2, int glow1, int glow2, int glow3, int glow4, float gridStep) {
        this.c1 = base1; this.c2 = base2;
        this.g1 = glow1; this.g2 = glow2; this.g3 = glow3; this.g4 = glow4;
        this.gridStep = gridStep;
    }

    @Override
    public void draw(Canvas canvas) {
        int w = getBounds().width(), h = getBounds().height();
        base.setShader(new LinearGradient(0, 0, w, h, c1, c2, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, w, h, base);

        glow.setShader(new RadialGradient(w * 0.18f, -h * 0.06f, w * 0.72f, g1, 0x00000000, Shader.TileMode.CLAMP));
        canvas.drawCircle(w * 0.18f, -h * 0.06f, w * 0.72f, glow);
        glow.setShader(new RadialGradient(w * 1.02f, h * 0.16f, w * 0.6f, g2, 0x00000000, Shader.TileMode.CLAMP));
        canvas.drawCircle(w * 1.02f, h * 0.16f, w * 0.6f, glow);
        glow.setShader(new RadialGradient(w * -0.05f, h * 0.78f, w * 0.62f, g3, 0x00000000, Shader.TileMode.CLAMP));
        canvas.drawCircle(w * -0.05f, h * 0.78f, w * 0.62f, glow);
        glow.setShader(new RadialGradient(w * 1.05f, h * 1.0f, w * 0.5f, g4, 0x00000000, Shader.TileMode.CLAMP));
        canvas.drawCircle(w * 1.05f, h * 1.0f, w * 0.5f, glow);

        if (gridStep > 1) {
            grid.setColor(Ui.dark ? 0x0AFFFFFF : 0x0A000000);
            grid.setStrokeWidth(1f);
            for (float x = 0; x < w; x += gridStep) canvas.drawLine(x, 0, x, h, grid);
            for (float y = 0; y < h; y += gridStep) canvas.drawLine(0, y, w, y, grid);
        }
    }

    @Override public void setAlpha(int alpha) { }
    @Override public void setColorFilter(android.graphics.ColorFilter cf) { }
    @Override public int getOpacity() { return android.graphics.PixelFormat.OPAQUE; }
}
