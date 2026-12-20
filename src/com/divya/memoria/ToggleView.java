package com.divya.memoria;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.View;

public class ToggleView extends View {

    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint knob = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean on;
    private OnChange listener;

    public interface OnChange { void onChanged(boolean value); }

    public ToggleView(Context c) {
        super(c);
        knob.setColor(0xFFFFFFFF);
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(Ui.dp(c, 1));
    }

    public void setOn(boolean v) { on = v; invalidate(); }
    public boolean isOn() { return on; }
    public void setListener(OnChange l) { listener = l; }

    @Override
    protected void onMeasure(int w, int h) {
        setMeasuredDimension(Ui.dp(getContext(), 52), Ui.dp(getContext(), 30));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float h = getHeight(), w = getWidth(), r = h / 2f;
        if (on) {
            track.setShader(new LinearGradient(0, 0, w, 0, Ui.ACCENT, Ui.ACCENT2, Shader.TileMode.CLAMP));
            edge.setColor(0x00000000);
        } else {
            track.setShader(null);
            track.setColor(Ui.dark ? 0x40FFFFFF : 0x33000000);
            edge.setColor(Ui.dark ? 0x66FFFFFF : 0x55000000);
        }
        canvas.drawRoundRect(0, 0, w, h, r, r, track);
        if (!on) canvas.drawRoundRect(0, 0, w, h, r, r, edge);
        float kr = r - Ui.dp(getContext(), 3);
        float cx = on ? w - r : r;
        canvas.drawCircle(cx, r, kr, knob);
        if (!on) {
            edge.setColor(Ui.dark ? 0x33000000 : 0x22000000);
            canvas.drawCircle(cx, r, kr, edge);
        }
    }

    @Override
    public boolean onTouchEvent(android.view.MotionEvent e) {
        if (e.getActionMasked() == android.view.MotionEvent.ACTION_UP) {
            on = !on;
            invalidate();
            if (listener != null) listener.onChanged(on);
            performClick();
        }
        return true;
    }
}
