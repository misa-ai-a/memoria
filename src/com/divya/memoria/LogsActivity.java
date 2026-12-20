package com.divya.memoria;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Everything the app has logged, readable and copyable, with the last crash kept apart. */
public class LogsActivity extends BaseActivity {

    @Override
    protected void onCreate(Bundle b) {
        Ui.BLUR = Prefs.blur(this);
        Ui.apply(Prefs.theme(this), Prefs.dark(this));
        setTheme(Prefs.dark(this) ? R.style.Theme_Memoria_Dark : R.style.Theme_Memoria_Light);
        super.onCreate(b);
        build();
    }

    private void build() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(Ui.background(this));

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 16), Ui.dp(this, 6));
        head.addView(Ui.actionIcon(this, R.drawable.ic_back, Ui.TEXT, Ui.ICON_ACTION, new View.OnClickListener() {
            public void onClick(View v) { finish(); }
        }));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(Ui.dp(this, 10), 0, 0, 0);
        titles.addView(Ui.heading(this, "Logs"));
        titles.addView(Ui.text(this, "What the app did, newest last", 12, Ui.DIM, false));
        head.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(head);

        final String crash = MemoriaLog.lastCrash(this);
        final String log = MemoriaLog.read(this);
        final String all = (crash.length() > 0 ? "LAST CRASH\n" + crash + "\n\n" : "") + "LOG\n" + log;

        LinearLayout actions = new LinearLayout(this);
        actions.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), Ui.dp(this, 8));
        TextView copy = Ui.pillButton(this, "Copy all", true);
        copy.setTextSize(13);
        copy.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                try {
                    ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(ClipData.newPlainText("Memoria logs", all));
                    Ui.toast(LogsActivity.this, "Copied " + all.length() + " characters");
                } catch (Throwable t) {
                    Ui.toast(LogsActivity.this, "Could not copy");
                }
            }
        });
        actions.addView(copy, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView share = Ui.pillButton(this, "Share", false);
        share.setTextSize(13);
        share.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                Intent i = new Intent(Intent.ACTION_SEND);
                i.setType("text/plain");
                i.putExtra(Intent.EXTRA_SUBJECT, "Memoria logs");
                i.putExtra(Intent.EXTRA_TEXT, all);
                try { startActivity(Intent.createChooser(i, "Share logs")); }
                catch (Throwable t) { Ui.toast(LogsActivity.this, "No app to share with"); }
            }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        slp.setMargins(Ui.dp(this, 8), 0, 0, 0);
        actions.addView(share, slp);
        root.addView(actions);

        ScrollView sc = new ScrollView(this);
        // a reading surface: DIM is too pale for body text on a light background
        TextView body = Ui.text(this, all, 10.5f, Ui.muted(), false);
        body.setTypeface(android.graphics.Typeface.MONOSPACE);
        body.setTextIsSelectable(true);
        body.setPadding(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 16), Ui.dp(this, 24));
        sc.addView(body);
        root.addView(sc, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
    }
}
