package com.divya.memoria;

import android.app.Activity;
import android.graphics.Bitmap;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;

/**
 * The quick look: hold a photo in any grid and it opens full screen over the grid and stays open,
 * whatever the finger does next. It closes only from the close button or back, so the same screen
 * can be pinched, panned and looked at properly.
 *
 * It is a view added to this window rather than a dialog on purpose: a dialog would take the touch
 * stream away from the cell mid-gesture.
 */
public class QuickPreview {

    private static QuickPreview current;

    private final Activity a;
    private final FrameLayout root;
    private final ZoomImageView zoom;

    public static QuickPreview show(Activity a, MediaItem m, View touchView) {
        dismissCurrent();
        QuickPreview p = new QuickPreview(a, m);
        current = p;
        return p;
    }

    public static void dismissCurrent() {
        QuickPreview p = current;
        current = null;
        if (p != null) p.close();
    }

    private QuickPreview(Activity a, MediaItem m) {
        this.a = a;
        root = new FrameLayout(a);
        root.setBackgroundColor(0xFF000000);

        FrameLayout.LayoutParams full = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);

        if (m.video) {
            // a video has no still to zoom into: show its frame and let a tap open the player
            ImageView iv = new ImageView(a);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            Thumbs.load(a, m, iv);
            zoom = null;
            root.addView(iv, full);
        } else {
            zoom = new ZoomImageView(a);
            Bitmap bmp = Img.load(a, m.uri, 1600);
            if (bmp != null) zoom.setBitmap(bmp);
            zoom.setListener(new ZoomImageView.Listener() {
                public void onSwipe(int direction) { }   // a swipe is a pan here, not a way out
                public void onTap() { }
            });
            root.addView(zoom, full);
        }

        FrameLayout close = new FrameLayout(a);
        close.setBackground(Ui.round(0x66000000, 999, a));
        close.setClickable(true);
        FrameLayout.LayoutParams cip = new FrameLayout.LayoutParams(Ui.dp(a, 18), Ui.dp(a, 18));
        cip.gravity = Gravity.CENTER;
        close.addView(Ui.icon(a, R.drawable.ic_close, 0xFFFFFFFF, 18), cip);
        close.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { dismissCurrent(); }
        });
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(Ui.dp(a, 48), Ui.dp(a, 48));
        clp.gravity = Gravity.TOP | Gravity.END;
        clp.setMargins(0, Ui.dp(a, 16), Ui.dp(a, 16), 0);
        root.addView(close, clp);

        root.setFocusableInTouchMode(true);
        root.setOnKeyListener(new View.OnKeyListener() {
            public boolean onKey(View v, int code, android.view.KeyEvent e) {
                if (code == android.view.KeyEvent.KEYCODE_BACK) { dismissCurrent(); return true; }
                return false;
            }
        });

        // edge to edge: the close button must sit inside the status bar inset, not on it
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            public android.view.WindowInsets onApplyWindowInsets(View v, android.view.WindowInsets insets) {
                int top, bottom, left, right;
                if (android.os.Build.VERSION.SDK_INT >= 30) {
                    android.graphics.Insets b = insets.getInsets(
                            android.view.WindowInsets.Type.systemBars()
                                    | android.view.WindowInsets.Type.displayCutout());
                    top = b.top; bottom = b.bottom; left = b.left; right = b.right;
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

        try {
            a.addContentView(root, full);
            root.requestFocus();
            root.requestApplyInsets();
        } catch (Throwable t) { }
    }

    private void close() {
        try {
            ViewGroup parent = (ViewGroup) root.getParent();
            if (parent != null) parent.removeView(root);
        } catch (Throwable t) { }
    }
}
