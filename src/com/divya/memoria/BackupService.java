package com.divya.memoria;

import android.app.IntentService;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class BackupService extends IntentService {

    public interface Listener {
        void onProgress(int done, int total);
        void onDone(int uploaded, int skipped, int failed, String error);
    }

    public static Listener listener;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    public static volatile boolean running = false;

    private static final String CHANNEL = "memoria_backup";
    private static final int NOTIF_ID = 77;

    public BackupService() { super("MemoriaBackup"); }

    public static void startAuto(Context c) {
        Intent i = new Intent(c, BackupService.class);
        i.putExtra("auto", true);
        try { c.startService(i); } catch (Throwable t) { }
    }

    public static void start(Context c) {
        Intent i = new Intent(c, BackupService.class);
        i.setAction("start");
        try {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
            else c.startService(i);
        } catch (Throwable t) { }
    }

    public static void stop(Context c) {
        running = false;
        try { c.stopService(new Intent(c, BackupService.class)); } catch (Throwable t) { }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        try {
            createChannel();
            startForeground(NOTIF_ID, buildNotif("Preparing backup\u2026", 0, 0));
        } catch (Throwable t) { }
    }

    private Notification buildNotif(String text, int done, int total) {
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) b = new Notification.Builder(this, CHANNEL);
        else b = new Notification.Builder(this);
        b.setContentTitle("Memoria backup");
        b.setContentText(text);
        b.setSmallIcon(android.R.drawable.stat_sys_upload);
        if (total > 0) b.setProgress(total, done, false);
        b.setOngoing(true);
        return b.build();
    }

    @Override
    protected void onHandleIntent(Intent intent) {
        if (intent != null && "stop".equals(intent.getAction())) { running = false; return; }
        running = true;
        boolean auto = intent != null && intent.getBooleanExtra("auto", false);
        createChannel();
        notifyProgress("Preparing backup…", 0, 0);
        int uploaded = 0, skipped = 0, failed = 0;
        String error = null;
        try {
            String token = Prefs.hfToken(this);
            String repo = Prefs.hfRepo(this);
            if (token.length() < 8) throw new Exception("Add your Hugging Face token first");
            // An automatic run that the phone's state does not allow just waits for next time;
            // it must not report a failure the user never asked for.
            if (Prefs.wifiOnly(this) && !onWifi()) {
                if (auto) { running = false; stopForeground(true); return; }
                throw new Exception("Backup is set to Wi-Fi only");
            }
            if (Prefs.chargingOnly(this) && !isCharging()) {
                if (auto) { running = false; stopForeground(true); return; }
                throw new Exception("Backup is set to charging only");
            }
            // Encryption on with a short passphrase used to upload in the clear, silently.
            if (Prefs.encrypt(this) && Prefs.passphrase(this).length() < 6) {
                throw new Exception("Set a backup passphrase of at least 6 characters before backing up");
            }
            String id = HFClient.repoId(token, repo);
            HFClient.ensureRepo(token, id);
            List<MediaItem> items = MediaRepo.load(this);
            int total = items.size();
            SimpleDateFormat year = new SimpleDateFormat("yyyy", Locale.ENGLISH);
            int done = 0;
            for (MediaItem m : items) {
                if (!running) break;
                done++;
                if (BackupDb.isDone(this, m.key())) continue;
                // the file is read whole to encrypt and upload, so the cap has to fit the heap:
                // 120 MB was above what a 512 MB phone can hold with a copy for encryption
                if (m.size > maxBackupBytes()) { skipped++; continue; }
                byte[] data = read(m.uri);
                if (data == null || data.length == 0) { skipped++; continue; }
                String safeName = m.name.replaceAll("[^A-Za-z0-9._-]", "_");
                String path = (m.video ? "videos/" : "photos/") + year.format(new Date(m.dateSec * 1000L)) + "/" + safeName;
                byte[] payload = data;
                if (Prefs.encrypt(this)) {
                    try {
                        payload = Crypto.encrypt(data, Prefs.passphrase(this));
                        path = path + ".enc";
                    } catch (Throwable t) {
                        failed++;
                        continue;
                    }
                }
                try {
                    HFClient.upload(token, id, path, payload, m.mime);
                    BackupDb.mark(this, m.key(), path, payload.length);
                    uploaded++;
                } catch (Throwable t) {
                    failed++;
                }
                notifyProgress("Backing up " + done + " of " + total, done, total);
                final int d2 = done, t2 = total;
                MAIN.post(new Runnable() { public void run() { if (listener != null) listener.onProgress(d2, t2); } });
            }
            // Only a run that actually put something up counts as a backup.
            if (uploaded > 0 && error == null) Prefs.setLastBackup(this, System.currentTimeMillis());
        } catch (Throwable t) {
            error = t.getMessage() == null ? "Backup failed" : t.getMessage();
        }
        running = false;
        final int u2 = uploaded, s2 = skipped, f2 = failed;
        final String e2 = error;
        MAIN.post(new Runnable() { public void run() { if (listener != null) listener.onDone(u2, s2, f2, e2); } });
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            nm.cancel(NOTIF_ID);
        } catch (Throwable t) { }
        stopForeground(true);
    }

    private byte[] read(android.net.Uri uri) {
        try {
            InputStream in = getContentResolver().openInputStream(uri);
            if (in == null) return null;
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            return bo.toByteArray();
        } catch (Throwable t) { return null; }
    }

    private boolean isCharging() {
        try {
            android.content.IntentFilter f = new android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED);
            android.content.Intent i = registerReceiver(null, f);
            if (i == null) return true;
            int status = i.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, -1);
            return status == android.os.BatteryManager.BATTERY_STATUS_CHARGING
                    || status == android.os.BatteryManager.BATTERY_STATUS_FULL;
        } catch (Throwable t) { return true; }
    }

    private boolean onWifi() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (Build.VERSION.SDK_INT >= 23) {
                NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
                return nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
            }
            NetworkInfo ni = cm.getActiveNetworkInfo();
            return ni != null && ni.getType() == ConnectivityManager.TYPE_WIFI;
        } catch (Throwable t) { return true; }
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Cloud backup", NotificationManager.IMPORTANCE_LOW);
            nm.createNotificationChannel(ch);
        }
    }

    private void notifyProgress(String text, int done, int total) {
        try { startForeground(NOTIF_ID, buildNotif(text, done, total)); } catch (Throwable t) { }
    }

    /** Largest single file this phone can back up without risking an out-of-memory crash. */
    private static long maxBackupBytes() {
        long heap = Runtime.getRuntime().maxMemory();
        long cap = Math.min(48L * 1024 * 1024, heap / 8);   // one copy in memory, one for the encrypted form
        return Math.max(8L * 1024 * 1024, cap);
    }
}
