package com.divya.memoria;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;

/**
 * The crash screen. Shown at the moment the app fails when the failure was caught where it
 * happened, and on the next start when nothing could be shown at the time.
 *
 * Plain Android widgets only on purpose: no theme code, no glass, no thumbnails, nothing the
 * rest of the app could take down with it.
 */
public class CrashActivity extends Activity {

    public static final String EXTRA_TEXT = "text";
    public static final String EXTRA_HEADING = "heading";
    public static final String EXTRA_SENTENCE = "sentence";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        String heading = null, sentence = null, body = null;
        try {
            Intent i = getIntent();
            if (i != null) {
                heading = i.getStringExtra(EXTRA_HEADING);
                sentence = i.getStringExtra(EXTRA_SENTENCE);
                body = i.getStringExtra(EXTRA_TEXT);
            }
        } catch (Throwable ignored) { }
        if (body == null || body.trim().length() == 0) {
            try { body = MemoriaLog.lastCrash(this); } catch (Throwable t) { body = ""; }
        }
        if (heading == null || heading.trim().length() == 0) heading = "Memoria closed unexpectedly";
        if (sentence == null || sentence.trim().length() == 0) {
            sentence = "This is what happened. Copy it and send it, or share it.";
        }
        try {
            showScreen(heading, sentence, body);
        } catch (Throwable t) {
            try { MemoriaLog.recordCrash(this, t); } catch (Throwable ignored) { }
            try { showPlain(body); } catch (Throwable ignored) { }
        }
    }

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics());
    }

    private void showScreen(String heading, String sentence, String bodyText) {
        int bg = Color.rgb(7, 7, 11);
        int text = Color.rgb(245, 243, 255);
        int dim = Color.rgb(158, 155, 178);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg);
        root.setPadding(dp(20), dp(28), dp(20), dp(16));

        TextView title = new TextView(this);
        title.setText(heading);
        title.setTextColor(text);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText(sentence);
        sub.setTextColor(dim);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        sub.setPadding(0, dp(8), 0, dp(12));
        root.addView(sub);

        String shown = bodyText == null ? "" : bodyText.trim();
        if (shown.length() == 0) shown = "Nothing was written down this time.";
        final String copy = shown;

        TextView body = new TextView(this);
        body.setText(shown.length() > 40000 ? shown.substring(0, 40000) : shown);
        body.setTextColor(text);
        body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        body.setTypeface(Typeface.MONOSPACE);
        body.setTextIsSelectable(true);

        ScrollView sc = new ScrollView(this);
        sc.setBackgroundColor(Color.rgb(18, 18, 22));
        sc.setPadding(dp(10), dp(10), dp(10), dp(10));
        sc.addView(body, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(sc, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(12), 0, 0);

        Button copyAll = new Button(this);
        copyAll.setText("Copy all");
        copyAll.setAllCaps(false);
        copyAll.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                try {
                    ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Memoria crash", copy));
                    Toast.makeText(CrashActivity.this, "Copied", Toast.LENGTH_SHORT).show();
                } catch (Throwable t) {
                    Toast.makeText(CrashActivity.this, "Could not copy", Toast.LENGTH_SHORT).show();
                }
            }
        });
        row.addView(copyAll, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button share = new Button(this);
        share.setText("Share");
        share.setAllCaps(false);
        share.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                try {
                    Intent i = new Intent(Intent.ACTION_SEND);
                    i.setType("text/plain");
                    i.putExtra(Intent.EXTRA_SUBJECT, "Memoria crash");
                    i.putExtra(Intent.EXTRA_TEXT, copy);
                    startActivity(Intent.createChooser(i, "Share crash"));
                } catch (Throwable t) {
                    Toast.makeText(CrashActivity.this, "Could not share", Toast.LENGTH_SHORT).show();
                }
            }
        });
        row.addView(share, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(row);

        Button open = new Button(this);
        open.setText("Open Memoria anyway");
        open.setAllCaps(false);
        open.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { openApp(); }
        });
        root.addView(open, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(root);
    }

    /** Last resort if the screen could not be built: one selectable text view. */
    private void showPlain(String crash) {
        TextView t = new TextView(this);
        t.setText(crash == null ? "" : crash);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        t.setTypeface(Typeface.MONOSPACE);
        t.setTextColor(Color.WHITE);
        t.setBackgroundColor(Color.BLACK);
        t.setTextIsSelectable(true);
        t.setPadding(dp(12), dp(12), dp(12), dp(12));
        ScrollView sc = new ScrollView(this);
        sc.addView(t);
        setContentView(sc);
    }

    /**
     * Keep the crash on screen as the previous one, so a second failure writes a fresh entry
     * instead of the app showing the same screen forever.
     */
    private void openApp() {
        try {
            File dir = new File(getFilesDir(), "logs");
            File last = new File(dir, "last-crash.txt");
            if (last.exists()) {
                File prev = new File(dir, "prev-crash.txt");
                if (prev.exists()) prev.delete();
                last.renameTo(prev);
            }
        } catch (Throwable ignored) { }
        try { MemoriaLog.clearBoot(this); } catch (Throwable ignored) { }
        try {
            startActivity(new Intent(this, MainActivity.class));
        } catch (Throwable t) {
            try { MemoriaLog.recordCrash(this, t); } catch (Throwable ignored) { }
        }
        finish();
    }
}
