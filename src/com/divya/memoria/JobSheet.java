package com.divya.memoria;

import android.app.Activity;
import android.app.Dialog;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The one progress surface for work that moves files: a title, how many are done out of how many,
 * the name of the file being handled, and a Stop that means it. Used by the delete and by the
 * restore, so the two cannot drift into two different ideas of what progress looks like.
 */
public class JobSheet {

    public interface Stop { void onStop(); }

    private final Activity owner;
    private final Dialog dialog;
    private final TextView title, count, current, note, stopButton;
    private final Ui.ProgressLine bar;
    private final String baseTitle, baseNote;

    private JobSheet(Activity a, String titleText, String noteText, String stopLabel, final Stop stop) {
        owner = a;
        baseTitle = titleText;
        baseNote = noteText;

        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(Ui.round(Ui.SURFACE_SOLID, 24, a));
        box.setPadding(Ui.dp(a, 20), Ui.dp(a, 18), Ui.dp(a, 20), Ui.dp(a, 16));

        title = Ui.heading(a, titleText);
        box.addView(title);

        count = Ui.text(a, "", 15, Ui.TEXT, true);
        count.setPadding(0, Ui.dp(a, 10), 0, 0);
        box.addView(count);

        bar = new Ui.ProgressLine(a);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, 6));
        blp.setMargins(0, Ui.dp(a, 10), 0, 0);
        box.addView(bar, blp);

        current = Ui.text(a, "", 11, Ui.DIM, false);
        current.setSingleLine(true);
        current.setEllipsize(android.text.TextUtils.TruncateAt.END);
        current.setPadding(0, Ui.dp(a, 8), 0, 0);
        box.addView(current);

        note = Ui.text(a, noteText, 11, Ui.DIM, false);
        note.setPadding(0, Ui.dp(a, 10), 0, 0);
        box.addView(note);

        stopButton = Ui.pillButton(a, stopLabel, false);
        stopButton.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { stop.onStop(); }
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.setMargins(0, Ui.dp(a, 16), 0, 0);
        box.addView(stopButton, clp);

        dialog = new Dialog(a);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCancelable(false);                 // a tap outside must not hide running work
        dialog.setOnKeyListener(new android.content.DialogInterface.OnKeyListener() {
            public boolean onKey(android.content.DialogInterface d, int keyCode, android.view.KeyEvent e) {
                if (keyCode == android.view.KeyEvent.KEYCODE_BACK && e.getAction() == android.view.KeyEvent.ACTION_UP) {
                    stop.onStop();
                    return true;
                }
                return false;
            }
        });
        dialog.setContentView(box);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0x00000000));
            w.setGravity(Gravity.CENTER);
        }
        dialog.show();
        Window shown = dialog.getWindow();
        if (shown != null) {
            int wpx = (int) (a.getResources().getDisplayMetrics().widthPixels * 0.88f);
            shown.setLayout(wpx, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    public static JobSheet show(Activity a, String title, String note, String stopLabel, Stop stop) {
        if (a == null || a.isFinishing()) return null;
        return new JobSheet(a, title, note, stopLabel, stop);
    }

    public Activity owner() { return owner; }

    public void update(int done, int total, String currentName, boolean stopping,
                       String stoppingTitle, String stoppingNote) {
        int safeTotal = Math.max(1, total);
        count.setText(Ui.count(done, "item", "items") + " of " + total);
        bar.setProgress(done / (float) safeTotal);
        current.setText(stopping ? "Finishing this one\u2026" : currentName);
        title.setText(stopping ? stoppingTitle : baseTitle);
        if (stopping) note.setText(stoppingNote);
        if (stopping && stopButton.isEnabled()) {
            stopButton.setText("Stopping\u2026");
            stopButton.setEnabled(false);
            stopButton.setAlpha(0.6f);
        }
    }

    public void dismiss() {
        try { dialog.dismiss(); } catch (Throwable ignored) { }
    }
}
