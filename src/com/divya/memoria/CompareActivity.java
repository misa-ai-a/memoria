package com.divya.memoria;

import android.app.Activity;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The two sides, full screen, side by side under one divider - the same comparison as the card,
 * at the size where detail can actually be judged. Two fingers zoom and pan; one finger moves the
 * divider. Reached by holding the comparison in Compress or Upscale.
 *
 * The bitmaps are handed over in memory because they are the ones the screen just produced; the
 * activity is in the same process and they are released when it closes.
 */
public class CompareActivity extends Activity {

    public static Bitmap BEFORE, AFTER;
    public static String LABEL_A = "Original", LABEL_B = "Result";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (BEFORE == null) { finish(); return; }

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Ui.photoBackdrop());

        BeforeAfterView view = new BeforeAfterView(this);
        view.setLabels(LABEL_A, LABEL_B);
        view.setZoomEnabled(true);
        view.setBoth(BEFORE, AFTER);
        root.addView(view, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 16), Ui.dp(this, 8));
        View back = Ui.iconButton(this, R.drawable.ic_back, Ui.TEXT, 20, new View.OnClickListener() {
            public void onClick(View v) { finish(); }
        });
        top.addView(back);
        TextView hint = Ui.text(this, "Two fingers to zoom", 12, Ui.DIM, false);
        hint.setPadding(Ui.dp(this, 10), 0, 0, 0);
        top.addView(hint);
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.gravity = Gravity.TOP;
        tlp.setMargins(Ui.dp(this, 10), Ui.dp(this, 16), Ui.dp(this, 10), 0);
        root.addView(top, tlp);

        setContentView(root);
    }

    @Override
    protected void onDestroy() {
        // the two bitmaps belong to this screen while it is open
        BEFORE = null;
        AFTER = null;
        super.onDestroy();
    }
}
