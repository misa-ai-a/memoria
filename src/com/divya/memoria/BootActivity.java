package com.divya.memoria;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/**
 * The first thing that starts, before anything else in the app.
 *
 * It decides one thing and then gets out of the way: if the last run wrote a crash down, or the
 * app has started twice without ever reaching the gallery, open the crash screen; otherwise hand
 * over to the gallery. All of the screen itself lives in CrashActivity.
 */
public class BootActivity extends Activity {

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        String crash = "";
        try { crash = MemoriaLog.lastCrash(this); } catch (Throwable t) { crash = ""; }
        if (crash != null && crash.trim().length() > 0) {
            try {
                startActivity(new Intent(this, CrashActivity.class));
                finish();
                return;
            } catch (Throwable t) {
                try { MemoriaLog.recordCrash(this, t); } catch (Throwable ignored) { }
            }
        }
        // no exception was recorded, but the app has started twice and never reached the gallery:
        // that is a death no handler of ours sees, and the log tail is all there is to show
        int failures = 0;
        String tail = "";
        try {
            failures = MemoriaLog.bootFailures(this);
            if (failures >= 2) tail = MemoriaLog.tail(this, 6000);
        } catch (Throwable ignored) { }
        if (failures >= 2) {
            try {
                Intent i = new Intent(this, CrashActivity.class);
                i.putExtra(CrashActivity.EXTRA_HEADING, "Memoria did not finish starting");
                i.putExtra(CrashActivity.EXTRA_SENTENCE,
                        "It has stopped before the gallery opened " + failures + " times in a row. "
                                + "Nothing was written as an exception, so this is the log up to the "
                                + "moment it stopped.");
                i.putExtra(CrashActivity.EXTRA_TEXT, tail);
                startActivity(i);
                finish();
                return;
            } catch (Throwable t) {
                try { MemoriaLog.recordCrash(this, t); } catch (Throwable ignored) { }
            }
        }
        openApp();
    }

    /** Normal start: hand over to the gallery and get out of the way. */
    private void openApp() {
        try {
            startActivity(new Intent(this, MainActivity.class));
        } catch (Throwable t) {
            try { MemoriaLog.recordCrash(this, t); } catch (Throwable ignored) { }
        }
        finish();
    }
}
