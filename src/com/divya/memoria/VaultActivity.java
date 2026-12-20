package com.divya.memoria;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

public class VaultActivity extends BaseActivity {

    private String pin = null;
    private List<VaultStore.Item> items = new ArrayList<VaultStore.Item>();
    private GridView grid;
    private LinearLayout lockBox;
    private FrameLayout content;
    private ImageView lockIcon;

    @Override
    protected void onCreate(Bundle b) {
        Ui.BLUR = Prefs.blur(this);
        Ui.apply(Prefs.theme(this), Prefs.dark(this));
        setTheme(Prefs.dark(this) ? R.style.Theme_Memoria_Dark : R.style.Theme_Memoria_Light);
        super.onCreate(b);
        build();
        if (VaultStore.hasPin(this)) showLock();
        else showSetup();
    }

    private void build() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(Ui.background(this));

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(Ui.dp(this, 20), Ui.dp(this, 16), Ui.dp(this, 20), Ui.dp(this, 6));
        ImageView back = Ui.icon(this, R.drawable.ic_back, Ui.TEXT, 22);
        back.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
        back.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { finish(); }
        });
        head.addView(back);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(Ui.dp(this, 8), 0, 0, 0);
        titles.addView(Ui.heading(this, "Vault"));
        titles.addView(Ui.text(this, "Encrypted on this phone", 13, Ui.DIM, false));
        head.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // One lock control for the whole screen: here in the header, and only while unlocked.
        lockIcon = Ui.icon(this, R.drawable.ic_lock, Ui.TEXT, 22);
        lockIcon.setPadding(Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12));
        lockIcon.setVisibility(View.GONE);
        lockIcon.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { pin = null; buffer.setLength(0); showLock(); }
        });
        head.addView(lockIcon);
        root.addView(head);

        content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
    }

    private StringBuilder buffer = new StringBuilder();
    private int fails = 0;                 // wrong tries since the last success
    private long waitUntil = 0;            // set for 30 s after five wrong tries
    private int stage = 2; // 0 new pin, 1 confirm, 2 unlock
    private String firstPin = "";
    private TextView dots;
    private TextView padHint;

    private void showSetup() { showPad(0); }

    private void showLock() { showPad(2); }

    private void showPad(int mode) {
        if (lockIcon != null) lockIcon.setVisibility(View.GONE);
        stage = mode;
        buffer.setLength(0);
        content.removeAllViews();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.CENTER_VERTICAL);
        box.setPadding(Ui.dp(this, 24), Ui.dp(this, 20), Ui.dp(this, 24), Ui.dp(this, 20));

        String title = mode == 0 ? "Set a vault PIN" : (mode == 1 ? "Confirm your PIN" : "Enter your PIN");
        String hint = mode == 2 ? "Unlocks your encrypted photos"
                : "It encrypts everything you move here and never leaves this phone. It cannot be recovered if you forget it.";
        TextView t = Ui.text(this, title, 20, Ui.TEXT, true);
        t.setGravity(Gravity.CENTER);
        box.addView(t);
        padHint = Ui.text(this, hint, 12, Ui.DIM, false);
        padHint.setGravity(Gravity.CENTER);
        padHint.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 18));
        box.addView(padHint);

        dots = Ui.text(this, "", 22, Ui.TEXT, true);
        dots.setGravity(Gravity.CENTER);
        dots.setLetterSpacing(0.4f);
        dots.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 18));
        box.addView(dots);
        updateDots();

        LinearLayout pad = new LinearLayout(this);
        pad.setOrientation(LinearLayout.VERTICAL);
        String[][] keys = {{"1", "2", "3"}, {"4", "5", "6"}, {"7", "8", "9"}, {"\u232B", "0", "OK"}};
        for (String[] rowKeys : keys) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (String key : rowKeys) {
                TextView keyView = Ui.text(this, key, 20, Ui.TEXT, true);
                keyView.setGravity(Gravity.CENTER);
                keyView.setBackground(Ui.glass(this, 18));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 60), 1f);
                lp.setMargins(Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6));
                keyView.setLayoutParams(lp);
                keyView.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) { onKey(((TextView) v).getText().toString()); }
                });
                row.addView(keyView);
            }
            pad.addView(row);
        }
        box.addView(pad);
        content.addView(box, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void updateDots() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < buffer.length(); i++) sb.append("\u25CF ");
        for (int i = buffer.length(); i < 4; i++) sb.append("\u25CB ");
        dots.setText(sb.toString());
    }

    private void onKey(String key) {
        if ("\u232B".equals(key)) {
            if (buffer.length() > 0) buffer.deleteCharAt(buffer.length() - 1);
            updateDots();
            return;
        }
        if ("OK".equals(key)) {
            submit();
            return;
        }
        if (buffer.length() >= 8) return;
        buffer.append(key);
        updateDots();
    }

    private void submit() {
        String pin = buffer.toString();
        if (stage == 2 && System.currentTimeMillis() < waitUntil) {
            long left = (waitUntil - System.currentTimeMillis() + 999) / 1000;
            padHint.setText("Too many wrong tries. Wait " + left + " seconds.");
            return;
        }
        if (pin.length() < 4) {
            padHint.setText("Use at least 4 digits");
            return;
        }
        if (stage == 0) {
            firstPin = pin;
            showPad(1);
            return;
        }
        if (stage == 1) {
            if (!pin.equals(firstPin)) {
                padHint.setText("Those PINs did not match. Try again.");
                showPad(0);
                return;
            }
            VaultStore.setPin(this, pin);
            this.pin = pin;
            showGrid();
            return;
        }
        if (VaultStore.checkPin(this, pin)) {
            this.pin = pin;
            fails = 0;
            showGrid();
        } else {
            buffer.setLength(0);
            updateDots();
            fails++;
            if (fails >= 5) {
                fails = 0;
                waitUntil = System.currentTimeMillis() + 30000L;
                padHint.setText("Five wrong tries. Wait 30 seconds.");
            } else if (fails >= 3) {
                padHint.setText("Wrong PIN. " + (5 - fails) + (5 - fails == 1 ? " try" : " tries") + " left before a 30 second wait.");
            } else {
                padHint.setText("Wrong PIN. Try again.");
            }
        }
    }

    private void showGrid() {
        if (lockIcon != null) lockIcon.setVisibility(View.VISIBLE);
        content.removeAllViews();
        items = VaultStore.list(this);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);

        LinearLayout statusRow = new LinearLayout(this);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        statusRow.setPadding(Ui.dp(this, 20), Ui.dp(this, 6), Ui.dp(this, 20), Ui.dp(this, 6));
        String what = items.isEmpty() ? "Nothing here yet" : Ui.count(items.size(), "item", "items");
        TextView status = Ui.text(this, what + " \u00B7 AES-256, key never leaves this phone", 12, Ui.DIM, false);
        statusRow.addView(status, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        col.addView(statusRow);

        if (items.isEmpty()) {
            TextView empty = Ui.text(this, "Vault is empty.\nSelect photos in the gallery and tap the lock to move them here.", 14, Ui.DIM, false);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(Ui.dp(this, 40), Ui.dp(this, 40), Ui.dp(this, 40), Ui.dp(this, 40));
            col.addView(empty, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            content.addView(col, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            return;
        }
        grid = new GridView(this);
        grid.setNumColumns(3);
        grid.setHorizontalSpacing(Ui.dp(this, 3));
        grid.setVerticalSpacing(Ui.dp(this, 3));
        grid.setPadding(Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 10));
        grid.setAdapter(new VaultAdapter());
        col.addView(grid, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        content.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private class VaultAdapter extends BaseAdapter {
        public int getCount() { return items.size(); }
        // the list shrinks when an item is unlocked or deleted, possibly mid layout
        public Object getItem(int i) { return (i >= 0 && i < items.size()) ? items.get(i) : null; }
        public long getItemId(int i) { return i; }
        public View getView(final int i, View v, ViewGroup p) {
            if (i < 0 || i >= items.size()) {
                View blank = new View(VaultActivity.this);
                blank.setLayoutParams(new android.widget.AbsListView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(VaultActivity.this, 40)));
                return blank;
            }
            FrameLayout box = new FrameLayout(VaultActivity.this);
            ImageView iv = new ImageView(VaultActivity.this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setBackground(Ui.round(Ui.SURFACE2, 13, VaultActivity.this));
            iv.setClipToOutline(true);
            box.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            final VaultStore.Item item = items.get(i);
            Bitmap bmp = VaultStore.thumb(VaultActivity.this, item, pin);
            if (bmp != null) iv.setImageBitmap(bmp);
            else iv.setImageResource(R.drawable.ic_lock);
            box.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { open(item); }
            });
            box.setOnLongClickListener(new View.OnLongClickListener() {
                public boolean onLongClick(View v) {
                    actions(item);
                    return true;
                }
            });
            return box;
        }
    }

    private void open(VaultStore.Item item) {
        byte[] data = VaultStore.read(this, item, pin);
        if (data == null) { Ui.toast(this, "Could not open this file"); return; }
        Bitmap bmp = decodeSampled(data);
        if (bmp == null) { Ui.toast(this, "Not a photo"); return; }
        ZoomImageView view = new ZoomImageView(this);
        view.setBitmap(bmp);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setBackgroundColor(0xFF000000);
        wrap.addView(view, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        final AlertDialog d = new AlertDialog.Builder(this).setView(wrap).create();
        view.setListener(new ZoomImageView.Listener() {
            public void onSwipe(int direction) { }
            public void onTap() { d.dismiss(); }
        });
        d.show();
    }

    /** Decodes at the size the screen can show: a full 12 MP decode is ~48 MB and would kill the heap. */
    private Bitmap decodeSampled(byte[] data) {
        android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        android.graphics.BitmapFactory.decodeByteArray(data, 0, data.length, o);
        int longest = Math.max(o.outWidth, o.outHeight);
        int sample = 1;
        while (longest / sample > 2048) sample *= 2;
        android.graphics.BitmapFactory.Options d = new android.graphics.BitmapFactory.Options();
        d.inSampleSize = sample;
        try { return android.graphics.BitmapFactory.decodeByteArray(data, 0, data.length, d); }
        catch (OutOfMemoryError e) { return null; }
    }

    private void actions(final VaultStore.Item item) {
        new AlertDialog.Builder(this).setTitle(item.name)
                .setItems(new String[]{"Restore to gallery", "Delete from vault"}, new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        if (which == 0) restore(item);
                        else {
                            VaultStore.remove(VaultActivity.this, item);
                            showGrid();
                        }
                    }
                }).show();
    }

    private void restore(final VaultStore.Item item) {
        byte[] data = VaultStore.read(this, item, pin);
        if (data == null) { Ui.toast(this, "Could not restore this file"); return; }
        android.net.Uri back = Save.bytes(this, data, item.name);
        if (back != null) {
            VaultStore.remove(this, item);
            MediaRepo.NEEDS_RELOAD = true;
            showGrid();
            SavedBar.show(this, "Restored to the gallery", back.toString());
        } else {
            Ui.toast(this, "Could not save. Check storage space.");
        }
    }

    /** Leaving the screen drops the key, so a phone left on a table does not leave the vault open. */
    @Override
    protected void onPause() {
        super.onPause();
        if (pin != null) {
            pin = null;
            buffer.setLength(0);
            if (VaultStore.hasPin(this)) showLock();
        }
    }
}
