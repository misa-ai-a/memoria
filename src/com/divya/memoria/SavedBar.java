package com.divya.memoria;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The one confirmation bar for "a file was just saved": the size or name it produced, and an Open
 * control that shows that exact file in the app's own viewer, where a photo zooms and pans and a
 * video plays.
 *
 * Every screen that writes a file uses this, so there is one pattern to learn rather than one per
 * screen. It is attached to the activity's content frame, so no screen has to restructure its
 * layout to have it.
 */
public class SavedBar {

    /** Shows the bar over the bottom of the screen. Does nothing when there is no file to open. */
    public static void show(Activity a, String text, String uri) {
        if (a == null || uri == null || uri.length() == 0) return;
        try {
            ViewGroup content = (ViewGroup) a.findViewById(android.R.id.content);
            if (content == null) return;
            // one bar per screen: a second save replaces the first rather than stacking
            View old = content.findViewWithTag("savedbar");
            if (old != null) content.removeView(old);

            final Activity activity = a;
            final String target = uri;

            LinearLayout bar = new LinearLayout(a);
            bar.setTag("savedbar");
            bar.setOrientation(LinearLayout.HORIZONTAL);
            bar.setGravity(Gravity.CENTER_VERTICAL);
            bar.setBackground(Ui.round(Ui.SURFACE_SOLID, 24, a));
            bar.setPadding(Ui.dp(a, 18), Ui.dp(a, 10), Ui.dp(a, 10), Ui.dp(a, 10));

            TextView label = Ui.text(a, text == null ? "Saved" : text, 13, Ui.TEXT, true);
            label.setMaxLines(2);
            bar.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView open = Ui.pillButton(a, "Open", false);
            open.setTextSize(13);
            open.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { open(activity, target); }
            });
            LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            olp.setMargins(Ui.dp(a, 10), 0, 0, 0);
            bar.addView(open, olp);

            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.gravity = Gravity.BOTTOM;
            lp.setMargins(Ui.dp(a, 20), 0, Ui.dp(a, 20), Ui.dp(a, 22));
            content.addView(bar, lp);
            bar.setElevation(Ui.dp(a, 8));
        } catch (Throwable ignored) { }
    }

    /** The saved file, in the viewer the rest of the app uses: photos zoom, videos play. */
    public static void open(Activity a, String uri) {
        try {
            Intent i = new Intent(a, ViewerActivity.class);
            i.putExtra("uri", uri);
            a.startActivity(i);
        } catch (Throwable t) {
            Ui.toast(a, "Could not open that file");
        }
    }

    /** "Saved 1920×2560" from a uri and, when known, the size it wrote. */
    public static String line(String what, long bytes) {
        return bytes > 0 ? what + " · " + Ui.size(bytes) : what;
    }

    static int colorText() { return Color.WHITE; }
}
