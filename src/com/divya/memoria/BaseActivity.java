package com.divya.memoria;

import android.app.Activity;
import android.graphics.Insets;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.FrameLayout;

/**
 * Every screen extends this, so each one keeps its content clear of the status bar and the
 * navigation bar on the phones that draw the app edge to edge (Android 15 and up), without any
 * screen having to think about it.
 */
public class BaseActivity extends Activity {

    @Override
    protected void onCreate(android.os.Bundle b) {
        super.onCreate(b);
        MemoriaLog.log("screen", getClass().getSimpleName() + " open");
    }

    @Override
    protected void onDestroy() {
        MemoriaLog.log("screen", getClass().getSimpleName() + " close");
        super.onDestroy();
    }

    @Override
    public void setContentView(View view) {
        if (Build.VERSION.SDK_INT < 21) { super.setContentView(view); return; }
        FrameLayout holder = new FrameLayout(this);
        holder.addView(view, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        holder.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                int top, bottom, left, right;
                if (Build.VERSION.SDK_INT >= 30) {
                    Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                    top = bars.top; bottom = bars.bottom; left = bars.left; right = bars.right;
                } else {
                    top = insets.getSystemWindowInsetTop();
                    bottom = insets.getSystemWindowInsetBottom();
                    left = insets.getSystemWindowInsetLeft();
                    right = insets.getSystemWindowInsetRight();
                }
                v.setPadding(left, top, right, bottom);
                return insets;
            }
        });
        super.setContentView(holder);
        holder.requestApplyInsets();
        holder.post(new Runnable() { public void run() { holder.requestApplyInsets(); } });
    }
}
