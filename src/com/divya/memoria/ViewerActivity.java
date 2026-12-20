package com.divya.memoria;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.app.WallpaperManager;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.MediaController;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.VideoView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class ViewerActivity extends BaseActivity implements ZoomImageView.Listener {

    private static final int REQ_DELETE = 201;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private List<MediaItem> list = new ArrayList<MediaItem>();
    private int index = 0;
    private FrameLayout stage;
    private ZoomImageView image;
    private VideoView video;
    private ProgressBar spinner;
    private LinearLayout chrome;
    private LinearLayout bottom;
    private TextView loadError;
    private TextView title;
    private ImageView favBtn;
    private boolean chromeVisible = true;
    private TextView pageLabel;
    private float downY = 0, downX = 0;
    private boolean dragging = false;

    @Override
    protected void onCreate(Bundle b) {
        Ui.BLUR = Prefs.blur(this);
        Ui.apply(Prefs.theme(this), Prefs.dark(this));
        setTheme(R.style.Theme_Memoria_Black);
        super.onCreate(b);
        list = MainActivity.SHOWN;
        index = getIntent().getIntExtra("index", 0);
        String one = getIntent().getStringExtra("uri");
        if (one != null && one.length() > 0) {
            // a file that was just saved, opened by its own uri: it may not be in the gallery
            // index yet, and hunting for it there is exactly what he should not have to do
            MediaItem only = new MediaItem();
            only.uri = Uri.parse(one);
            String lower = one.toLowerCase(java.util.Locale.ENGLISH);
            only.video = lower.endsWith(".mp4");
            only.name = only.video ? "Saved video" : "Saved photo";
            only.dateSec = System.currentTimeMillis() / 1000L;
            java.util.List<MediaItem> oneList = new java.util.ArrayList<MediaItem>();
            oneList.add(only);
            list = oneList;
            index = 0;
        }
        if (list == null || list.isEmpty()) { Ui.toast(this, "That photo is no longer available"); finish(); return; }
        if (index < 0) index = 0;
        if (index >= list.size()) index = list.size() - 1;
        build();
        show(index, 0);
    }

    private void build() {
        FrameLayout root = new FrameLayout(this);
        rootFrame = root;
        root.setBackgroundColor(Ui.photoBackdrop());

        stage = new FrameLayout(this);
        stage.setBackgroundColor(Ui.photoBackdrop());
        root.addView(stage, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        image = new ZoomImageView(this);
        image.setListener(this);
        image.setOnTouchListener(new View.OnTouchListener() {
            public boolean onTouch(View v, android.view.MotionEvent e) {
                switch (e.getActionMasked()) {
                    case android.view.MotionEvent.ACTION_DOWN:
                        downY = e.getY();
                        downX = e.getX();
                        dragging = false;
                        return false;
                    case android.view.MotionEvent.ACTION_MOVE:
                        float dy = e.getY() - downY;
                        float dx = Math.abs(e.getX() - downX);
                        if (!image.isZoomed() && dy > 0 && dy > dx * 1.4f && dy > Ui.dp(ViewerActivity.this, 16)) {
                            dragging = true;
                            image.setTranslationY(dy);
                            float fade = Math.max(0.35f, 1f - dy / (getResources().getDisplayMetrics().heightPixels * 0.7f));
                            image.setAlpha(fade);
                            return true;
                        }
                        return false;
                    case android.view.MotionEvent.ACTION_UP:
                    case android.view.MotionEvent.ACTION_CANCEL:
                        if (dragging) {
                            dragging = false;
                            float dy2 = e.getY() - downY;
                            if (infoPanel != null && infoPanel.getVisibility() == View.VISIBLE) {
                                hideInfo();
                                image.animate().translationY(0f).alpha(1f).setDuration(140).start();
                            } else if (dy2 > Ui.dp(ViewerActivity.this, 160)) {
                                finish();
                            } else {
                                image.animate().translationY(0f).alpha(1f).setDuration(140).start();
                            }
                            return true;
                        }
                        float upDy = e.getY() - downY;
                        float upDx = Math.abs(e.getX() - downX);
                        if (!image.isZoomed() && upDy < -Ui.dp(ViewerActivity.this, 60)
                                && upDx < Ui.dp(ViewerActivity.this, 40) && -upDy > upDx * 1.8f) {
                            info();
                            return true;
                        }
                        return false;
                }
                return false;
            }
        });
        stage.addView(image, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        video = new VideoView(this);
        video.setVisibility(View.GONE);
        stage.addView(video, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        spinner = new ProgressBar(this);
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40));
        slp.gravity = Gravity.CENTER;
        spinner.setVisibility(View.GONE);
        stage.addView(spinner, slp);

        chrome = new LinearLayout(this);
        chrome.setOrientation(LinearLayout.VERTICAL);
        chrome.setBackgroundColor(Color.TRANSPARENT);
        chrome.setClipChildren(false);
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(Ui.dp(this, 6), Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 10));
        top.setBackground(Ui.roundStroke(Ui.SURFACE_SOLID, 18, Ui.STROKE, this));
        ImageView back = Ui.icon(this, R.drawable.ic_back, 0xFFFFFFFF, Ui.ICON_ACTION);
        back.setMinimumWidth(Ui.dp(this, Ui.ICON_TARGET));
        back.setMinimumHeight(Ui.dp(this, Ui.ICON_TARGET));
        back.setPadding(Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12));
        back.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { finish(); }
        });
        top.addView(back);
        title = Ui.text(this, "", 14, 0xFFFFFFFF, true);
        title.setPadding(Ui.dp(this, 6), 0, 0, 0);
        top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        favBtn = Ui.icon(this, R.drawable.ic_fav, 0xFFFFFFFF, Ui.ICON_ACTION);
        favBtn.setMinimumWidth(Ui.dp(this, Ui.ICON_TARGET));
        favBtn.setMinimumHeight(Ui.dp(this, Ui.ICON_TARGET));
        favBtn.setPadding(Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12));
        favBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                Favs.toggle(ViewerActivity.this, current());
                updateFav();
                Ui.toast(ViewerActivity.this, MediaRepo.FAVS.contains(current().key()) ? "Added to favourites" : "Removed from favourites");
            }
        });
        top.addView(favBtn);
        ImageView play = Ui.icon(this, R.drawable.ic_play, 0xFFFFFFFF, Ui.ICON_ACTION);
        play.setMinimumWidth(Ui.dp(this, Ui.ICON_TARGET));
        play.setMinimumHeight(Ui.dp(this, Ui.ICON_TARGET));
        play.setPadding(Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12));
        play.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { toggleSlideshow(); }
        });
        top.addView(play);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.setMargins(Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 10), 0);
        chrome.addView(top, tlp);
        View gap = new View(this);
        gap.setBackgroundColor(Color.TRANSPARENT);
        chrome.addView(gap, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setGravity(Gravity.CENTER);
        bottom.setPadding(Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 14));
        bottom.setBackground(Ui.roundStroke(Ui.SURFACE_SOLID, 22, Ui.STROKE, this));
        bottom.addView(action(R.drawable.ic_edit, "Edit", new View.OnClickListener() {
            public void onClick(View v) { openEditor(); }
        }));
        bottom.addView(action(R.drawable.ic_share, "Share", new View.OnClickListener() {
            public void onClick(View v) { share(); }
        }));
        bottom.addView(action(R.drawable.ic_wallpaper, "Wallpaper", new View.OnClickListener() {
            public void onClick(View v) { setWallpaper(); }
        }));
        bottom.addView(action(R.drawable.ic_delete, "Delete", new View.OnClickListener() {
            public void onClick(View v) { confirmDelete(); }
        }));
        loadError = Ui.text(this, "", 12.5f, 0xFFFFFFFF, false);
        loadError.setGravity(Gravity.CENTER);
        loadError.setPadding(Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 16), Ui.dp(this, 12));
        loadError.setBackground(Ui.round(0xE6141418, 16, this));
        loadError.setVisibility(View.GONE);
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        elp.setMargins(Ui.dp(this, 16), 0, Ui.dp(this, 16), Ui.dp(this, 10));
        chrome.addView(loadError, elp);

        LinearLayout.LayoutParams blp2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp2.setMargins(Ui.dp(this, 10), 0, Ui.dp(this, 10), Ui.dp(this, 14));
        chrome.addView(bottom, blp2);

        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.gravity = Gravity.TOP;
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.gravity = Gravity.BOTTOM;
        root.addView(chrome, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);
    }

    private View action(int res, String label, View.OnClickListener l) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        ImageView iv = Ui.icon(this, res, 0xFFFFFFFF, Ui.ICON_ACTION);
        TextView t = Ui.text(this, label, 9, 0xFFE8E4F5, false);
        t.setSingleLine(true);
        t.setMaxLines(1);
        t.setEllipsize(null);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, Ui.dp(this, 4), 0, 0);
        box.addView(iv);
        box.addView(t);
        box.setPadding(Ui.dp(this, 2), Ui.dp(this, 4), Ui.dp(this, 2), Ui.dp(this, 2));
        box.setOnClickListener(l);
        box.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return box;
    }

    private MediaItem current() {
        if (index < 0 || index >= list.size()) return list.get(0);
        return list.get(index);
    }

    private void show(final int i, final int direction) {
        index = i;
        final MediaItem m = current();
        SimpleDateFormat time = new SimpleDateFormat("d MMM yyyy, h:mm a", Locale.ENGLISH);
        MediaInfo.When when = MediaInfo.taken(this, m);
        title.setText(MediaRepo.stamp(when.millis / 1000L));
        if (pageLabel != null) pageLabel.setText((index + 1) + " / " + list.size());
        if (infoPanel != null && infoPanel.getVisibility() == View.VISIBLE) hideInfo();
        updateFav();
        boolean isVideo = m.video;
        bottom.getChildAt(2).setVisibility(isVideo ? View.GONE : View.VISIBLE);
        bottom.getChildAt(0).setVisibility(View.VISIBLE);
        if (isVideo) {
            image.setVisibility(View.GONE);
            video.setVisibility(View.VISIBLE);
            try {
                video.setVideoURI(m.uri);
                MediaController mc = new MediaController(this);
                mc.setAnchorView(video);
                video.setMediaController(mc);
                video.start();
            } catch (Throwable t) { Ui.toast(this, "Cannot play this video"); }
            spinner.setVisibility(View.GONE);
        } else {
            video.setVisibility(View.GONE);
            try { video.stopPlayback(); } catch (Throwable t) { }
            image.setVisibility(View.VISIBLE);
            image.setBitmap(null);
            spinner.setVisibility(View.VISIBLE);
            new Thread(new Runnable() {
                public void run() {
                    Bitmap loaded = Img.load(ViewerActivity.this, m.uri, 2400);
                    int reason = Img.lastReason;
                    if (loaded == null && (reason == Img.EMPTY || reason == Img.DECODE || reason == Img.UNREADABLE)) {
                        // a file written moments ago can still be settling; give it one more try
                        try { Thread.sleep(450); } catch (Throwable ignored) { }
                        loaded = Img.load(ViewerActivity.this, m.uri, 2400);
                        reason = Img.lastReason;
                    }
                    final Bitmap bmp = loaded;
                    final int why = reason;
                    ui.post(new Runnable() {
                        public void run() {
                            if (current() != m) return;
                            spinner.setVisibility(View.GONE);
                            if (bmp == null) { showLoadError(why); return; }
                            hideLoadError();
                            image.setBitmap(bmp);
                            if (direction != 0 && !Prefs.reducedMotion(ViewerActivity.this)) {
                                image.setTranslationX(direction * getResources().getDisplayMetrics().widthPixels * 0.25f);
                                image.animate().translationX(0f).setDuration(180).start();
                            }
                        }
                    });
                }
            }).start();
        }
    }

    private void updateFav() {
        boolean fav = MediaRepo.FAVS.contains(current().key());
        favBtn.setColorFilter(fav ? 0xFFFF5C8A : 0xFFFFFFFF);
    }

    public void onSwipe(int direction) {
        int next = index + direction;
        if (next < 0 || next >= list.size()) return;
        if (!Prefs.reducedMotion(this)) {
            image.animate().translationX(-direction * getResources().getDisplayMetrics().widthPixels * 0.3f)
                    .setDuration(140).start();
        }
        show(next, direction);
    }

    public void onTap() {
        chromeVisible = !chromeVisible;
        if (!Prefs.reducedMotion(this)) chrome.animate().alpha(chromeVisible ? 1f : 0f).setDuration(150).start();
        chrome.setVisibility(chromeVisible ? View.VISIBLE : View.INVISIBLE);
    }

    private void openEditor() {
        MediaItem m = current();
        if (m.video) {
            Intent v = new Intent(this, VideoEditorActivity.class);
            v.putExtra("uri", m.uri.toString());
            v.putExtra("duration", m.durationMs);
            startActivity(v);
            return;
        }
        Intent i = new Intent(this, EditorActivity.class);
        i.putExtra("uri", m.uri.toString());
        startActivity(i);
    }

    private boolean slideshow = false;
    private final Runnable advance = new Runnable() {
        public void run() {
            if (!slideshow) return;
            if (index + 1 < list.size()) { show(index + 1, 1); ui.postDelayed(this, 3000); }
            else { slideshow = false; Ui.toast(ViewerActivity.this, "End of album"); }
        }
    };

    private void toggleSlideshow() {
        slideshow = !slideshow;
        if (slideshow) {
            Ui.toast(this, "Slideshow started");
            ui.postDelayed(advance, 1500);
        } else {
            ui.removeCallbacks(advance);
            Ui.toast(this, "Slideshow stopped");
        }
    }

    private void share() {
        MediaItem m = current();
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType(m.video ? "video/*" : "image/*");
        i.putExtra(Intent.EXTRA_STREAM, m.uri);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivity(Intent.createChooser(i, "Share")); } catch (Throwable t) { Ui.toast(this, "No app to share with"); }
    }

    private void setWallpaper() {
        MediaItem m = current();
        if (m.video) { Ui.toast(this, "Pick a photo for wallpaper"); return; }
        WallpaperActivity.TARGET = m.uri;
        startActivity(new Intent(this, WallpaperActivity.class));
    }

    /** The failure gets its own line above the bar, never on top of the buttons. */
    private void showLoadError(int reason) {
        if (loadError == null) return;
        String message;
        if (reason == Img.MISSING) message = "This photo is no longer on the phone";
        else if (reason == Img.EMPTY) message = "This photo is still being written. Try again in a moment";
        else if (reason == Img.OOM) message = "This photo is too large to open here";
        else if (reason == Img.DECODE) message = "This photo could not be read";
        else message = "Could not open this photo";
        loadError.setText(message);
        loadError.setVisibility(View.VISIBLE);
        ui.removeCallbacks(hideError);
        ui.postDelayed(hideError, 5000);
    }

    private final Runnable hideError = new Runnable() {
        public void run() { hideLoadError(); }
    };

    private void hideLoadError() {
        if (loadError != null) loadError.setVisibility(View.GONE);
    }

    private void confirmDelete() {
        final MediaItem m = current();
        new AlertDialog.Builder(this)
                .setTitle("Delete this " + (m.video ? "video" : "photo") + "?")
                .setMessage("It goes to Trash and can be put back for 30 days.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete", new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int w) { doDelete(m); }
                }).show();
    }

    /**
     * Deleting here goes through the same bin as the grid, so a photo taken out of the gallery
     * is never destroyed outright. The list on screen is rebuilt at once, and the grid behind
     * it is told to reload, so nothing deleted can linger.
     */
    private void doDelete(MediaItem m) {
        boolean moved = TrashStore.moveToTrash(this, m);
        MediaRepo.NEEDS_RELOAD = true;
        if (!moved) {
            Ui.toast(this, "Could not delete this " + (m.video ? "video" : "photo"));
            return;
        }
        Ui.toast(this, "Moved to Trash \u00B7 30 days to put back");
        list.remove(m);
        if (list.isEmpty()) { finish(); return; }
        if (index >= list.size()) index = list.size() - 1;
        show(index, 0);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_DELETE && res == RESULT_OK) {
            Ui.toast(this, "Deleted");
            finish();
        }
    }

    private LinearLayout infoPanel;
    private FrameLayout rootFrame;

    private void info() {
        final MediaItem m = current();
        if (infoPanel != null && infoPanel.getVisibility() == View.VISIBLE) { hideInfo(); return; }
        if (infoPanel == null) {
            infoPanel = new LinearLayout(this);
            infoPanel.setOrientation(LinearLayout.VERTICAL);
            infoPanel.setBackground(Ui.roundStroke(Ui.SURFACE_SOLID, 22, Ui.STROKE, this));
            infoPanel.setPadding(Ui.dp(this, 18), Ui.dp(this, 14), Ui.dp(this, 18), Ui.dp(this, 14));
            FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ilp.gravity = Gravity.BOTTOM;
            // over the photo, never in the layout: opening details must not move anything
            ilp.setMargins(Ui.dp(this, 10), 0, Ui.dp(this, 10), Ui.dp(this, 96));
            rootFrame.addView(infoPanel, ilp);
        }
        infoPanel.removeAllViews();
        final MediaInfo.When when = MediaInfo.taken(this, m);
        SimpleDateFormat f = new SimpleDateFormat("d MMM yyyy, h:mm a", Locale.ENGLISH);
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = Ui.text(this, "Details", 14, Ui.TEXT, true);
        head.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(Ui.actionIcon(this, R.drawable.ic_close, Ui.TEXT, Ui.ICON_ACTION, new View.OnClickListener() {
            public void onClick(View v) { hideInfo(); }
        }));
        infoPanel.addView(head);

        String[][] rows = {
                {"Name", m.name == null ? "Unknown" : m.name},
                {when.captured ? "Taken" : "Added to phone", MediaRepo.stamp(when.millis / 1000L)},
                {"Resolution", m.width > 0 ? m.width + " \u00D7 " + m.height : "Unknown"},
                {"File size", Ui.size(m.size)},
                {"Album", m.bucket == null ? "Unknown" : m.bucket}
        };
        for (String[] row : rows) {
            LinearLayout line = new LinearLayout(this);
            line.setPadding(0, Ui.dp(this, 8), 0, 0);
            TextView k = Ui.text(this, row[0], 11, Ui.DIM, false);
            TextView v = Ui.text(this, row[1], 12, Ui.TEXT, false);
            v.setSingleLine(true);
            v.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            v.setGravity(Gravity.END);
            line.addView(k, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            line.addView(v, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.4f));
            infoPanel.addView(line);
        }
        infoPanel.setVisibility(View.VISIBLE);
        infoPanel.post(new Runnable() {
            public void run() {
                // the sheet sits over the photo; nothing behind it moves
            }
        });
    }

    private void hideInfo() {
        if (infoPanel == null) return;
        infoPanel.setVisibility(View.GONE);
    }

    @Override
    protected void onPause() {
        super.onPause();
        slideshow = false;
        ui.removeCallbacks(advance);
        try { if (video.isPlaying()) video.pause(); } catch (Throwable t) { }
    }

    @Override
    protected void onDestroy() {
        try { video.stopPlayback(); } catch (Throwable t) { }
        super.onDestroy();
    }
}
