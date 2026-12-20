package com.divya.memoria;

import android.app.Activity;
import android.app.WallpaperManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Shows the photo exactly as the home and lock screen will crop it, then applies on confirm. */
public class WallpaperActivity extends BaseActivity {

    public static Uri TARGET;

    private Bitmap photo;
    private int which = WallpaperManager.FLAG_SYSTEM | WallpaperManager.FLAG_LOCK;
    private LinearLayout chipsRow;
    private ImageView preview;
    private TextView applyLabel;

    @Override
    protected void onCreate(Bundle b) {
        Ui.BLUR = Prefs.blur(this);
        Ui.apply(Prefs.theme(this), Prefs.dark(this));
        setTheme(Prefs.dark(this) ? R.style.Theme_Memoria_Dark : R.style.Theme_Memoria_Light);
        super.onCreate(b);
        if (TARGET == null) { Ui.toast(this, "No photo for the wallpaper"); finish(); return; }
        build();
        load();
    }

    private void build() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);

        preview = new ImageView(this);
        preview.setScaleType(ImageView.ScaleType.CENTER_CROP);
        root.addView(preview, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        View scrim = new View(this);
        scrim.setBackgroundColor(0x8C000000);   // 55%: the photo has to be visible; the clock and sheet keep their own contrast
        root.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout clockBox = new LinearLayout(this);
        clockBox.setOrientation(LinearLayout.VERTICAL);
        clockBox.setGravity(Gravity.CENTER_HORIZONTAL);
        clockBox.setPadding(0, Ui.dp(this, 54), 0, 0);
        TextView clock = Ui.text(this, new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date()),
                54, 0xFFFFFFFF, true);
        clock.setShadowLayer(12f, 0f, 2f, 0x99000000);
        TextView day = Ui.text(this, new SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(new Date()),
                14, 0xF2FFFFFF, false);
        day.setShadowLayer(10f, 0f, 2f, 0x99000000);
        clockBox.addView(clock);
        clockBox.addView(day);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        root.addView(clockBox, clp);

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setBackground(Ui.roundStroke(Ui.SURFACE, 26, Ui.STROKE, this));
        bottom.setPadding(Ui.dp(this, 20), Ui.dp(this, 18), Ui.dp(this, 20), Ui.dp(this, 22));

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = Ui.text(this, "Wallpaper preview", 15, 0xFFFFFFFF, true);
        titleRow.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        // one exit shape across every tool screen: 20 dp glyph in an 8 dp pad = the same 36 dp target
        android.widget.ImageView close = Ui.icon(this, R.drawable.ic_close, 0xFFFFFFFF, 20);
        close.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
        close.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { finish(); }
        });
        titleRow.addView(close);
        bottom.addView(titleRow);

        chipsRow = new LinearLayout(this);
        chipsRow.setOrientation(LinearLayout.HORIZONTAL);
        chipsRow.setPadding(0, Ui.dp(this, 12), 0, 0);
        bottom.addView(chipsRow);
        buildChips();

        TextView apply = Ui.text(this, "Set wallpaper", 15, 0xFFFFFFFF, true);
        applyLabel = apply;
        apply.setGravity(Gravity.CENTER);
        apply.setBackground(Ui.pill(this));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 50));
        alp.setMargins(0, Ui.dp(this, 14), 0, 0);
        apply.setLayoutParams(alp);
        apply.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { commit(); }
        });
        bottom.addView(apply);

        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.gravity = Gravity.BOTTOM;
        blp.setMargins(Ui.dp(this, 12), 0, Ui.dp(this, 12), Ui.dp(this, 14));
        root.addView(bottom, blp);
        setContentView(root);
    }

    private void buildChips() {
        chipsRow.removeAllViews();
        String[] names = {"Home screen", "Lock screen", "Both"};
        final int[] flags = {WallpaperManager.FLAG_SYSTEM, WallpaperManager.FLAG_LOCK,
                WallpaperManager.FLAG_SYSTEM | WallpaperManager.FLAG_LOCK};
        for (int i = 0; i < names.length; i++) {
            final int f = flags[i];
            TextView chip = Ui.chip(this, names[i], which == f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, Ui.dp(this, 8), 0);
            chip.setLayoutParams(lp);
            chip.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { which = f; buildChips(); }
            });
            chipsRow.addView(chip);
        }
    }

    private void load() {
        new Thread(new Runnable() {
            public void run() {
                final Bitmap bmp = Img.load(WallpaperActivity.this, TARGET, 2400);
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (bmp == null) {
                            Ui.toast(WallpaperActivity.this, "Could not load this photo");
                            finish();
                            return;
                        }
                        photo = bmp;
                        preview.setImageBitmap(bmp);
                    }
                });
            }
        }).start();
    }

    private void commit() {
        if (photo == null) { Ui.toast(this, "Still loading the photo"); return; }
        try {
            WallpaperManager.getInstance(this).setBitmap(photo, null, true, which);
            Ui.toast(this, which == WallpaperManager.FLAG_SYSTEM ? "Set on the home screen"
                    : (which == WallpaperManager.FLAG_LOCK ? "Set on the lock screen" : "Set on both screens"));
            finish();
        } catch (Throwable t) {
            Ui.toast(this, "Could not set wallpaper");
        }
    }

    @Override
    protected void onDestroy() {
        TARGET = null;  // no draft kept after the screen closes
        try { if (photo != null) photo.recycle(); } catch (Throwable t) { }
        super.onDestroy();
    }
}
