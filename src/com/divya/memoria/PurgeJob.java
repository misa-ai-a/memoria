package com.divya.memoria;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;

/**
 * Emptying the Trash for good, with the same shape as the delete and the restore: its own thread, a
 * count, the name of the item being removed, a Stop that means it, and an end state that says how
 * many went and how many stayed.
 *
 * This is the screen he goes to after a mistake, so a freeze here is the worst freeze in the app -
 * it looks exactly like the crash he was recovering from.
 */
public class PurgeJob {

    public static volatile PurgeJob CURRENT;
    /** set by the Trash screen, so the list and the grid reload when the job ends */
    public static Runnable onFinished;

    public final int total;
    private final List<TrashStore.Entry> entries;
    public volatile int done = 0, failed = 0;
    public volatile boolean running = true, stopping = false;
    public volatile String currentName = "";

    private static JobSheet sheet;
    private static PurgeJob showing;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private Context ctx;

    public PurgeJob(List<TrashStore.Entry> entries) {
        this.entries = new ArrayList<TrashStore.Entry>(entries);
        this.total = this.entries.size();
    }

    public static boolean busy() { return CURRENT != null && CURRENT.running; }

    public void start(final Context any) {
        final Context app = any.getApplicationContext();
        ctx = app;
        CURRENT = this;
        MemoriaLog.log("restore", "start: " + total + " items, write permission granted=" + TrashStore.canDelete(app));
        new Thread(new Runnable() {
            public void run() {
                for (int i = 0; i < entries.size(); i++) {
                    if (stopping) break;
                    TrashStore.Entry e = entries.get(i);
                    currentName = e.name == null ? "item" : e.name;
                    boolean ok = false;
                    try { ok = TrashStore.deleteForever(app, e); } catch (Throwable t) { ok = false; }
                    if (ok) done++; else failed++;
                    MemoriaLog.log("restore", (i + 1) + "/" + total + (ok ? " ok " : " FAILED ")
                            + currentName + " from=" + e.path);
                    ui.post(new Runnable() { public void run() { refresh(); } });
                }
                running = false;
                MemoriaLog.log("restore", "end: " + done + " put back, " + failed + " did not"
                        + (stopping ? ", stopped by him" : ", ran to the end"));
                ui.post(new Runnable() {
                    public void run() {
                        dismiss();
                        announce(PurgeJob.this);
                    }
                });
            }
        }, "memoria-purge").start();
    }

    /** Stop between items: every removal here is final, so a half-done one is worse than one more. */
    public void stop() {
        stopping = true;
        refresh();
    }

    public static void attach(Activity a) {
        if (a == null || a.isFinishing()) return;
        PurgeJob j = CURRENT;
        if (j == null || !j.running) return;
        if (sheet != null && showing == j) { refresh(); return; }
        dismiss();
        showing = j;
        sheet = JobSheet.show(a, "Removing for good",
                "Stop finishes the item it is on, then stops. What is already gone stays gone.",
                "Stop", new JobSheet.Stop() {
                    public void onStop() {
                        PurgeJob j2 = CURRENT;
                        if (j2 == null || !j2.running) { dismiss(); return; }
                        j2.stop();
                    }
                });
        refresh();
    }

    public static void detach(Activity a) {
        if (sheet == null || a == null || sheet.owner() == a) dismiss();
    }

    private static void dismiss() {
        showing = null;
        if (sheet != null) sheet.dismiss();
        sheet = null;
    }

    static void refresh() {
        PurgeJob j = CURRENT;
        if (j == null || sheet == null) return;
        sheet.update(j.done + j.failed, j.total, j.currentName, j.stopping,
                "Stopping", "What is already gone stays gone. The rest stay in Trash.");
    }

    /** How many came back, how many stayed, and whether he stopped it - nothing vaguer than that. */
    private static void announce(PurgeJob j) {
        String msg;
        if (j.stopping) {
            msg = Ui.count(j.done, "item", "items") + " removed for good, stopped";
            if (j.total - j.done > 0) msg += " \u00B7 " + (j.total - j.done) + " still in Trash";
        } else {
            msg = Ui.count(j.done, "item", "items") + " removed for good";
            if (j.failed > 0) msg += " \u00B7 " + Ui.count(j.failed, "item", "item") + " could not be";
        }
        if (j.done == 0 && j.failed > 0) msg = "Nothing could be removed";
        if (j.ctx != null) Ui.toast(j.ctx, msg);
        CURRENT = null;
        Runnable done = onFinished;
        if (done != null) done.run();
    }
}
