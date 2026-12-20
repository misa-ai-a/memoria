package com.divya.memoria;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;

/**
 * The delete, off the drawing thread, with a count he can read and a Stop that means it.
 *
 * Moving an item to Trash copies its bytes and then removes the original, which on this phone is
 * slow enough per item that a loop of them on the drawing thread froze the screen: no numbers, no
 * button, nothing to press. The work runs on its own thread and reports every item, so the surface
 * can say "12 of 340" and stop between items instead of between screens.
 *
 * The job is static, so it outlives the screen that started it: leaving the gallery, rotating, or
 * coming back from another app keeps it running and the sheet comes back with it. What is already
 * in Trash stays there; Stop never pretends to undo it.
 */
public class DeleteJob {

    public static volatile DeleteJob CURRENT;
    /** what the last run ended with, so the gallery can decide what to do with the selection */
    public static volatile int LAST_DONE = 0, LAST_FAILED = 0, LAST_ON_CARD = 0, LAST_VOLUME_GONE = 0,
            LAST_CLEANED = 0, LAST_CLEAN_FAILED = 0;
    /** the keys of the items that did not move: what stays selected, so a retry is one tap */
    public static volatile java.util.List<String> LAST_FAILED_KEYS = new java.util.ArrayList<String>();
    public static volatile boolean LAST_BLOCKED = false;
    /** set by the gallery, so a finished job can refresh the grid */
    public static Runnable onFinished;

    public final int total;
    private final List<MediaItem> items;
    public volatile int done = 0, failed = 0;
    public volatile boolean running = true, stopping = false;
    public volatile String currentName = "";
    /** set once a per-item failure shows the phone refusing while the permission looks granted */
    public volatile boolean blocked = false;
    /** failures that are only waiting for him to allow the memory card once */
    public volatile int onCard = 0, volumeGone = 0, cleaned = 0, cleanFailed = 0;
    /** written on the worker thread, read once it has finished */
    public final java.util.List<String> failedKeys = new java.util.ArrayList<String>();

    private static JobSheet sheet;
    private static DeleteJob showing;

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
        MemoriaLog.log("delete", "start: " + total + " items, write permission granted=" + TrashStore.canDelete(app));
        MemoriaLog.log("delete", "probe: " + TrashStore.probe(app,
                this.items.isEmpty() ? null : this.items.get(0).path));
        new Thread(new Runnable() {
            public void run() {
                for (int i = 0; i < items.size(); i++) {
                    if (stopping) break;              // checked between items, never inside one
                    MediaItem m = items.get(i);
                    currentName = m.name == null ? (m.video ? "video" : "photo") : m.name;
                    boolean ok = false;
                    try { ok = TrashStore.moveToTrash(app, m); } catch (Throwable t) { ok = false; }
                    if (ok) done++;
                    else {
                        failed++;
                        // a row whose file is gone is not something he still needs to delete
                        if (!TrashStore.lastCleaned) failedKeys.add(m.key());
                    }
                    // one line per item, written as it happens, so a run that is stopped or killed
                    // still says what it managed and what refused
                    if (!ok && TrashStore.lastBlocked) blocked = true;
                    if (!ok && TrashStore.lastCardBlocked) onCard++;
                    if (!ok && TrashStore.lastVolumeGone) volumeGone++;
                    if (!ok && TrashStore.lastCleaned) cleaned++;
                    if (!ok && TrashStore.lastCleanFailed) cleanFailed++;
                    MemoriaLog.log("delete", (i + 1) + "/" + total + (ok ? " moved " : " FAILED ")
                            + (m.name == null ? "(no name)" : m.name)
                            + " | " + (m.uri == null ? "no uri" : m.uri.toString())
                            + " | id=" + m.id
                            + " | rows removed=" + TrashStore.lastRows
                            + " | gallery still lists it=" + (TrashStore.lastStillThere ? "yes" : "no")
                            + " | plain file delete=" + (TrashStore.lastFileDelete ? "worked" : "failed")
                            + " | phone says " + TrashStore.opWriteWords(TrashStore.lastOpWrite)
                            + (TrashStore.lastPath.length() > 0 ? " | path=" + TrashStore.lastPath : "")
                            + " | " + Volumes.words(app, m.path)
                            + (TrashStore.lastReason.length() > 0 ? " | why=" + TrashStore.lastReason : "")
                            + (TrashStore.lastError.length() > 0 ? " | error=" + TrashStore.lastError.trim() : "")
                            + (TrashStore.lastBlocked
                                ? " | nothing was removed although the permission is granted" : ""));
                    ui.post(new Runnable() { public void run() { refresh(); } });
                }
                running = false;
                MemoriaLog.log("delete", "end: " + done + " moved, " + failed + " did not"
                        + (onCard > 0 ? ", " + onCard + " on the memory card with no access" : "")
                        + (volumeGone > 0 ? ", " + volumeGone + " on a card that is not in the phone" : "")
                        + (cleaned > 0 ? ", " + cleaned + " entries cleaned" : "")
                        + (blocked ? ", phone blocking deletes" : "")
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
        sheet = JobSheet.show(a, "Moving to Trash",
                "Stop finishes the item it is on, then stops. What is already in Trash stays there.",
                "Stop", new JobSheet.Stop() {
                    public void onStop() {
                        DeleteJob j2 = CURRENT;
                        if (j2 == null || !j2.running) { dismiss(); return; }
                        j2.stop();
                    }
                });
        refresh();
    }

    /** That screen is going away; the job is not. Another screen showing it keeps it. */
    public static void detach(Activity a) {
        if (sheet == null || a == null || sheet.owner() == a) dismiss();
    }

    private static void dismiss() {
        showing = null;
        if (sheet != null) sheet.dismiss();
        sheet = null;
    }

    static void refresh() {
        DeleteJob j = CURRENT;
        if (j == null || sheet == null) return;
        sheet.update(j.done + j.failed, j.total, j.currentName, j.stopping,
                "Stopping", "What is already in Trash stays there. Nothing is put back.");
    }

    /** The plain truth about what happened, including a stop. */
    private static void announce(DeleteJob j) {
        LAST_DONE = j.done;
        LAST_FAILED = j.failed;
        LAST_BLOCKED = j.blocked;
        LAST_ON_CARD = j.onCard;
        LAST_VOLUME_GONE = j.volumeGone;
        LAST_CLEANED = j.cleaned;
        LAST_CLEAN_FAILED = j.cleanFailed;
        LAST_FAILED_KEYS = new java.util.ArrayList<String>(j.failedKeys);
        String msg;
        if (j.cleanFailed > 0 && j.done == 0) {
            // the photo is not on the phone and the entry would not go: say that, not something tidy
            msg = j.cleanFailed + (j.cleanFailed == 1
                    ? " photo is not on the phone \u00B7 its entry could not be removed"
                    : " photos are not on the phone \u00B7 their entries could not be removed");
            if (j.ctx != null) Ui.toast(j.ctx, msg);
            CURRENT = null;
            Runnable afterFail = onFinished;
            if (afterFail != null) afterFail.run();
            return;
        }
        if (j.done == 0 && j.failed > 0 && j.cleaned == j.failed) {
            msg = j.cleaned + (j.cleaned == 1
                    ? " entry was not on the phone any more \u00B7 its entry was cleaned"
                    : " entries were not on the phone any more \u00B7 their entries were cleaned");
            if (j.ctx != null) Ui.toast(j.ctx, msg);
            CURRENT = null;
            Runnable afterClean = onFinished;
            if (afterClean != null) afterClean.run();
            return;
        }
        if (j.done == 0 && j.failed > 0 && j.volumeGone == j.failed) {
            // they are not here: the volume they name is not in the phone
            msg = "These were on a memory card that is not in the phone";
            if (j.ctx != null) Ui.toast(j.ctx, msg);
            CURRENT = null;
            Runnable afterGone = onFinished;
            if (afterGone != null) afterGone.run();
            return;
        }
        if (j.done == 0 && j.failed > 0 && j.onCard == j.failed) {
            // every one of them is on the card and the app has not been given the folder yet
            msg = "These are on the memory card \u00B7 " + j.failed + " still selected \u00B7 "
                    + "allow the folder once and they can go";
            if (j.ctx != null) Ui.toast(j.ctx, msg);
            CURRENT = null;
            Runnable afterCard = onFinished;
            if (afterCard != null) afterCard.run();
            return;
        }
        if (j.done == 0 && j.failed > 0 && j.blocked) {
            // the permission is granted and the phone still refuses: name the block, not the symptom
            msg = "Your phone is blocking Memoria from removing files \u00B7 " + j.failed + " still selected";
            if (j.ctx != null) Ui.toast(j.ctx, msg);
            CURRENT = null;
            Runnable after = onFinished;
            if (after != null) after.run();
            return;
        }
        if (j.stopping) {
            msg = Ui.count(j.done, "item", "items") + " deleted, stopped";
        } else if (j.done == 0 && j.failed > 0) {
            msg = "Nothing could be moved to Trash";
        } else {
            msg = j.done + " moved to Trash" + (j.failed == 0 ? " \u00B7 30 days to put back" : "");
        }
        // two numbers, never one he has to subtract: what moved, and what is still selected
        if (j.failed > 0) msg += " \u00B7 " + j.failed + " still selected";
        if (j.failed > 0 && j.blocked && !(j.done == 0)) msg += " \u00B7 your phone is blocking the rest";
        if (j.cleaned > 0) msg += " \u00B7 " + j.cleaned + " entries cleaned";
        if (j.cleanFailed > 0) msg += " \u00B7 " + j.cleanFailed + " entries could not be removed";
        if (j.failed > 0 && j.onCard > 0 && j.onCard < j.failed) msg += " (" + j.onCard + " on the memory card)";
        if (j.failed > 0 && j.volumeGone > 0 && j.volumeGone < j.failed) {
            msg += " (" + j.volumeGone + " on a card that is not in the phone)";
        }
        if (j.ctx != null) Ui.toast(j.ctx, msg);
        CURRENT = null;
        Runnable done = onFinished;
        if (done != null) done.run();
    }
}
