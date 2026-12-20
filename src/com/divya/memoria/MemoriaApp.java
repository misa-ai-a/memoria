package com.divya.memoria;

import android.app.Application;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Looper;

/** Applies the saved theme once for the whole process, so no screen can start unthemed. */
public class MemoriaApp extends Application {

    private static final int PURGE_JOB = 4121;
    @Override
    public void onCreate() {
        super.onCreate();
        // the crash handler goes in before anything else runs, so a failure below is still written
        // down even when this method is the thing that fails
        final Context app = this;
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        try {
            Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
                public void uncaughtException(final Thread t, final Throwable e) {
                    // the file comes first, so the next start can show it whatever happens here
                    try { MemoriaLog.recordCrash(app, e); } catch (Throwable ignored) { }
                    Looper main = Looper.getMainLooper();
                    boolean onDrawingThread = main != null && main.getThread() == t;
                    if (!onDrawingThread) {
                        // the thread that draws is still alive: show the screen in this session and
                        // leave the process up so the text can be read, copied and shared
                        try {
                            Intent i = new Intent(app, CrashActivity.class);
                            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                            app.startActivity(i);
                        } catch (Throwable ignored) { }
                        return;
                    }
                    // the drawing thread is gone, so nothing in this process can be drawn now.
                    // let it die the way it would have: the next start shows the log
                    if (prev != null) prev.uncaughtException(t, e);
                    else android.os.Process.killProcess(android.os.Process.myPid());
                }
            });
        } catch (Throwable ignored) { }
        // a marker that survives even a death no handler sees; MainActivity clears it once the
        // gallery is actually on screen
        try { MemoriaLog.noteBoot(this); } catch (Throwable ignored) { }
        // nothing here may take the process down: a themed process is not worth an app that
        // closes before the screen that could tell us why
        try {
            Ui.BLUR = Prefs.blur(this);
            Ui.apply(Prefs.theme(this), Prefs.dark(this));
        } catch (Throwable t) {
            try { MemoriaLog.recordCrash(this, t); } catch (Throwable ignored) { }
        }
        try { MemoriaLog.init(this); } catch (Throwable ignored) { }
        // auto-delete runs on every open, and once a day through the job below
        try {
            new Thread(new Runnable() {
                public void run() {
                    try { TrashStore.purge(MemoriaApp.this); } catch (Throwable ignored) { }
                }
            }).start();
        } catch (Throwable ignored) { }
        try { schedulePurge(); } catch (Throwable ignored) { }
    }

    /** A daily job, so the bin empties on its own even on days the app is never opened. */
    private void schedulePurge() {
        try {
            JobScheduler js = (JobScheduler) getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js == null) return;
            if (js.getPendingJob(PURGE_JOB) != null) return;
            JobInfo job = new JobInfo.Builder(PURGE_JOB, new ComponentName(this, PurgeJobService.class))
                    .setPeriodic(24L * 60 * 60 * 1000)
                    .setPersisted(true)
                    .build();
            js.schedule(job);
        } catch (Throwable ignored) { }
    }
}
