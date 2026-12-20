package com.divya.memoria;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * The delete, off the drawing thread, with a count he can read and a Stop that means it.
 *
 * Moving an item to Trash copies its bytes and then removes the original, which on this phone is
 * slow enough per item that a loop of them on the drawing thread froze the screen: no numbers, no
 * button, nothing to press. The work now runs on its own thread and reports every item, so the
 * surface can say "12 of 340" and stop between items instead of between screens.
 *
 * The job is static, so it outlives the screen that started it: leaving the gallery, rotating, or
 * coming back from another app keeps it running and the sheet comes back with it. What is already
 * in Trash stays there; Stop never pretends to undo it.
 */
public class DeleteJob {

    public static volatile DeleteJob CURRENT;
    /** set by the gallery, so a finished job can refresh the grid */
    public static Runnable onFinished;

    public final int total;
    private final List<MediaItem> items;
    public volatile int done = 0, failed = 0;
    public volatile boolean running = true, stopping = false;
    public volatile String currentName = "";

    private static Dialog sheet;
    private static TextView sheetCount, sheetCurrent, sheetNote;
    private static TextView sheetTitle, sheetCancel;
    private static Ui.ProgressLine sheetBar;
    private static DeleteJob showing;
    private static Activity sheetOwner;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private Context ctx;

    public DeleteJob(List<MediaItem> items) {
        this.items = new ArrayList<MediaItem>(items);
        this.total = this.items.size();
    }

    public static boolean busy() { return CURRENT != null && CURRENT.running; }

    public void start(final Context any) {
        final Context app = any.getApplicationContext();
        ctx = app;
        CURRENT = this;
        MemoriaLog.log("delete", "start: " + total + " items, canDelete=" + TrashStore.canDelete(app));
        new Thread(new Runnable() {
            public void run() {
                for (int i = 0; i < items.size(); i++) {
                    if (stopping) break;              // checked between items, never inside one
                    MediaItem m = items.get(i);
                    currentName = m.name == null ? (m.video ? "video" : "photo") : m.name;
                    boolean ok = false;
                    try { ok = TrashStore.moveToTrash(app, m); } catch (Throwable t) { ok = false; }
                    if (ok) done++; else failed++;
                    // one line per item, written as it happens, so a run that is stopped or killed
                    // still says what it managed and what refused
                    MemoriaLog.log("delete", (i + 1) + "/" + total + (ok ? " ok " : " FAILED ")
                            + (m.uri == null ? "no-uri" : m.uri.toString())
                            + " id=" + m.id + " rows=" + TrashStore.lastRows
                            + " stillThere=" + TrashStore.lastStillThere);
                    ui.post(new Runnable() { public void run() { refresh(); } });
                }
                running = false;
                MemoriaLog.log("delete", "end: " + done + " ok, " + failed + " failed"
                        + (stopping ? ", stopped by him" : ", ran to the end"));
                ui.post(new Runnable() {
                    public void run() {
                        dismiss();
                        announce(DeleteJob.this);
                    }
                });
            }
        }, "memoria-delete").start();
    }

    /** Stop after the item being copied right now: a half-deleted file is worse than one more. */
    public void stop() {
        stopping = true;
        refresh();
    }

    // ---- the surface ----

    /** Shows the sheet for the running job, or brings it back when he returns to the screen. */
    public static void attach(Activity a) {
        if (a == null || a.isFinishing()) return;
        DeleteJob j = CURRENT;
        if (j == null || !j.running) return;
        if (sheet != null && showing == j) { refresh(); return; }
        dismiss();
        showing = j;

        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(Ui.round(Ui.SURFACE_SOLID, 24, a));
        box.setPadding(Ui.dp(a, 20), Ui.dp(a, 18), Ui.dp(a, 20), Ui.dp(a, 16));

        sheetTitle = Ui.heading(a, "Moving to Trash");
        box.addView(sheetTitle);

        sheetCount = Ui.text(a, "", 15, Ui.TEXT, true);
        sheetCount.setPadding(0, Ui.dp(a, 10), 0, 0);
        box.addView(sheetCount);

        sheetBar = new Ui.ProgressLine(a);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, 6));
        blp.setMargins(0, Ui.dp(a, 10), 0, 0);
        box.addView(sheetBar, blp);

        sheetCurrent = Ui.text(a, "", 11, Ui.DIM, false);
        sheetCurrent.setSingleLine(true);
        sheetCurrent.setEllipsize(android.text.TextUtils.TruncateAt.END);
        sheetCurrent.setPadding(0, Ui.dp(a, 8), 0, 0);
        box.addView(sheetCurrent);

        sheetNote = Ui.text(a, "Stop finishes the item it is on, then stops. What is already in Trash stays there.", 11, Ui.DIM, false);
        sheetNote.setPadding(0, Ui.dp(a, 10), 0, 0);
        box.addView(sheetNote);

        final TextView cancel = Ui.pillButton(a, "Stop", false);
        sheetCancel = cancel;
        cancel.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { stopFromSurface(); }
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.setMargins(0, Ui.dp(a, 16), 0, 0);
        box.addView(cancel, clp);

        Dialog d = new Dialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setCancelable(false);                       // a tap outside must not hide a running job
        // back is the same request as Stop, so every way out of the sheet is honest
        d.setOnKeyListener(new android.content.DialogInterface.OnKeyListener() {
            public boolean onKey(android.content.DialogInterface dialog, int keyCode, android.view.KeyEvent e) {
                if (keyCode == android.view.KeyEvent.KEYCODE_BACK && e.getAction() == android.view.KeyEvent.ACTION_UP) {
                    stopFromSurface();
                    return true;
                }
                return false;
            }
        });
        d.setContentView(box);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0x00000000));
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.CENTER);
        }
        sheet = d;
        sheetOwner = a;
        d.show();
        Window shown = d.getWindow();
        if (shown != null) {
            int wpx = (int) (a.getResources().getDisplayMetrics().widthPixels * 0.88f);
            shown.setLayout(wpx, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        refresh();
    }

    /** That screen is going away; the job is not. Another screen showing it keeps it. */
    public static void detach(Activity a) {
        if (sheetOwner == null || a == null || sheetOwner == a) dismiss();
    }

    private static void dismiss() {
        showing = null;
        sheetOwner = null;
        if (sheet != null) {
            try { sheet.dismiss(); } catch (Throwable ignored) { }
            sheet = null;
        }
        sheetCount = null; sheetCurrent = null; sheetNote = null; sheetTitle = null; sheetBar = null;
        sheetCancel = null;
    }

    /** One Stop, from the button or from back, with the same promise both ways. */
    private static void stopFromSurface() {
        DeleteJob j = CURRENT;
        if (j == null || !j.running) { dismiss(); return; }
        j.stop();
        if (sheetCancel != null) {
            sheetCancel.setText("Stopping\u2026");
            sheetCancel.setEnabled(false);
            sheetCancel.setAlpha(0.6f);
        }
    }

    static void refresh() {
        DeleteJob j = CURRENT;
        if (j == null || sheetCount == null) return;
        int total = Math.max(1, j.total);
        sheetCount.setText(Ui.count(j.done + j.failed, "item", "items") + " of " + j.total);
        if (sheetBar != null) sheetBar.setProgress((j.done + j.failed) / (float) total);
        if (sheetCurrent != null) {
            sheetCurrent.setText(j.stopping ? "Finishing this one\u2026" : j.currentName);
        }
        if (sheetTitle != null) sheetTitle.setText(j.stopping ? "Stopping" : "Moving to Trash");
        if (sheetNote != null && j.stopping) {
            sheetNote.setText("What is already in Trash stays there. Nothing is put back.");
        }
    }

    /** The plain truth about what happened, including a stop. */
    private static void announce(DeleteJob j) {
        String msg;
        if (j.stopping) {
            msg = Ui.count(j.done, "item", "items") + " deleted, stopped";
        } else {
            msg = j.done + " moved to Trash \u00B7 30 days to put back";
        }
        if (j.failed > 0) msg += " \u00B7 " + Ui.count(j.failed, "item", "item") + " could not be moved";
        if (j.done == 0 && j.failed > 0) msg = "Nothing could be moved to Trash";
        if (j.ctx != null) Ui.toast(j.ctx, msg);
        CURRENT = null;
        Runnable done = onFinished;
        if (done != null) done.run();
    }
}
