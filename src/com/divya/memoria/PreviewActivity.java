package com.divya.memoria;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;

/** Full screen look at one or two images: pinch zoom, swipe between them. */
public class PreviewActivity extends BaseActivity implements ZoomImageView.Listener {

    public static final String EXTRA_URI = "uri";
    public static final String EXTRA_FILE = "file";
    public static final String EXTRA_LABEL = "label";
    public static final String EXTRA_FILE_LABEL = "file_label";
    public static final String EXTRA_START = "start";

    private ZoomImageView image;
    private TextView labelChip;
    private Uri uri;
    private File file;
    private String labelA = "Original";
    private String labelB = "Compressed";
    private int which = 0;
    private Bitmap current;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        String u = getIntent().getStringExtra(EXTRA_URI);
        String f = getIntent().getStringExtra(EXTRA_FILE);
        if (u != null) uri = Uri.parse(u);
        if (f != null) file = new File(f);
        String la = getIntent().getStringExtra(EXTRA_LABEL);
        String lb = getIntent().getStringExtra(EXTRA_FILE_LABEL);
        if (la != null && la.length() > 0) labelA = la;
        if (lb != null && lb.length() > 0) labelB = lb;

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Ui.photoBackdrop());

        image = new ZoomImageView(this);
        image.setListener(this);
        root.addView(image, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 16), Ui.dp(this, 8));
        View back = Ui.iconButton(this, R.drawable.ic_back, Ui.TEXT, 20, new View.OnClickListener() {
            public void onClick(View v) { finish(); }
        });
        top.addView(back);
        labelChip = Ui.text(this, labelA, 12, Ui.TEXT, true);
        labelChip.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 6));
        labelChip.setBackground(Ui.round(0x66000000, 14, this));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.setMargins(Ui.dp(this, 6), 0, 0, 0);
        top.addView(labelChip, clp);
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.gravity = Gravity.TOP;
        tlp.setMargins(Ui.dp(this, 12), Ui.dp(this, 18), Ui.dp(this, 12), 0);
        root.addView(top, tlp);

        setContentView(root);
        show(getIntent().getIntExtra(EXTRA_START, 0));
    }

    private boolean hasTwo() { return uri != null && file != null && file.exists(); }

    private void show(final int index) {
        which = hasTwo() ? Math.max(0, Math.min(1, index)) : 0;
        labelChip.setText(which == 0 ? labelA : labelB);
        final int token = ++tokenCount;
        image.setBitmap(null);
        new Thread(new Runnable() {
            public void run() {
                final Bitmap bmp = decode(which == 0 ? uri : Uri.fromFile(file));
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (token != tokenCount) return;
                        current = bmp;
                        image.setBitmap(bmp);
                        labelChip.setVisibility(View.VISIBLE);
                    }
                });
            }
        }).start();
    }

    private int tokenCount = 0;

    private Bitmap decode(Uri u) {
        if (u == null) return null;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            java.io.InputStream in = getContentResolver().openInputStream(u);
            BitmapFactory.decodeStream(in, null, o);
            if (in != null) in.close();
            int max = Math.max(getResources().getDisplayMetrics().widthPixels,
                    getResources().getDisplayMetrics().heightPixels);
            int sample = 1;
            while (o.outWidth / (sample * 2) >= max && o.outHeight / (sample * 2) >= max) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            java.io.InputStream in2 = getContentResolver().openInputStream(u);
            Bitmap bmp = BitmapFactory.decodeStream(in2, null, o2);
            if (in2 != null) in2.close();
            return bmp;
        } catch (Throwable t) {
            return null;
        }
    }

    @Override
    public void onSwipe(int direction) {
        if (!hasTwo()) return;
        int next = which + direction;
        if (next < 0) next = 0;
        if (next > 1) next = 1;
        if (next != which) show(next);
    }

    @Override
    public void onTap() {
        // tapping the picture hides or shows the chrome, nothing else
        labelChip.setVisibility(labelChip.getVisibility() == View.VISIBLE ? View.INVISIBLE : View.VISIBLE);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (current != null && !current.isRecycled()) current.recycle();
    }

    public static void open(Activity from, Uri uri, File file, String labelA, String labelB, int start) {
        Intent i = new Intent(from, PreviewActivity.class);
        if (uri != null) i.putExtra(EXTRA_URI, uri.toString());
        if (file != null && file.exists()) i.putExtra(EXTRA_FILE, file.getAbsolutePath());
        i.putExtra(EXTRA_LABEL, labelA);
        i.putExtra(EXTRA_FILE_LABEL, labelB);
        i.putExtra(EXTRA_START, start);
        from.startActivity(i);
    }
}
