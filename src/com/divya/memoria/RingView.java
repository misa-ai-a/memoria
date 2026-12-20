package com.divya.memoria;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.view.View;

public class RingView extends View {

    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private float progress = 0f;
    private float stroke;

    public RingView(Context c) {
        super(c);
        stroke = Ui.dp(c, 12);
        track.setStyle(Paint.Style.STROKE);
        track.setStrokeWidth(stroke);
        track.setColor(0x1AFFFFFF);
        arc.setStyle(Paint.Style.STROKE);
        arc.setStrokeWidth(stroke);
        arc.setStrokeCap(Paint.Cap.ROUND);
    }

    public void setProgress(float p) {
        progress = Math.max(0f, Math.min(1f, p));
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float pad = stroke;
        box.set(pad, pad, getWidth() - pad, getHeight() - pad);
        canvas.drawArc(box, 0, 360, false, track);
        if (progress <= 0) return;
        arc.setShader(new SweepGradient(getWidth() / 2f, getHeight() / 2f,
                new int[]{Ui.ACCENT, Ui.ACCENT2, Ui.ACCENT}, new float[]{0f, 0.6f, 1f}));
        canvas.drawArc(box, -90, 360 * progress, false, arc);
    }
}
