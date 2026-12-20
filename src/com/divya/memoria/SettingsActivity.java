package com.divya.memoria;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.HorizontalScrollView;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

public class SettingsActivity extends BaseActivity {

    @Override
    protected void onCreate(Bundle b) {
        Ui.BLUR = Prefs.blur(this);
        Ui.apply(Prefs.theme(this), Prefs.dark(this));
        setTheme(Prefs.dark(this) ? R.style.Theme_Memoria_Dark : R.style.Theme_Memoria_Light);
        super.onCreate(b);
        build();
    }

    private static final int REQ_CARD = 106;
    private TextView trashCountText;
    private TextView cardText;

    private TextView storageText;

    /** What the phone reports about its own storage and its card, in one line, no interpretation. */
    private String storageLine() {
        String phone;
        try {
            String st = android.os.Environment.getExternalStorageState();
            phone = "mounted".equals(st) ? "ready" : st;
        } catch (Throwable t) {
            phone = "unknown";
        }
        boolean card = false;
        try {
            java.io.File[] dirs = getExternalFilesDirs(null);
            for (int i = 1; i < dirs.length; i++) if (dirs[i] != null) card = true;
        } catch (Throwable ignored) { }
        return "Phone storage " + phone + " \u00B7 Memory card " + (card ? "in the phone" : "not in the phone");
    }

    private String cardLine() {
        if (CardStore.has(this)) return "Allowed \u00B7 tap to pick a different folder";
        return "Allow Memoria to remove photos from the memory card";
    }

    @Override
    protected void onActivityResult(int req, int res, android.content.Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_CARD) {
            android.net.Uri picked = (res == RESULT_OK && data != null) ? data.getData() : null;
            if (picked != null && CardStore.take(this, picked)) Ui.toast(this, "Memory card allowed");
            else Ui.toast(this, "Nothing changed");
            if (cardText != null) cardText.setText(cardLine());
        }
    }

    private String trashLine() {
        return Ui.count(TrashStore.count(this), "item", "items") + " waiting · "
                + (Prefs.trashAuto(this) ? "auto-delete after " + Prefs.trashDays(this) + " days" : "auto-delete off");
    }

    @Override
    protected void onResume() {
        super.onResume();
        // he can empty or refill the Trash from the next screen; the number is rewritten on return
        if (trashCountText != null) trashCountText.setText(trashLine());
        if (storageText != null) storageText.setText(storageLine());
    }

    private void build() {
        ScrollView sc = new ScrollView(this);
        sc.setBackground(Ui.background(this));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 30));
        sc.addView(root);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(Ui.dp(this, 20), Ui.dp(this, 12), Ui.dp(this, 20), Ui.dp(this, 4));
        ImageView back = Ui.icon(this, R.drawable.ic_back, Ui.TEXT, 22);
        back.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
        back.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { finish(); }
        });
        head.addView(back);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(Ui.dp(this, 8), 0, 0, 0);
        titles.addView(Ui.heading(this, "Settings"));
        titles.addView(Ui.text(this, "Make it yours", 13, Ui.DIM, false));
        head.addView(titles);
        root.addView(head);

        LinearLayout themeCard = card(root);
        themeCard.addView(Ui.text(this, "Theme", 15, Ui.TEXT, true));
        themeCard.addView(Ui.text(this, "Pick the colours the whole app uses", 12, Ui.DIM, false));
        LinearLayout previews = new LinearLayout(this);
        previews.setPadding(0, Ui.dp(this, 12), 0, 0);
        for (int i = 0; i < Ui.THEME_NAMES.length; i++) {
            final int idx = i;
            boolean on = Prefs.theme(this) == i;
            int[] pal = Ui.preview(i, Prefs.dark(this));
            LinearLayout swatch = new LinearLayout(this);
            swatch.setOrientation(LinearLayout.VERTICAL);
            // the colour block is the swatch; the name sits under it, on the card, where it is readable
            LinearLayout block = new LinearLayout(this);
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.TL_BR, new int[]{pal[0], pal[1]});
            g.setCornerRadius(Ui.dp(this, 14));
            g.setStroke(Math.max(1, Ui.dp(this, on ? 2.5f : 1)), on ? pal[2] : Ui.STROKE);
            block.setBackground(g);
            LinearLayout dots = new LinearLayout(this);
            dots.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
            View a = new View(this);
            a.setBackground(Ui.circle(pal[2]));
            View b2 = new View(this);
            b2.setBackground(Ui.circle(pal[3]));
            LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(Ui.dp(this, 10), Ui.dp(this, 10));
            dl.setMargins(0, 0, Ui.dp(this, 5), 0);
            dots.addView(a, dl);
            LinearLayout.LayoutParams dl2 = new LinearLayout.LayoutParams(Ui.dp(this, 10), Ui.dp(this, 10));
            dots.addView(b2, dl2);
            block.addView(dots);
            swatch.addView(block, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 46)));
            TextView name = Ui.text(this, Ui.THEME_NAMES[i], 10.5f, on ? Ui.TEXT : Ui.DIM, on);
            name.setGravity(Gravity.CENTER);
            name.setSingleLine(true);
            name.setPadding(0, Ui.dp(this, 6), 0, 0);
            swatch.addView(name);
            swatch.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { Prefs.setTheme(SettingsActivity.this, idx); Ui.NEEDS_RECREATE = true; recreate(); }
            });
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            slp.setMargins(0, 0, Ui.dp(this, 8), 0);
            previews.addView(swatch, slp);
        }
        themeCard.addView(previews);

        TextView appearanceLabel = Ui.micro(this, "Appearance");
        appearanceLabel.setPadding(0, Ui.dp(this, 18), 0, 0);
        themeCard.addView(appearanceLabel);
        LinearLayout appearance = new LinearLayout(this);
        String[] modes = {"Dark", "Light"};
        for (int i = 0; i < modes.length; i++) {
            final boolean dark = i == 0;
            TextView chip = Ui.chip(this, modes[i], Prefs.dark(this) == dark);
            chip.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { Prefs.setDark(SettingsActivity.this, dark); Ui.NEEDS_RECREATE = true; recreate(); }
            });
            appearance.addView(chip, chipParams());
        }
        themeCard.addView(chipRow(appearance));

        TextView gridLabel = Ui.micro(this, "Grid");
        gridLabel.setPadding(0, Ui.dp(this, 18), 0, 0);
        themeCard.addView(gridLabel);
        LinearLayout grids = new LinearLayout(this);
        for (int i = 3; i <= 6; i++) {
            final int cols = i;
            TextView chip = Ui.chip(this, String.valueOf(i), Prefs.columns(this) == i);
            chip.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { Prefs.setColumns(SettingsActivity.this, cols); Ui.NEEDS_RECREATE = true; recreate(); }
            });
            grids.addView(chip, chipParams());
        }
        themeCard.addView(chipRow(grids));

        LinearLayout feelCard = card(root);
        LinearLayout blurHead = new LinearLayout(this);
        blurHead.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout blurText = new LinearLayout(this);
        blurText.setOrientation(LinearLayout.VERTICAL);
        blurText.addView(Ui.text(this, "Glass blur", 15, Ui.TEXT, true));
        blurText.addView(Ui.text(this, "Lower it to save battery on slower phones", 12, Ui.DIM, false));
        blurHead.addView(blurText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final TextView blurValue = Ui.text(this, blurLabel(Prefs.blur(this)), 13, Ui.ACCENT, true);
        blurHead.addView(blurValue);
        feelCard.addView(blurHead);
        SeekBar blur = new SeekBar(this);
        try {
            blur.setProgressTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
            blur.setThumbTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT2));
        } catch (Throwable ignored) { }
        blur.setMax(100);
        blur.setProgress(Prefs.blur(this));
        blur.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean u) {
                Prefs.setBlur(SettingsActivity.this, p);
                Ui.NEEDS_RECREATE = true;
                blurValue.setText(blurLabel(p));
            }
            public void onStartTrackingTouch(SeekBar s) { }
            public void onStopTrackingTouch(SeekBar s) { }
        });
        feelCard.addView(blur);

        feelCard.addView(divider());
        feelCard.addView(toggleRow("Reduced motion", "Turn off sliding and fade effects", Prefs.reducedMotion(this), new ToggleView.OnChange() {
            public void onChanged(boolean v) { Prefs.setReducedMotion(SettingsActivity.this, v); }
        }));
        LinearLayout backupCard = card(root);
        backupCard.addView(toggleRow("Auto backup", "Back up when charging on Wi-Fi", Prefs.autoBackup(this), new ToggleView.OnChange() {
            public void onChanged(boolean v) { Prefs.setAutoBackup(SettingsActivity.this, v); }
        }));

        LinearLayout cleanCard = card(root);
        LinearLayout cleanRow = new LinearLayout(this);
        cleanRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout cleanText = new LinearLayout(this);
        cleanText.setOrientation(LinearLayout.VERTICAL);
        cleanText.addView(Ui.text(this, "Clean up", 15, Ui.TEXT, true));
        cleanText.addView(Ui.text(this, "Duplicates, blurry shots, large videos", 12, Ui.DIM, false));
        cleanRow.addView(cleanText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        cleanRow.addView(Ui.icon(this, R.drawable.ic_chevron, Ui.DIM, 16));
        cleanRow.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { startActivity(new android.content.Intent(SettingsActivity.this, CleanupsActivity.class)); }
        });
        cleanCard.addView(cleanRow);

        LinearLayout trashCard = card(root);
        LinearLayout trashRow = new LinearLayout(this);
        trashRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout trashText = new LinearLayout(this);
        trashText.setOrientation(LinearLayout.VERTICAL);
        trashText.addView(Ui.text(this, "Trash", 15, Ui.TEXT, true));
        trashCountText = Ui.text(this, trashLine(), 12, Ui.DIM, false);
        trashText.addView(trashCountText);
        trashRow.addView(trashText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        trashRow.addView(Ui.icon(this, R.drawable.ic_chevron, Ui.DIM, 16));
        trashRow.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { startActivity(new android.content.Intent(SettingsActivity.this, TrashActivity.class)); }
        });
        trashCard.addView(trashRow);
        trashCard.addView(divider());

        // one line he can read instead of being asked whether his card is in
        storageText = Ui.text(this, storageLine(), 12, Ui.DIM, false);
        storageText.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
        trashCard.addView(storageText);
        trashCard.addView(divider());

        // Android will not let an app write to the memory card, so the one way through is his pick
        LinearLayout cardRow = new LinearLayout(this);
        cardRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout cardTexts = new LinearLayout(this);
        cardTexts.setOrientation(LinearLayout.VERTICAL);
        cardTexts.addView(Ui.text(this, "Memory card", 15, Ui.TEXT, true));
        cardText = Ui.text(this, cardLine(), 12, Ui.DIM, false);
        cardTexts.addView(cardText);
        cardRow.addView(cardTexts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        cardRow.addView(Ui.icon(this, R.drawable.ic_chevron, Ui.DIM, 16));
        cardRow.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                try { startActivityForResult(CardStore.picker(), REQ_CARD); }
                catch (Throwable t) { Ui.toast(SettingsActivity.this, "This phone has no folder picker"); }
            }
        });
        trashCard.addView(cardRow);
        trashCard.addView(divider());

        LinearLayout autoRow = new LinearLayout(this);
        autoRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout autoText = new LinearLayout(this);
        autoText.setOrientation(LinearLayout.VERTICAL);
        autoText.addView(Ui.text(this, "Auto-delete in Trash", 15, Ui.TEXT, true));
        autoText.addView(Ui.text(this, autoLabel(), 12, Ui.DIM, false));
        autoRow.addView(autoText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        autoRow.addView(Ui.icon(this, R.drawable.ic_chevron, Ui.DIM, 16));
        autoRow.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { pickRetention(); }
        });
        trashCard.addView(autoRow);

        LinearLayout logsRow = new LinearLayout(this);
        logsRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout logsText = new LinearLayout(this);
        logsText.setOrientation(LinearLayout.VERTICAL);
        logsText.addView(Ui.text(this, "Logs", 15, Ui.TEXT, true));
        logsText.addView(Ui.text(this, "Copy or share what the app did, and the last crash", 12, Ui.DIM, false));
        logsRow.addView(logsText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        logsRow.addView(Ui.icon(this, R.drawable.ic_chevron, Ui.DIM, 16));
        logsRow.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { startActivity(new android.content.Intent(SettingsActivity.this, LogsActivity.class)); }
        });
        LinearLayout logsCard = card(root);
        logsCard.addView(logsRow);

        LinearLayout vaultCard = card(root);
        LinearLayout vaultRow = new LinearLayout(this);
        vaultRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout vaultText = new LinearLayout(this);
        vaultText.setOrientation(LinearLayout.VERTICAL);
        vaultText.addView(Ui.text(this, "Vault", 15, Ui.TEXT, true));
        vaultText.addView(Ui.text(this, VaultStore.hasPin(this) ? "PIN protected, encrypted on this phone" : "Set a PIN to lock photos away", 12, Ui.DIM, false));
        vaultRow.addView(vaultText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        vaultRow.addView(Ui.icon(this, R.drawable.ic_chevron, Ui.DIM, 16));
        vaultRow.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { startActivity(new android.content.Intent(SettingsActivity.this, VaultActivity.class)); }
        });
        vaultCard.addView(vaultRow);

        LinearLayout aboutCard = card(root);
        LinearLayout aboutRow = new LinearLayout(this);
        aboutRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout aboutText = new LinearLayout(this);
        aboutText.setOrientation(LinearLayout.VERTICAL);
        aboutText.addView(Ui.text(this, "About Memoria", 15, Ui.TEXT, true));
        aboutText.addView(Ui.text(this, "Version " + version(), 12, Ui.DIM, false));
        aboutRow.addView(aboutText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        aboutRow.addView(Ui.icon(this, R.drawable.ic_chevron, Ui.DIM, 16));
        aboutRow.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { about(); }
        });
        aboutCard.addView(aboutRow);

        setContentView(sc);
    }

    private String version() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (Throwable t) { return "1.0.0"; }
    }

    private void about() {
        new AlertDialog.Builder(this).setTitle("Memoria")
                .setMessage("Gallery, editor, compressor and encrypted cloud backup.\n\nWorks on Android 7 and newer.")
                .setPositiveButton("Close", null).show();
    }

    private LinearLayout card(LinearLayout parent) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.glass(this, 24));
        card.setPadding(Ui.dp(this, 18), Ui.dp(this, 18), Ui.dp(this, 18), Ui.dp(this, 18));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(Ui.dp(this, 20), Ui.dp(this, 14), Ui.dp(this, 20), 0);
        card.setLayoutParams(lp);
        parent.addView(card);
        return card;
    }

    /** A chip row that scrolls sideways when the chips outgrow the card. */
    private View chipRow(LinearLayout row) {
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, Ui.dp(this, 10), 0, 0);
        HorizontalScrollView sc = new HorizontalScrollView(this);
        sc.setHorizontalScrollBarEnabled(false);
        sc.addView(row);
        return sc;
    }

    private LinearLayout.LayoutParams chipParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, Ui.dp(this, 8), 0);
        return lp;
    }

    /** What the blur slider actually does, said in words at the ends and as a number in between. */
    private String blurLabel(int p) {
        if (p <= 0) return "Off";
        if (p >= 100) return "Full";
        return String.valueOf(p);
    }

    private String autoLabel() {
        if (!Prefs.trashAuto(this)) return "Off \u00B7 nothing is removed automatically";
        int d = Prefs.trashDays(this);
        return "On \u00B7 " + d + (d == 1 ? " day" : " days") + " in Trash, then gone for good";
    }

    /** The one control that decides auto-delete: a few day counts, or off entirely. */
    private void pickRetention() {
        final int[] days = {7, 14, 30, 60, 90};
        final String[] labels = new String[days.length + 1];
        for (int i = 0; i < days.length; i++) labels[i] = days[i] + " days";
        labels[days.length] = "Never \u00B7 keep until I delete";
        new AlertDialog.Builder(this)
                .setTitle("Auto-delete in Trash")
                .setItems(labels, new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int which) {
                        if (which == days.length) {
                            Prefs.setTrashAuto(SettingsActivity.this, false);
                        } else {
                            Prefs.setTrashDays(SettingsActivity.this, days[which]);
                            Prefs.setTrashAuto(SettingsActivity.this, true);
                        }
                        int removed = 0;
                        try { removed = TrashStore.purge(SettingsActivity.this); } catch (Throwable ignored) { }
                        MediaRepo.NEEDS_RELOAD = true;
                        recreate();
                        if (removed > 0) {
                            Ui.toast(SettingsActivity.this, removed + (removed == 1 ? " item was" : " items were")
                                    + " past the new limit and have gone");
                        }
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private View divider() {
        View v = new View(this);
        v.setBackgroundColor(Ui.STROKE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(this, 1)));
        lp.setMargins(0, Ui.dp(this, 12), 0, Ui.dp(this, 12));
        v.setLayoutParams(lp);
        return v;
    }

    private View toggleRow(String title, String hint, boolean on, ToggleView.OnChange l) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(Ui.text(this, title, 15, Ui.TEXT, true));
        col.addView(Ui.text(this, hint, 12, Ui.DIM, false));
        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        ToggleView tg = new ToggleView(this);
        tg.setOn(on);
        tg.setListener(l);
        row.addView(tg);
        return row;
    }
}
