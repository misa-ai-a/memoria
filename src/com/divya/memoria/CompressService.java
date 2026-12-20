package com.divya.memoria;

import android.app.IntentService;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Compress runs here, not in the screen, so leaving the screen never loses work and the
 * notification can carry the same progress and the same Stop. The screen only reads {@link #JOB}.
 */
public class CompressService extends IntentService {

    public static final int ST_DONE = 0, ST_SKIPPED = 1, ST_FAILED = 2;

    public static class Entry {
        public String name = "";
        public String note = "";
        public int status;
        public MediaItem item;   // so a skipped item can be run again without guessing
    }

    /** One compress run: counters, the item being worked on, and one line per finished item. */
    public static class Job {
        public final List<MediaItem> items = new ArrayList<MediaItem>();
        public final List<Entry> log = new ArrayList<Entry>();
        /** The file saved most recently, so the finished screen can open it instead of a hunt. */
        public volatile String lastSavedUri = null;
        public int total;
        public int done, skipped, failed;
        public long savedBytes;
        public long grewBytes;
        /** Compress anyway: write a copy even when it is not smaller. */
        public boolean force;
        public long beforeBytes;
        public String current = "";
        public int itemPct = 0;
        public boolean running, stopRequested, finished;

        public int processed() { return log.size(); }
    }

    public interface Listener { void onCompressChanged(); }

    public static volatile Job JOB;
    public static Listener listener;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static final String CHANNEL = "memoria_compress";
    private static final int NOTIF_ID = 78;
    private static final int NOTIF_DONE = 79;

    private long lastNotifAt = 0;

    public CompressService() { super("MemoriaCompress"); }

    public static boolean isRunning() {
        Job j = JOB;
        return j != null && j.running;
    }

    public static void start(Context c, long target, int format, boolean maxSave, boolean stripMeta,
                             boolean force, List<MediaItem> items) {
        Job j = new Job();
        j.items.addAll(items);
        j.total = j.items.size();
        JOB = j;
        Intent i = new Intent(c, CompressService.class);
        i.setAction("start");
        i.putExtra("target", target);
        i.putExtra("format", format);
        i.putExtra("maxSave", maxSave);
        i.putExtra("stripMeta", stripMeta);
        i.putExtra("force", force);
        try {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
            else c.startService(i);
        } catch (Throwable t) {
            j.running = false;
            j.finished = true;
            j.current = "";
        }
    }

    /** The Stop button and the notification action both land here: finish this one, then stop. */
    public static void requestStop() {
        Job j = JOB;
        if (j == null || !j.running) return;
        j.stopRequested = true;
        MAIN.post(new Runnable() { public void run() { if (listener != null) listener.onCompressChanged(); } });
    }

    private static void poke() {
        MAIN.post(new Runnable() {
            public void run() { if (listener != null) listener.onCompressChanged(); }
        });
    }

    @Override
    public void onCreate() {
        super.onCreate();
        if (JOB == null) { stopSelf(); return; }
        try {
            createChannel();
            startForeground(NOTIF_ID, buildNotif("Preparing\u2026", 0, 0, false));
        } catch (Throwable t) { }
    }

    /** A stop from the notification must not wait behind the run, so it is caught before the queue. */
    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "stop".equals(intent.getAction())) {
            Job j = JOB;
            if (j != null && j.running) {
                j.stopRequested = true;
                notifyProgress(j, true);
                poke();
            }
            return START_NOT_STICKY;
        }
        return super.onStartCommand(intent, flags, startId);
    }

    @Override
    protected void onHandleIntent(Intent intent) {
        if (intent == null || !"start".equals(intent.getAction())) return;
        final Job job = JOB;
        if (job == null || job.running || job.finished) return;

        final long target = intent.getLongExtra("target", 1024 * 1024);
        final int format = intent.getIntExtra("format", Compressor.FORMAT_JPEG);
        final boolean maxSave = intent.getBooleanExtra("maxSave", false);
        final boolean stripMeta = intent.getBooleanExtra("stripMeta", false);
        final boolean force = intent.getBooleanExtra("force", false);
        if (JOB != null) JOB.force = force;

        PowerManager.WakeLock lock = null;
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            lock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "memoria:compress");
            lock.acquire(30 * 60 * 1000L);
        } catch (Throwable t) { lock = null; }

        job.running = true;
        job.stopRequested = false;
        notifyProgress(job, true);
        poke();

        for (int i = 0; i < job.items.size(); i++) {
            if (job.stopRequested) break;
            MediaItem m = job.items.get(i);
            job.current = m.name == null ? "item" : m.name;
            job.itemPct = 0;
            job.beforeBytes += Math.max(0, m.size);
            notifyProgress(job, true);
            poke();

            Entry e = new Entry();
            e.name = job.current;
            e.item = m;
            try {
                if (m.video) compressVideo(job, m, maxSave, e);
                else compressPhoto(job, m, target, format, maxSave, stripMeta, e);
            } catch (Throwable t) {
                e.status = ST_FAILED;
                e.note = "failed";
            }
            if (e.status == ST_DONE) job.done++;
            else if (e.status == ST_SKIPPED) job.skipped++;
            else job.failed++;
            job.itemPct = 0;
            job.log.add(e);
            notifyProgress(job, true);
            poke();
        }

        job.running = false;
        job.finished = true;
        job.current = "";
        poke();
        finishNotification(job);
        try { if (lock != null && lock.isHeld()) lock.release(); } catch (Throwable t) { }
        stopForeground(true);
        stopSelf();
    }

    private void compressPhoto(Job job, MediaItem m, long target, int format, boolean maxSave,
                               boolean stripMeta, Entry e) {
        Compressor.Result res = Compressor.compress(this, m.uri, target, format, maxSave, stripMeta);
        if (res == null || res.data == null) {
            e.status = ST_FAILED;
            e.note = "could not be read";
            return;
        }
        long before = m.size > 0 ? m.size : res.data.length;
        boolean bigger = res.data.length >= before;
        // stripping metadata is a reason to write a copy even when there is no size to gain,
        // and Compress anyway is his call; only an ordinary run skips a file it cannot shrink
        if (bigger && !job.force && !stripMeta) {
            e.status = ST_SKIPPED;
            e.note = "already small \u00B7 " + Ui.size(before);
            return;
        }
        String base = m.name == null ? "photo" : m.name;
        int dot = base.lastIndexOf('.');
        if (dot > 0) base = base.substring(0, dot);
        Uri saved = Save.bytes(this, res.data, base + "_c" + Compressor.ext(format));
        if (saved == null) {
            e.status = ST_FAILED;
            e.note = "could not be saved";
            return;
        }
        if (res.data.length < before) job.savedBytes += before - res.data.length;
        else job.grewBytes += res.data.length - before;
        job.lastSavedUri = saved.toString();
        e.status = ST_DONE;
        e.note = Ui.size(before) + " \u2192 " + Ui.size(res.data.length)
                + (bigger ? " \u00B7 larger than the original" : "")
                + (stripMeta ? " \u00B7 metadata removed" : "")
                + " \u00B7 q" + res.quality;
    }

    private void compressVideo(final Job job, MediaItem m, boolean maxSave, Entry e) throws Exception {
        VideoCompressor.Result vr = VideoCompressor.compress(this, m.uri, maxSave, new VideoCompressor.Callback() {
            public boolean isCancelled() { return false; }   // Stop finishes this item first
            public void onProgress(int pct, String stage) {
                job.itemPct = pct;
                notifyProgress(job, false);
                poke();
            }
        });
        long before = m.size > 0 ? m.size : vr.bytes;
        if (vr.bytes >= before && !job.force) {
            try { vr.file.delete(); } catch (Throwable ignored) { }
            e.status = ST_SKIPPED;
            e.note = "already small \u00B7 " + Ui.size(before);
            return;
        }
        // copied straight from the temp file: a long video never has to fit in memory
        Uri saved = Save.file(this, vr.file, "Memoria_video_" + Save.stamp() + ".mp4");
        try { vr.file.delete(); } catch (Throwable ignored) { }
        if (saved == null) {
            e.status = ST_FAILED;
            e.note = "could not be saved";
            return;
        }
        job.savedBytes += before - vr.bytes;
        job.lastSavedUri = saved.toString();
        e.status = ST_DONE;
        e.note = Ui.size(before) + " \u2192 " + Ui.size(vr.bytes) + " \u00B7 " + vr.width + "\u00D7" + vr.height;
    }

    private byte[] readFile(File f) {
        try {
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            return bo.toByteArray();
        } catch (Throwable t) { return null; }
    }

    // ---- notification ----

    private int overallPct(Job j) {
        if (j.total <= 0) return 0;
        float per = 100f / j.total;
        float p = j.processed() * per + (j.itemPct / 100f) * per;
        return Math.max(0, Math.min(100, Math.round(p)));
    }

    private String notifText(Job j) {
        if (j.stopRequested) return "Stopping after this one \u00B7 " + j.processed() + " of " + j.total;
        return j.processed() + " of " + j.total + (j.current.length() > 0 ? " \u00B7 " + j.current : "");
    }

    private Notification buildNotif(String text, int pct, int total, boolean withStop) {
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) b = new Notification.Builder(this, CHANNEL);
        else b = new Notification.Builder(this);
        b.setContentTitle("Memoria compress");
        b.setContentText(text);
        b.setSmallIcon(android.R.drawable.stat_sys_download);
        if (total > 0) b.setProgress(100, pct, false);
        b.setOngoing(true);
        b.setOnlyAlertOnce(true);
        Intent open = new Intent(this, CompressActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        b.setContentIntent(PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        if (withStop) {
            Intent stop = new Intent(this, CompressService.class);
            stop.setAction("stop");
            b.addAction(new Notification.Action.Builder(
                    android.R.drawable.ic_menu_close_clear_cancel, "Stop",
                    PendingIntent.getService(this, 1, stop,
                            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE)).build());
        }
        return b.build();
    }

    private void notifyProgress(Job j, boolean force) {
        long now = System.currentTimeMillis();
        if (!force && now - lastNotifAt < 900) return;   // a frame-by-frame video must not flood this
        lastNotifAt = now;
        try {
            startForeground(NOTIF_ID, buildNotif(notifText(j), overallPct(j), j.total, !j.stopRequested));
        } catch (Throwable t) { }
    }

    private void finishNotification(Job j) {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            Notification.Builder b;
            if (Build.VERSION.SDK_INT >= 26) b = new Notification.Builder(this, CHANNEL);
            else b = new Notification.Builder(this);
            b.setContentTitle(j.stopRequested ? "Compress stopped" : "Compress finished");
            b.setContentText(summaryText(j));
            b.setSmallIcon(android.R.drawable.stat_sys_download_done);
            b.setAutoCancel(true);
            Intent open = new Intent(this, CompressActivity.class);
            open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            b.setContentIntent(PendingIntent.getActivity(this, 0, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
            nm.notify(NOTIF_DONE, b.build());
        } catch (Throwable t) { }
    }

    public static String summaryText(Job j) {
        // everything skipped is not a failure, it is a dead end he can get out of: say how
        if (j.done == 0 && j.failed == 0 && j.skipped > 0) {
            return "Nothing to gain at this size \u00B7 lower the target, or compress anyway";
        }
        StringBuilder sb = new StringBuilder();
        sb.append(Ui.count(j.done, "photo", "photos")).append(j.grewBytes > 0 ? " saved" : " smaller");
        if (j.skipped > 0) sb.append(" \u00B7 ").append(j.skipped).append(" already small");
        if (j.failed > 0) sb.append(" \u00B7 ").append(j.failed).append(" failed");
        if (j.savedBytes > 0) sb.append(" \u00B7 ").append(Ui.size(j.savedBytes)).append(" saved");
        if (j.grewBytes > 0) sb.append(" \u00B7 ").append(Ui.size(j.grewBytes)).append(" larger");
        return sb.toString();
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Compress", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
    }
}
