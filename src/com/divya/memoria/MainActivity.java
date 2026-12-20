package com.divya.memoria;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ListView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class MainActivity extends BaseActivity implements PhotoGridAdapter.Listener {

    public static List<MediaItem> SHOWN = new ArrayList<MediaItem>();
    private static final int REQ_PERM = 101;
    private static final int REQ_DELETE = 102;
    private static final int REQ_VIEW = 103;
    private static final int REQ_WRITE = 104;
    private static final int REQ_CARD = 105;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private List<MediaItem> items = new ArrayList<MediaItem>();
    private final Set<String> selected = new HashSet<String>();
    /** the Create tiles that name a photo, so a label can be corrected without rebuilding the tab */
    private final java.util.List<Object[]> createTiles = new java.util.ArrayList<Object[]>();
    private String createTileKey = null;
    private boolean selectionMode = false;
    /** held while the write permission is asked for, so the delete he started still happens */
    private List<MediaItem> pendingDelete = null;
    private int tab = 0;
    private Long albumFilter = null;
    private String query = "";
    private String albumName = null;

    private LinearLayout root;
    private LinearLayout topBar;
    private TextView titleView, subtitleView, checkLine;
    private FrameLayout content;
    private ListView grid;
    private ListView albums;
    private ScrollView backupScroll;
    private LinearLayout selectionBar;
    private LinearLayout navWrap;
    private View searchPill;
    private TextView dateChip;
    private LinearLayout albumsEmpty;
    private TextView selCount;
    private LinearLayout tabBar;
    private ScrollView collectionsScroll, createScroll;
    private boolean showingAlbumList, showingBackup;
    private View draggingTile;
    private AlertDialog pinDialog;
    private LinearLayout emptyState;
    private TextView emptyTitle, emptySub, emptyAction;
    private ImageView emptyIcon;
    private TextView searchField;
    private LinearLayout chipsRow;
    private HorizontalScrollView albumSortScroll;
    private LinearLayout albumSortRow;
    private HorizontalScrollView chipsScroll;
    private TextView diag;
    private String diagExtra = "";
    private boolean diagVisible = false;
    private boolean permissionDenied = false;
    /** True while the grid is being used as the collage photo picker, not as the gallery. */
    private boolean collagePick = false;
    private TextView collageConfirm, collageCancel;
    private View selClose;
    private final List<View> selIcons = new ArrayList<View>();
    /** True once the first gallery scan has come back, so no screen claims a count before it can. */
    private volatile boolean loaded = false;
    private int filter = 0;
    private final List<View> tabItems = new ArrayList<View>();
    private SectionAdapter adapter;

    @Override
    protected void onCreate(Bundle b) {
        // a failure while building this screen must land on the crash screen, not close the app
        try {
            onCreateSafe(b);
        } catch (Throwable t) {
            try { MemoriaLog.recordCrash(this, t); } catch (Throwable ignored) { }
            // caught where it happened, on the thread that draws: the crash screen can come up
            // now, in this session, instead of the app closing
            try { startActivity(new Intent(this, CrashActivity.class)); } catch (Throwable ignored) { }
            finish();
        }
    }

    private void onCreateSafe(Bundle b) {
        Ui.BLUR = Prefs.blur(this);
        Ui.apply(Prefs.theme(this), Prefs.dark(this));
        setTheme(Prefs.dark(this) ? R.style.Theme_Memoria_Dark : R.style.Theme_Memoria_Light);
        super.onCreate(b);
        buildUi();
        if (hasPermission()) loadMedia();
        else requestPerms();
        // the gallery reached the screen, so this start was not a silent death
        try { MemoriaLog.clearBoot(this); } catch (Throwable ignored) { }
    }

    /** False once the system will no longer show the permission dialog for this app. */
    private boolean canPromptForPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            return shouldShowRequestPermissionRationale(Manifest.permission.READ_MEDIA_IMAGES)
                    || shouldShowRequestPermissionRationale(Manifest.permission.READ_MEDIA_VIDEO);
        }
        return shouldShowRequestPermissionRationale(Manifest.permission.READ_EXTERNAL_STORAGE);
    }

    private static String volumeSignature;
    private android.content.BroadcastReceiver mediaReceiver;

    /** What the phone has mounted right now, as one string, so a change is a string comparison. */
    private String volumesNow() {
        StringBuilder b = new StringBuilder();
        try {
            java.io.File[] dirs = getExternalFilesDirs(null);
            for (int i = 0; i < dirs.length; i++) b.append(dirs[i] == null ? "-" : dirs[i].getAbsolutePath()).append('|');
        } catch (Throwable ignored) { }
        return b.toString();
    }

    private void registerMediaReceiver() {
        if (mediaReceiver != null) return;
        mediaReceiver = new android.content.BroadcastReceiver() {
            public void onReceive(android.content.Context c, android.content.Intent i) {
                // a card went in or came out: the grid must not keep rows for a volume that is gone
                MediaRepo.NEEDS_RELOAD = true;
                if (resumedNow) loadMedia();
            }
        };
        try {
            android.content.IntentFilter f = new android.content.IntentFilter();
            f.addAction(android.content.Intent.ACTION_MEDIA_MOUNTED);
            f.addAction(android.content.Intent.ACTION_MEDIA_UNMOUNTED);
            f.addAction(android.content.Intent.ACTION_MEDIA_EJECT);
            f.addAction(android.content.Intent.ACTION_MEDIA_REMOVED);
            f.addDataScheme("file");
            registerReceiver(mediaReceiver, f);
        } catch (Throwable t) {
            mediaReceiver = null;
        }
    }

    private void unregisterMediaReceiver() {
        if (mediaReceiver == null) return;
        try { unregisterReceiver(mediaReceiver); } catch (Throwable ignored) { }
        mediaReceiver = null;
    }

    private boolean resumedNow;
    private boolean pendingBlockedDialog;
    private int pendingCardDialog = 0;

    private void openAppSettings() {
        try {
            Intent i = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            i.setData(Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Throwable t) {
            Ui.toast(this, "Open Settings, Apps, Memoria, Permissions");
        }
    }

    /** Android 14+ lets him allow only some photos. That is a choice, not a full library. */
    private boolean partialPhotoAccess() {
        if (Build.VERSION.SDK_INT < 34) return false;
        boolean full = checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED;
        boolean some = checkSelfPermission(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
                == PackageManager.PERMISSION_GRANTED;
        return !full && some;
    }

    private boolean hasPermission() {
        if (Build.VERSION.SDK_INT < 23) return true;
        if (Build.VERSION.SDK_INT >= 33) {
            return checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED
                    || checkSelfPermission(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED;
        }
        return checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestPerms() {
        if (Build.VERSION.SDK_INT < 23) return;
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{
                    Manifest.permission.READ_MEDIA_IMAGES,
                    Manifest.permission.READ_MEDIA_VIDEO,
                    Manifest.permission.POST_NOTIFICATIONS}, REQ_PERM);
        } else if (Build.VERSION.SDK_INT >= 29) {
            requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, REQ_PERM);
        } else {
            requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_PERM);
        }
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req == REQ_PERM) {
            if (hasPermission()) loadMedia();
            else showPermissionCard();
        }
        if (req == REQ_WRITE) {
            // the delete he started carries on when the answer is yes - through the same confirm every
            // later delete gets, so the count is never skipped - and says why when it is no
            List<MediaItem> waiting = pendingDelete;
            pendingDelete = null;
            boolean granted = res != null && res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED;
            if (!granted) {
                // Android answers "denied" both for "not now" and for "never again", and only the
                // second one has no dialog left to show, so only that one needs a way out
                boolean never = !shouldShowRequestPermissionRationale(
                        android.Manifest.permission.WRITE_EXTERNAL_STORAGE);
                if (never) {
                    new AlertDialog.Builder(this)
                            .setTitle("Storage permission is off")
                            .setMessage("Memoria cannot remove a photo without it. Open the app's "
                                    + "settings, allow Storage, then try again. Nothing was deleted.")
                            .setNegativeButton("Not now", null)
                            .setPositiveButton("Open settings", new android.content.DialogInterface.OnClickListener() {
                                public void onClick(android.content.DialogInterface d, int w) { openAppSettings(); }
                            }).show();
                } else {
                    Ui.toast(this, "Without that permission the app cannot remove a photo. Nothing was deleted.");
                }
                return;
            }
            if (waiting != null && !waiting.isEmpty()) confirmDelete(waiting);
        }
    }

    private void showPermissionCard() {
        permissionDenied = true;
        grid.setVisibility(View.GONE);
        albums.setVisibility(View.GONE);
        backupScroll.setVisibility(View.GONE);
        searchField.setVisibility(View.GONE);
        chipsScroll.setVisibility(View.GONE);

        albumSortScroll = new HorizontalScrollView(this);
        albumSortScroll.setHorizontalScrollBarEnabled(false);
        albumSortScroll.setPadding(Ui.dp(this, 20), Ui.dp(this, 8), Ui.dp(this, 20), 0);
        albumSortRow = new LinearLayout(this);
        albumSortRow.setOrientation(LinearLayout.HORIZONTAL);
        albumSortScroll.addView(albumSortRow);
        albumSortScroll.setVisibility(View.GONE);
        root.addView(albumSortScroll);
        rebuildAlbumSortChips();
        if (emptyState != null) emptyState.setVisibility(View.GONE);
        content.removeAllViews();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(Ui.dp(this, 32), Ui.dp(this, 32), Ui.dp(this, 32), Ui.dp(this, 32));
        TextView t = Ui.text(this, "Memoria needs access to your photos and videos", 18, Ui.TEXT, true);
        t.setGravity(Gravity.CENTER);
        box.addView(t);
        TextView s = Ui.text(this, "Nothing leaves your phone unless you turn on cloud backup.", 14, Ui.DIM, false);
        s.setGravity(Gravity.CENTER);
        s.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 22));
        box.addView(s);
        Button b = new Button(this);
        b.setText("Allow access");
        b.setAllCaps(false);
        b.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { requestPerms(); }
        });
        box.addView(b);
        content.addView(box, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void stepColumns(int cols) {
        final int media = adapter.mediaAt(grid.getFirstVisiblePosition());
        Prefs.setColumns(this, cols);
        refreshViews();
        // restore after the list has laid out with the new column count
        grid.post(new Runnable() {
            public void run() {
                int row = adapter.rowForMedia(media);
                if (row >= 0 && row < adapter.getCount()) grid.setSelectionFromTop(row, 0);
            }
        });
    }

    private void measureGrid() {
        grid.postDelayed(new Runnable() {
            public void run() {
                StringBuilder sb = new StringBuilder();
                if (tab == 1) {
                    sb.append("albums ").append(albumsList().size()).append(" · rows ").append(albums.getChildCount())
                            .append(" · list ").append(albums.getWidth()).append("\u00D7").append(albums.getHeight());
                } else if (tab == 3) {
                    sb.append("backup cards ").append(backupScroll.getChildCount() > 0
                            ? ((LinearLayout) backupScroll.getChildAt(0)).getChildCount() : 0)
                            .append(" · list ").append(backupScroll.getWidth()).append("\u00D7").append(backupScroll.getHeight());
                } else {
                sb.append("grid ").append(grid.getWidth()).append("\u00D7").append(grid.getHeight())
                        .append(" rows ").append(grid.getChildCount());
                if (grid.getChildCount() > 0) {
                    View first = grid.getChildAt(0);
                    if (first instanceof ViewGroup && ((ViewGroup) first).getChildCount() > 0) {
                        View cell = ((ViewGroup) first).getChildAt(0);
                        if (cell instanceof CellView) sb.append(" \u00B7 ").append(((CellView) cell).debug());
                    }
                }
                }
                diagExtra = sb.toString();
                updateDiag();
            }
        }, 1200);
    }

    private void updateDiag() {
        if (diag == null) return;
        StringBuilder sb = new StringBuilder();
        sb.append("Diagnostic · ").append(Ui.THEME_NAMES[Prefs.theme(this)]).append(" ")
                .append(Prefs.dark(this) ? "dark" : "light").append(" · ").append(items.size()).append(" items (")
                .append(MediaRepo.IMAGE_COUNT).append(" photos, ").append(MediaRepo.VIDEO_COUNT).append(" videos)");
        sb.append(" · thumbs ").append(Thumbs.loaded).append(" ok / ").append(Thumbs.failed)
                .append(" failed / ").append(Thumbs.queued).append(" queued");
        if (diagExtra.length() > 0) sb.append(" · ").append(diagExtra);
        if (MediaRepo.LAST_ERROR.length() > 0) sb.append(" · ").append(MediaRepo.LAST_ERROR);
        if (Thumbs.lastError.length() > 0) sb.append(" · ").append(Thumbs.lastError);
        if (Thumbs.sampleInfo.length() > 0) sb.append(" · ").append(Thumbs.sampleInfo);
        diag.setText(sb.toString());
    }

    private void loadMedia() {
        new Thread(new Runnable() {
            public void run() {
                final List<MediaItem> list = MediaRepo.load(MainActivity.this);
                if (!list.isEmpty()) Thumbs.testFirst(MainActivity.this, list.get(0));
                loadFavs();
                ui.post(new Runnable() {
                    public void run() {
                        items = list;
                        pruneSelection();
                        loaded = true;
                        refreshViews();
                        updateDiag();
                        measureGrid();
                    }
                });
            }
        }).start();
    }

    private void loadFavs() {
        MediaRepo.FAVS.clear();
        String raw = getSharedPreferences("memoria", MODE_PRIVATE).getString("favs", "");
        if (raw != null && raw.length() > 0) {
            for (String s : raw.split(",")) if (s.trim().length() > 0) MediaRepo.FAVS.add(s.trim());
        }
    }

    private void saveFavs() {
        StringBuilder sb = new StringBuilder();
        for (String s : MediaRepo.FAVS) { if (sb.length() > 0) sb.append(','); sb.append(s); }
        getSharedPreferences("memoria", MODE_PRIVATE).edit().putString("favs", sb.toString()).apply();
    }

    private void buildUi() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(Ui.background(this));

        topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(Ui.dp(this, 20), Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 4));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titleView = Ui.heading(this, "Memoria");
        subtitleView = Ui.text(this, "", 13, Ui.DIM, false);
        titles.addView(titleView);
        titles.addView(subtitleView);
        checkLine = Ui.text(this, "", 11, Ui.danger(), false);
        checkLine.setVisibility(View.GONE);
        checkLine.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (partialPhotoAccess()) {
                    requestPermissions(new String[]{Manifest.permission.READ_MEDIA_IMAGES}, REQ_PERM);
                } else {
                    explainSkipped();
                }
            }
        });
        titles.addView(checkLine);
        topBar.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        // 24 dp glyphs in 48 dp targets, the same as every other action icon in the app
        topBar.addView(Ui.actionIcon(this, R.drawable.ic_compress, Ui.TEXT, Ui.ICON_ACTION, new View.OnClickListener() {
            public void onClick(View v) {
                List<MediaItem> shown = shownItems();
                if (shown.isEmpty()) { Ui.toast(MainActivity.this, "No photos to compress"); return; }
                CompressActivity.ITEMS = new ArrayList<MediaItem>(shown);
                startActivity(new Intent(MainActivity.this, CompressActivity.class));
            }
        }));
        topBar.addView(Ui.actionIcon(this, R.drawable.ic_settings, Ui.TEXT, Ui.ICON_ACTION, new View.OnClickListener() {
            public void onClick(View v) { startActivity(new Intent(MainActivity.this, SettingsActivity.class)); }
        }));
        root.addView(topBar);

        // the search entry point every browsing screen shares: a full width pill, not a bare icon
        searchPill = Ui.searchBar(this, "Search your photos", new View.OnClickListener() {
            public void onClick(View v) { startActivity(new Intent(MainActivity.this, SearchActivity.class)); }
        });
        LinearLayout.LayoutParams splp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 48));
        splp.setMargins(Ui.dp(this, 24), Ui.dp(this, 10), Ui.dp(this, 24), 0);
        root.addView(searchPill, splp);

        searchField = Ui.text(this, "", 13, Ui.DIM, false);
        searchField.setVisibility(View.GONE);

        chipsScroll = new HorizontalScrollView(this);
        chipsScroll.setHorizontalScrollBarEnabled(false);
        chipsScroll.setPadding(Ui.dp(this, 20), Ui.dp(this, 10), Ui.dp(this, 20), 0);
        chipsRow = new LinearLayout(this);
        chipsRow.setOrientation(LinearLayout.HORIZONTAL);
        chipsScroll.addView(chipsRow);
        rebuildChips();
        root.addView(chipsScroll);

        diag = Ui.text(this, "", 9.5f, Ui.DIM, false);
        diag.setSingleLine(true);
        diag.setPadding(Ui.dp(this, 2), Ui.dp(this, 2), Ui.dp(this, 2), Ui.dp(this, 2));
        diag.setBackgroundColor(0x00000000);
        diag.setVisibility(View.GONE);
        diag.setSingleLine(true);
        diag.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titleView.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View v) {
                diag.setVisibility(diag.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
                updateDiag();
                return true;
            }
        });
        diag.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                Thumbs.clear();
                Thumbs.loaded = 0;
                Thumbs.failed = 0;
                Thumbs.queued = 0;
                Thumbs.lastError = "";
                Ui.toast(MainActivity.this, "Reloading thumbnails");
                loadMedia();
            }
        });
        LinearLayout.LayoutParams dgp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dgp.setMargins(Ui.dp(this, 20), Ui.dp(this, 4), Ui.dp(this, 20), 0);
        root.addView(diag, dgp);

        content = new FrameLayout(this);
        content.setBackgroundColor(0x00000000);
        root.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        grid = new ListView(this);
        grid.setBackgroundColor(0x00000000);
        grid.setVerticalScrollBarEnabled(false);
        grid.setDivider(null);
        grid.setDividerHeight(0);
        grid.setPadding(Ui.dp(this, 8), Ui.dp(this, 0), Ui.dp(this, 8), Ui.dp(this, 8));
        grid.setClipToPadding(false);
        grid.setFastScrollEnabled(true);
        grid.setFastScrollAlwaysVisible(false);
        adapter = new SectionAdapter(this, this);
        grid.setAdapter(adapter);
        final android.view.ScaleGestureDetector scale = new android.view.ScaleGestureDetector(this,
                new android.view.ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    private float accumulated = 1f;
                    private int startCols = 3;

                    @Override
                    public boolean onScaleBegin(android.view.ScaleGestureDetector d) {
                        accumulated = 1f;
                        startCols = Prefs.columns(MainActivity.this);
                        return true;
                    }

                    @Override
                    public boolean onScale(android.view.ScaleGestureDetector d) {
                        accumulated *= d.getScaleFactor();
                        int cols = Prefs.columns(MainActivity.this);
                        if (accumulated < 0.78f && cols < 5) { stepColumns(cols + 1); accumulated = 1f; return true; }
                        if (accumulated > 1.28f && cols > 3) { stepColumns(cols - 1); accumulated = 1f; return true; }
                        return false;
                    }
                });
        grid.setOnTouchListener(new View.OnTouchListener() {
            public boolean onTouch(View v, android.view.MotionEvent e) {
                scale.onTouchEvent(e);
                return false;
            }
        });
        grid.setOnScrollListener(new AbsListView.OnScrollListener() {
            public void onScrollStateChanged(AbsListView v, int state) { }
            public void onScroll(AbsListView v, int first, int visible, int total) {
                if (total <= 0) return;
                showDateChip(first);
            }
        });

        content.addView(grid, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // the date of the section at the top of the grid, floating over it while you scroll.
        // A solid pill, because it sits on photos and must never tint from them.
        dateChip = Ui.text(this, "", 13, Ui.TEXT, true);
        dateChip.setPadding(Ui.dp(this, 15), Ui.dp(this, 9), Ui.dp(this, 15), Ui.dp(this, 9));
        dateChip.setBackground(Ui.roundStroke(Ui.SURFACE_SOLID, 999, Ui.STROKE, this));
        dateChip.setAlpha(0f);
        dateChip.setClickable(false);
        FrameLayout.LayoutParams dclp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dclp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        dclp.setMargins(0, Ui.dp(this, 10), 0, 0);
        content.addView(dateChip, dclp);

        albums = new ListView(this);
        albums.setDivider(null);
        albums.setDividerHeight(0);
        albums.setBackgroundColor(0x00000000);
        albums.setVisibility(View.GONE);
        albums.setAdapter(new AlbumsAdapter());
        albums.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                List<Album> list = albumsList();
                if (pos < 0 || pos >= list.size()) return;
                Album a = list.get(pos);
                if (selectionMode) { toggleAlbum(a); return; }
                albumFilter = a.bucketId;
                albumName = a.name;
                setTab(0);
            }
        });
        albumsEmpty = new LinearLayout(this);
        albumsEmpty.setOrientation(LinearLayout.VERTICAL);
        albumsEmpty.setGravity(Gravity.CENTER_HORIZONTAL);
        albumsEmpty.setVisibility(View.GONE);
        FrameLayout albumsEmptyIcon = new FrameLayout(this);
        albumsEmptyIcon.setBackground(Ui.round(Ui.SURFACE2, 999, this));
        FrameLayout.LayoutParams aeilp = new FrameLayout.LayoutParams(Ui.dp(this, 30), Ui.dp(this, 30));
        aeilp.gravity = Gravity.CENTER;
        albumsEmptyIcon.addView(Ui.icon(this, R.drawable.ic_albums, Ui.ACCENT, 30), aeilp);
        albumsEmpty.addView(albumsEmptyIcon, new LinearLayout.LayoutParams(Ui.dp(this, 84), Ui.dp(this, 84)));
        TextView aeTitle = Ui.text(this, "No albums yet", 18, Ui.TEXT, true);
        aeTitle.setGravity(Gravity.CENTER);
        aeTitle.setPadding(0, Ui.dp(this, 20), 0, 0);
        albumsEmpty.addView(aeTitle);
        TextView aeSub = Ui.text(this, "Albums appear here once your phone has photos in more than one folder.", 13, Ui.DIM, false);
        aeSub.setGravity(Gravity.CENTER);
        aeSub.setPadding(0, Ui.dp(this, 8), 0, 0);
        albumsEmpty.addView(aeSub);
        FrameLayout.LayoutParams aelp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        aelp.gravity = Gravity.CENTER;
        aelp.setMargins(Ui.dp(this, 40), 0, Ui.dp(this, 40), 0);
        content.addView(albumsEmpty, aelp);

        albums.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            public boolean onItemLongClick(AdapterView<?> p, View v, int pos, long id) {
                // the same meaning as a held photo anywhere else: look at it, do not choose it
                List<Album> list = albumsList();
                if (pos < 0 || pos >= list.size()) return true;
                Album a = list.get(pos);
                if (a.cover == null) return true;
                QuickPreview.show(MainActivity.this, a.cover, v);
                return true;
            }
        });
        content.addView(albums, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        emptyState = new LinearLayout(this);
        emptyState.setOrientation(LinearLayout.VERTICAL);
        emptyState.setGravity(Gravity.CENTER_HORIZONTAL);
        emptyState.setVisibility(View.GONE);

        FrameLayout iconBox = new FrameLayout(this);
        iconBox.setBackground(Ui.round(Ui.SURFACE2, 999, this));
        emptyIcon = Ui.icon(this, R.drawable.ic_fav, Ui.ACCENT, 30);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(Ui.dp(this, 30), Ui.dp(this, 30));
        ilp.gravity = Gravity.CENTER;
        iconBox.addView(emptyIcon, ilp);
        LinearLayout.LayoutParams ibLp = new LinearLayout.LayoutParams(Ui.dp(this, 84), Ui.dp(this, 84));
        emptyState.addView(iconBox, ibLp);

        emptyTitle = Ui.text(this, "", 18, Ui.TEXT, true);
        emptyTitle.setGravity(Gravity.CENTER);
        emptyTitle.setPadding(0, Ui.dp(this, 20), 0, 0);
        emptyState.addView(emptyTitle);

        emptySub = Ui.text(this, "", 13, Ui.muted(), false);
        emptySub.setGravity(Gravity.CENTER);
        emptySub.setPadding(0, Ui.dp(this, 8), 0, 0);
        emptyState.addView(emptySub);

        emptyAction = Ui.chip(this, "Browse photos", true);
        LinearLayout.LayoutParams eaLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        eaLp.setMargins(0, Ui.dp(this, 20), 0, 0);
        emptyState.addView(emptyAction, eaLp);
        emptyAction.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (tab == 2) { setTab(0); return; }
                if (!hasPermission()) {
                    // once the system stops showing the prompt, retrying cannot ask again:
                    // send them to the one screen that can grant it
                    if (!canPromptForPermission()) { openAppSettings(); return; }
                    requestPerms();
                    return;
                }
                loadMedia();
            }
        });

        FrameLayout.LayoutParams elp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        elp.gravity = Gravity.CENTER;
        elp.setMargins(Ui.dp(this, 40), 0, Ui.dp(this, 40), 0);
        content.addView(emptyState, elp);

        collectionsScroll = buildCollectionsTab();
        collectionsScroll.setVisibility(View.GONE);
        content.addView(collectionsScroll, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        createScroll = buildCreateTab();
        createScroll.setVisibility(View.GONE);
        content.addView(createScroll, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        backupScroll = buildBackupTab();
        backupScroll.setVisibility(View.GONE);
        content.addView(backupScroll, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        selectionBar = buildSelectionBar();
        selectionBar.setVisibility(View.GONE);
        root.addView(selectionBar);

        navWrap = new LinearLayout(this);
        navWrap.setOrientation(LinearLayout.HORIZONTAL);
        navWrap.setGravity(Gravity.CENTER_VERTICAL);
        navWrap.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), Ui.dp(this, 12));
        tabBar = new LinearLayout(this);
        tabBar.setOrientation(LinearLayout.HORIZONTAL);
        Glass.apply(this, tabBar, 30);
        tabBar.setPadding(Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6));
        tabBar.addView(tabItem("Photos", R.drawable.ic_photos, 0), new LinearLayout.LayoutParams(0, Ui.dp(this, 54), 1f));
        tabBar.addView(tabItem("Collections", R.drawable.ic_albums, 1), new LinearLayout.LayoutParams(0, Ui.dp(this, 54), 1f));
        tabBar.addView(tabItem("Create", R.drawable.ic_edit, 2), new LinearLayout.LayoutParams(0, Ui.dp(this, 54), 1f));
        navWrap.addView(tabBar, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        FrameLayout searchCircle = new FrameLayout(this);
        searchCircle.setBackground(Ui.roundStroke(0x33FFFFFF, 999, Ui.STROKE, this));
        searchCircle.setClickable(true);
        ImageView searchIcon = Ui.icon(this, R.drawable.ic_search, Ui.TEXT, Ui.ICON_ACTION);
        FrameLayout.LayoutParams sip = new FrameLayout.LayoutParams(
                Ui.dp(this, Ui.ICON_ACTION), Ui.dp(this, Ui.ICON_ACTION));
        sip.gravity = Gravity.CENTER;
        searchCircle.addView(searchIcon, sip);
        searchCircle.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { startActivity(new Intent(MainActivity.this, SearchActivity.class)); }
        });
        LinearLayout.LayoutParams scp = new LinearLayout.LayoutParams(Ui.dp(this, 54), Ui.dp(this, 54));
        scp.setMargins(Ui.dp(this, 10), 0, 0, 0);
        navWrap.addView(searchCircle, scp);
        root.addView(navWrap);

        setTab(0);
        setContentView(root);
    }

    /** The floating date: shown on scroll, gone again shortly after the finger stops. */
    private void showDateChip(int firstRow) {
        if (dateChip == null || adapter == null || grid == null) return;
        if (tab != 0 || selectionMode) return;
        // nothing to date yet: the first scan is still running, or this view is empty
        if (!loaded || adapter.getCount() <= 0 || firstRow < 0 || firstRow >= adapter.getCount()) {
            dateChip.removeCallbacks(hideDateChip);
            if (dateChip.getAlpha() > 0f) dateChip.animate().alpha(0f).setDuration(120).start();
            return;
        }
        // the day header says the same date: while it is on screen the chip would just repeat it
        View topRow = grid.getChildAt(0);
        boolean headerOnScreen = adapter.getItem(firstRow) instanceof String
                && topRow != null && topRow.getTop() >= 0;
        if (headerOnScreen) {
            dateChip.removeCallbacks(hideDateChip);
            if (dateChip.getAlpha() > 0f) dateChip.animate().alpha(0f).setDuration(120).start();
            return;
        }
        String title = adapter.sectionTitleAt(firstRow);
        if (title == null || title.length() == 0) return;
        dateChip.setText(title);
        dateChip.animate().cancel();
        dateChip.setAlpha(1f);
        dateChip.removeCallbacks(hideDateChip);
        dateChip.postDelayed(hideDateChip, 1500);
    }

    private final Runnable hideDateChip = new Runnable() {
        public void run() {
            if (dateChip != null) dateChip.animate().alpha(0f).setDuration(180).start();
        }
    };

    private View tabItem(String label, int iconRes, final int index) {
        LinearLayout l = new LinearLayout(this);
        // icon and label sit side by side: only the open tab shows its word, inside the pill,
        // and the icons that carry no word stay centred on their own
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER);
        ImageView iv = Ui.icon(this, iconRes, Ui.DIM, Ui.ICON_NAV);
        TextView t = Ui.text(this, label, 12, Ui.DIM, true);
        t.setPadding(Ui.dp(this, 8), 0, 0, 0);
        t.setSingleLine(true);
        l.addView(iv);
        l.addView(t);
        l.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (index == 1) { showingAlbumList = false; showingBackup = false; }
                if (index == tab && index == 0) grid.setSelection(0);
                else setTab(index);
            }
        });
        l.setTag(new Object[]{iv, t});
        tabItems.add(l);
        return l;
    }

    private void setTab(int index) {
        tab = index;
        if (permissionDenied) return;
        // Remove the previous screen instead of hiding it, so nothing can show through.
        content.removeAllViews();
        if (index == 1 && !showingAlbumList && !showingBackup) {
            collectionsScroll = buildCollectionsTab();
            collectionsScroll.setVisibility(View.GONE);
        }
        View active;
        if (index == 0) active = grid;
        else if (index == 1) active = showingBackup ? backupScroll : (showingAlbumList ? albums : collectionsScroll);
        else active = createScroll;
        active.setVisibility(View.VISIBLE);
        content.addView(active, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        chipsScroll.setVisibility(index == 0 ? View.VISIBLE : View.GONE);
        if (dateChip != null && index != 0) { dateChip.removeCallbacks(hideDateChip); dateChip.setAlpha(0f); }
        if (searchPill != null) {
            // Photos, Collections and Albums are the screens you search from; Create and Backup are not
            boolean browsable = index == 0 || (index == 1 && !showingBackup);
            searchPill.setVisibility(browsable ? View.VISIBLE : View.GONE);
        }
        if (albumSortScroll != null) albumSortScroll.setVisibility(index == 1 && showingAlbumList ? View.VISIBLE : View.GONE);
        diag.setVisibility(diagVisible ? View.VISIBLE : View.GONE);
        if (index == 0) { refreshViews(); }
        if (index == 2) { refreshCreateTiles(); }
        if (index == 1 && showingAlbumList) { refreshAlbums(); }
        if (albumsEmpty != null) {
            albumsEmpty.setVisibility(index == 1 && showingAlbumList && albumsList().isEmpty()
                    ? View.VISIBLE : View.GONE);
        }
        if (index == 1 && showingBackup) { refreshBackupStatus(); }
        updateDiag();
        updateSelectionUi();   // a tab change recounts: the bar never promises more than the screen holds
        measureGrid();
        for (int i = 0; i < tabItems.size(); i++) {
            View item = tabItems.get(i);
            Object[] tag = (Object[]) item.getTag();
            boolean on = i == index;
            int color = on ? Ui.ACCENT : Ui.DIM;
            ((ImageView) tag[0]).setColorFilter(color);
            ((TextView) tag[1]).setTextColor(color);
            ((TextView) tag[1]).setVisibility(on ? View.VISIBLE : View.GONE);
            if (on) {
                // on a light theme the bar is near white, so the pill needs a stronger tint and an
                // edge of its own to read as the open tab
                int tint = ((Ui.dark ? 0x30 : 0x44) << 24) | (Ui.ACCENT & 0x00FFFFFF);
                item.setBackground(Ui.dark ? Ui.round(tint, 999, this)
                        : Ui.roundStroke(tint, 999, (0x55 << 24) | (Ui.ACCENT & 0x00FFFFFF), this));
            } else {
                item.setBackground(null);
            }
        }
        if (index == 0) {
            titleView.setText(albumName == null ? "Memoria" : albumName);
            subtitleView.setText(countLabel(shownItems().size()));
        } else if (index == 1) {
            if (showingBackup) { titleView.setText("Backup"); subtitleView.setText(""); }
            else if (showingAlbumList) { titleView.setText("Albums"); subtitleView.setText(albumCountLabel(albumsList().size())); }
            else { titleView.setText("Collections"); subtitleView.setText(countLabel(items.size()) + " \u00B7 " + albumCountLabel(albumsList().size())); }
        } else {
            titleView.setText("Create");
            subtitleView.setText("From your own photos");
        }
    }

    private void openAlbumList() {
        showingAlbumList = true;
        showingBackup = false;
        setTab(1);
    }

    private void openBackup() {
        showingBackup = true;
        showingAlbumList = false;
        setTab(1);
    }

    private View sectionHeader(String title, String action, View.OnClickListener l) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(this, 16), Ui.dp(this, 18), Ui.dp(this, 16), Ui.dp(this, 8));
        row.addView(Ui.text(this, title, 15, Ui.TEXT, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (action != null) {
            TextView a = Ui.text(this, action, 12, Ui.ACCENT, true);
            a.setOnClickListener(l);
            row.addView(a);
        }
        return row;
    }

    private View quickTile(int iconRes, String label, View.OnClickListener l) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER);
        Glass.apply(this, t, 22);
        t.setPadding(Ui.dp(this, 8), Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 12));
        t.addView(Ui.icon(this, iconRes, Ui.TEXT, 22),
                new LinearLayout.LayoutParams(Ui.dp(this, 22), Ui.dp(this, 22)));
        TextView tv = Ui.text(this, label, 11, Ui.TEXT, false);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(0, Ui.dp(this, 8), 0, 0);
        t.addView(tv);
        t.setOnClickListener(l);
        return t;
    }

    private View listRow(int iconRes, String title, String sub, View.OnClickListener l) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        Glass.apply(this, row, 20);
        row.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        row.addView(Ui.icon(this, iconRes, Ui.TEXT, 20),
                new LinearLayout.LayoutParams(Ui.dp(this, 20), Ui.dp(this, 20)));
        LinearLayout text = new LinearLayout(this);
        text.setOrientation(LinearLayout.VERTICAL);
        text.setPadding(Ui.dp(this, 12), 0, 0, 0);
        text.addView(Ui.text(this, title, 14, Ui.TEXT, true));
        if (sub != null) text.addView(Ui.text(this, sub, 11, Ui.DIM, false));
        row.addView(text, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(Ui.icon(this, R.drawable.ic_chevron, Ui.DIM, 16));
        row.setOnClickListener(l);
        return row;
    }

    private ScrollView buildCollectionsTab() {
        ScrollView sc = new ScrollView(this);
        sc.setVerticalScrollBarEnabled(false);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 24));

        col.addView(sectionHeader("Pinned", "Edit", new View.OnClickListener() {
            public void onClick(View v) { openPinSheet(); }
        }));
        LinearLayout tiles = new LinearLayout(this);
        tiles.setOrientation(LinearLayout.HORIZONTAL);
        tiles.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), 0);
        List<String> pinnedNow = Prefs.pinnedCollections(this);
        if (pinnedNow.isEmpty()) {
            TextView hint = Ui.text(this, "Nothing pinned yet. Tap Edit to pin the collections you use.", 12, Ui.DIM, false);
            hint.setPadding(Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4));
            col.addView(hint);
        } else {
            for (String key : pinnedNow) {
                View tile = quickTile(collectionIcon(key), key, collectionClick(key));
                tile.setTag(key);
                LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                tp.setMargins(Ui.dp(this, 4), 0, Ui.dp(this, 4), 0);
                tiles.addView(tile, tp);
            }
            col.addView(tiles);
            for (int i = 0; i < tiles.getChildCount(); i++) attachDrag(tiles, tiles.getChildAt(i));
        }

        col.addView(sectionHeader("On this device", "View all", new View.OnClickListener() {
            public void onClick(View v) { openAlbumList(); }
        }));
        LinearLayout albumRow = new LinearLayout(this);
        albumRow.setOrientation(LinearLayout.HORIZONTAL);
        albumRow.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), 0);
        List<Album> albumsNow = albumsList();
        int shown = 0;
        for (final Album a : albumsNow) {
            if (shown >= 2) break;
            albumRow.addView(albumCard(a), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            shown++;
        }
        if (shown == 0) {
            TextView none = Ui.text(this, "No albums yet", 12, Ui.DIM, false);
            none.setPadding(Ui.dp(this, 4), Ui.dp(this, 6), Ui.dp(this, 4), Ui.dp(this, 6));
            albumRow.addView(none);
        }
        col.addView(albumRow);

        col.addView(sectionHeader("Places", "View all", new View.OnClickListener() {
            public void onClick(View v) { startActivity(new Intent(MainActivity.this, PlacesActivity.class)); }
        }));
        LinearLayout placesRow = new LinearLayout(this);
        placesRow.setOrientation(LinearLayout.HORIZONTAL);
        placesRow.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), 0);
        FrameLayout mapCard = new FrameLayout(this);
        mapCard.setBackground(Ui.roundStroke(Ui.dark ? Ui.SURFACE2 : Ui.blend(Ui.SURFACE2, 0xFFFFFFFF, 0.45f),
                22, Ui.STROKE, this));
        TextView mapLabel = Ui.text(this, "View map", 12, Ui.TEXT, true);
        FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.gravity = Gravity.BOTTOM | Gravity.START;
        mlp.setMargins(Ui.dp(this, 12), 0, 0, Ui.dp(this, 10));
        mapCard.addView(mapLabel, mlp);
        TextView credit = Ui.text(this, "\u00A9 OpenStreetMap", 9, Ui.DIM, false);
        FrameLayout.LayoutParams crp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        crp.gravity = Gravity.BOTTOM | Gravity.END;
        crp.setMargins(0, 0, Ui.dp(this, 10), Ui.dp(this, 10));
        mapCard.addView(credit, crp);
        mapCard.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { startActivity(new Intent(MainActivity.this, PlacesActivity.class)); }
        });
        LinearLayout.LayoutParams mclp = new LinearLayout.LayoutParams(0, Ui.dp(this, 150), 1f);
        mclp.setMargins(Ui.dp(this, 4), 0, Ui.dp(this, 4), 0);
        placesRow.addView(mapCard, mclp);
        col.addView(placesRow);

        col.addView(sectionHeader("Other collections", null, null));
        LinearLayout rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), 0);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.setMargins(0, Ui.dp(this, 5), 0, Ui.dp(this, 5));
        List<String> pinnedSet = Prefs.pinnedCollections(this);
        if (!pinnedSet.contains("Backup")) {
            rows.addView(listRow(R.drawable.ic_cloud, "Backup", "Free cloud copy on Hugging Face", new View.OnClickListener() {
                public void onClick(View v) { openBackup(); }
            }), rlp);
        }
        if (!pinnedSet.contains("Vault")) {
            rows.addView(listRow(R.drawable.ic_lock, "Vault", VaultStore.hasPin(this) ? "PIN protected" : "Lock photos away with a PIN",
                    new View.OnClickListener() {
                        public void onClick(View v) { startActivity(new Intent(MainActivity.this, VaultActivity.class)); }
                    }), rlp);
        }
        if (!pinnedSet.contains("Videos")) {
            rows.addView(listRow(R.drawable.ic_play, "Videos", countLabel(videoCount()), new View.OnClickListener() {
                public void onClick(View v) { runCollection("Videos"); }
            }), rlp);
        }
        if (!pinnedSet.contains("Trash")) {
            rows.addView(listRow(R.drawable.ic_delete, "Trash", Ui.count(TrashStore.count(this), "item", "items") + " waiting",
                    new View.OnClickListener() {
                        public void onClick(View v) { runCollection("Trash"); }
                    }), rlp);
        }
        col.addView(rows);

        sc.addView(col);
        return sc;
    }

    private int videoCount() {
        int n = 0;
        for (MediaItem m : items) if (m.video) n++;
        return n;
    }

    private View albumCard(final Album a) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        Glass.apply(this, card, 22);
        card.setPadding(Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 10));
        ImageView cover = new ImageView(this);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.setBackground(Ui.round(Ui.SURFACE2, 16, this));
        cover.setClipToOutline(true);
        if (a.cover != null) Thumbs.load(this, a.cover, cover);
        card.addView(cover, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 108)));
        TextView name = Ui.text(this, a.name == null ? "Album" : a.name, 12, Ui.TEXT, true);
        name.setGravity(Gravity.CENTER);
        name.setSingleLine(true);
        name.setPadding(0, Ui.dp(this, 8), 0, 0);
        card.addView(name);
        TextView count = Ui.text(this, Ui.count(a.count, "item", "items"), 10, Ui.DIM, false);
        count.setGravity(Gravity.CENTER);
        card.addView(count);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(Ui.dp(this, 4), 0, Ui.dp(this, 4), 0);
        card.setLayoutParams(lp);
        card.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                albumFilter = a.bucketId;
                albumName = a.name;
                setTab(0);
            }
        });
        return card;
    }

    private static final String[] COLLECTION_KEYS = {
            "Favourites", "Screenshots", "Videos", "Trash", "Vault", "Backup", "Places", "Albums"
    };

    private int collectionIcon(String key) {
        if (key.equals("Favourites")) return R.drawable.ic_fav;
        if (key.equals("Screenshots")) return R.drawable.ic_photos;
        if (key.equals("Videos")) return R.drawable.ic_play;
        if (key.equals("Trash")) return R.drawable.ic_delete;
        if (key.equals("Vault")) return R.drawable.ic_lock;
        if (key.equals("Backup")) return R.drawable.ic_cloud;
        if (key.equals("Places")) return R.drawable.ic_place;
        return R.drawable.ic_albums;
    }

    private void runCollection(String key) {
        if (key.equals("Favourites")) { filter = 1; albumFilter = null; albumName = "Favourites"; setTab(0); }
        else if (key.equals("Screenshots")) { filter = 3; albumFilter = null; albumName = "Screenshots"; setTab(0); }
        else if (key.equals("Videos")) { filter = 2; albumFilter = null; albumName = "Videos"; setTab(0); }
        else if (key.equals("Trash")) startActivity(new Intent(this, TrashActivity.class));
        else if (key.equals("Vault")) startActivity(new Intent(this, VaultActivity.class));
        else if (key.equals("Backup")) openBackup();
        else if (key.equals("Places")) startActivity(new Intent(this, PlacesActivity.class));
        else if (key.equals("Albums")) openAlbumList();
    }

    private View.OnClickListener collectionClick(final String key) {
        return new View.OnClickListener() {
            public void onClick(View v) { runCollection(key); }
        };
    }

    /** Long press picks a pinned tile up, dragging moves it, letting go saves the order. */
    private void attachDrag(final LinearLayout row, final View tile) {
        tile.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View v) {
                draggingTile = tile;
                tile.setAlpha(0.7f);
                tile.setScaleX(1.05f);
                tile.setScaleY(1.05f);
                return true;
            }
        });
        tile.setOnTouchListener(new View.OnTouchListener() {
            public boolean onTouch(View v, android.view.MotionEvent e) {
                if (draggingTile != tile) return false;
                int action = e.getActionMasked();
                if (action == android.view.MotionEvent.ACTION_MOVE) {
                    float x = e.getRawX();
                    int target = -1;
                    for (int i = 0; i < row.getChildCount(); i++) {
                        View child = row.getChildAt(i);
                        if (child == tile) continue;
                        int[] loc = new int[2];
                        child.getLocationOnScreen(loc);
                        if (x > loc[0] && x < loc[0] + child.getWidth()) { target = i; break; }
                    }
                    if (target >= 0 && target != row.indexOfChild(tile)) {
                        row.removeView(tile);
                        row.addView(tile, Math.min(target, row.getChildCount()));
                    }
                    return true;
                }
                if (action == android.view.MotionEvent.ACTION_UP || action == android.view.MotionEvent.ACTION_CANCEL) {
                    tile.setAlpha(1f);
                    tile.setScaleX(1f);
                    tile.setScaleY(1f);
                    draggingTile = null;
                    List<String> order = new ArrayList<String>();
                    for (int i = 0; i < row.getChildCount(); i++) {
                        Object tag = row.getChildAt(i).getTag();
                        if (tag instanceof String) order.add((String) tag);
                    }
                    Prefs.setPinnedCollections(MainActivity.this, order);
                    return true;
                }
                return false;
            }
        });
    }

    private void openPinSheet() {
        final List<String> pinned = Prefs.pinnedCollections(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Ui.dp(this, 18), Ui.dp(this, 8), Ui.dp(this, 18), Ui.dp(this, 8));

        TextView pinnedTitle = Ui.text(this, "Pinned", 12, Ui.DIM, true);
        pinnedTitle.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
        body.addView(pinnedTitle);
        for (final String key : pinned) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
            row.addView(Ui.icon(this, collectionIcon(key), Ui.TEXT, 18),
                    new LinearLayout.LayoutParams(Ui.dp(this, 18), Ui.dp(this, 18)));
            TextView name = Ui.text(this, key, 14, Ui.TEXT, false);
            name.setPadding(Ui.dp(this, 12), 0, 0, 0);
            row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView unpin = Ui.text(this, "Unpin", 12, Ui.ACCENT, true);
            row.addView(unpin);
            row.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    List<String> next = new ArrayList<String>(pinned);
                    next.remove(key);
                    Prefs.setPinnedCollections(MainActivity.this, next);
                    pinDialog.dismiss();
                    setTab(1);
                }
            });
            body.addView(row);
        }

        TextView moreTitle = Ui.text(this, "Select to pin", 12, Ui.DIM, true);
        moreTitle.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 6));
        body.addView(moreTitle);
        for (final String key : COLLECTION_KEYS) {
            if (pinned.contains(key)) continue;
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
            row.addView(Ui.icon(this, collectionIcon(key), Ui.TEXT, 18),
                    new LinearLayout.LayoutParams(Ui.dp(this, 18), Ui.dp(this, 18)));
            TextView name = Ui.text(this, key, 14, Ui.TEXT, false);
            name.setPadding(Ui.dp(this, 12), 0, 0, 0);
            row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(Ui.text(this, "Pin", 12, Ui.ACCENT, true));
            row.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    List<String> next = new ArrayList<String>(Prefs.pinnedCollections(MainActivity.this));
                    if (!next.contains(key)) next.add(key);
                    Prefs.setPinnedCollections(MainActivity.this, next);
                    pinDialog.dismiss();
                    setTab(1);
                }
            });
            body.addView(row);
        }

        android.widget.ScrollView sc = new android.widget.ScrollView(this);
        sc.addView(body);
        pinDialog = new AlertDialog.Builder(this)
                .setTitle("Collections on the Collections tab")
                .setView(sc)
                .setNegativeButton("Done", null)
                .create();
        pinDialog.show();
    }

    private ScrollView buildCreateTab() {
        createTiles.clear();
        ScrollView sc = new ScrollView(this);
        sc.setVerticalScrollBarEnabled(false);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 24));


        col.addView(sectionHeader("Start from a photo", null, null));
        LinearLayout big = new LinearLayout(this);
        big.setOrientation(LinearLayout.HORIZONTAL);
        big.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), 0);
        big.addView(bigCard("Make a collage", "2 to 9 photos", R.drawable.ic_collage, null, new View.OnClickListener() {
            public void onClick(View v) { startCollagePick(null); }
        }), new LinearLayout.LayoutParams(0, Ui.dp(this, 150), 1f));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, Ui.dp(this, 150), 1f);
        blp.setMargins(Ui.dp(this, 8), 0, 0, 0);
        big.addView(bigCard("Text on a photo", "Write on it", R.drawable.ic_text, createSubject(), new View.OnClickListener() {
            public void onClick(View v) { openCreate(2); }
        }), blp);
        col.addView(big);

        LinearLayout big2 = new LinearLayout(this);
        big2.setOrientation(LinearLayout.HORIZONTAL);
        big2.setPadding(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 16), 0);
        big2.addView(bigCard("Make it bigger", "Up to 4K", R.drawable.ic_upscale, createSubject(), new View.OnClickListener() {
            public void onClick(View v) {
                MediaItem subject = createSubject();
                if (subject == null) { Ui.toast(MainActivity.this, "No photos yet"); return; }
                UpscaleActivity.ITEMS = new ArrayList<MediaItem>();
                UpscaleActivity.ITEMS.add(subject);
                startActivity(new Intent(MainActivity.this, UpscaleActivity.class));
            }
        }), new LinearLayout.LayoutParams(0, Ui.dp(this, 130), 1f));
        LinearLayout.LayoutParams b2lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 130), 1f);
        b2lp.setMargins(Ui.dp(this, 8), 0, 0, 0);
        big2.addView(bigCard("Shrink a photo", "Smaller file", R.drawable.ic_compress, createSubject(), new View.OnClickListener() {
            public void onClick(View v) {
                MediaItem subject = createSubject();
                if (subject == null) { Ui.toast(MainActivity.this, "No photos yet"); return; }
                // one photo, because the tile says one photo
                CompressActivity.ITEMS = new ArrayList<MediaItem>();
                CompressActivity.ITEMS.add(subject);
                startActivity(new Intent(MainActivity.this, CompressActivity.class));
            }
        }), b2lp);
        col.addView(big2);

        LinearLayout big3 = new LinearLayout(this);
        big3.setOrientation(LinearLayout.HORIZONTAL);
        big3.setPadding(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 16), 0);
        big3.addView(bigCard("Use as wallpaper", "Fills the screen", R.drawable.ic_wallpaper, createSubject(), new View.OnClickListener() {
            public void onClick(View v) {
                MediaItem subject = createSubject();
                if (subject == null) { Ui.toast(MainActivity.this, "No photos yet"); return; }
                WallpaperActivity.TARGET = subject.uri;
                startActivity(new Intent(MainActivity.this, WallpaperActivity.class));
            }
        }), new LinearLayout.LayoutParams(0, Ui.dp(this, 120), 1f));
        LinearLayout.LayoutParams b3lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 120), 1f);
        b3lp.setMargins(Ui.dp(this, 8), 0, 0, 0);
        big3.addView(bigCard("Clean up space", "Duplicates, blurry, large videos", R.drawable.ic_clean, null, new View.OnClickListener() {
            public void onClick(View v) { startActivity(new Intent(MainActivity.this, CleanupsActivity.class)); }
        }), b3lp);
        col.addView(big3);

        col.addView(sectionHeader("Recent", null, null));
        // two rows of six: six left half the screen empty, and there is no better use for the space
        java.util.List<MediaItem> recent = (items != null && !items.isEmpty()) ? items : MediaRepo.ALL;
        int shown = 0;
        for (int row = 0; row < 6; row++) {
            LinearLayout strip = new LinearLayout(this);
            strip.setOrientation(LinearLayout.HORIZONTAL);
            strip.setPadding(Ui.dp(this, 16), row == 0 ? 0 : Ui.dp(this, 8), Ui.dp(this, 16), 0);
            for (int k = 0; k < 6; k++) {
                if (shown >= recent.size()) break;
                final MediaItem m = recent.get(shown++);
                ImageView iv = new ImageView(this);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setBackground(Ui.round(Ui.SURFACE2, 16, this));
                iv.setClipToOutline(true);
                Thumbs.load(this, m, iv);
                LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(0, Ui.dp(this, 76), 1f);
                ip.setMargins(0, 0, Ui.dp(this, 8), 0);
                // a recent photo behaves like any other cell: tap opens it, hold starts choosing
                iv.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        Intent view = new Intent(MainActivity.this, ViewerActivity.class);
                        view.putExtra("uri", m.uri.toString());
                        startActivity(view);
                    }
                });
                iv.setOnLongClickListener(new View.OnLongClickListener() {
                    public boolean onLongClick(View v) { selectOne(m); return true; }
                });
                strip.addView(iv, ip);
            }
            if (strip.getChildCount() == 0) break;
            col.addView(strip);
        }
        if (shown == 0) {
            LinearLayout empty = new LinearLayout(this);
            empty.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), 0);
            empty.addView(Ui.text(this, "Your photos will show here", 12, Ui.DIM, false));
            col.addView(empty);
        }

        sc.addView(col);
        createTileKey = subjectKey();   // the labels are right as built; only a change re-labels them
        return sc;
    }

    /** The photo a Create tile will act on: the grid selection, else the newest photo. */
    private MediaItem createSubject() {
        // his selection wins. A tile that opens a photo he did not pick is the one thing a tile
        // must never do, and picking the newest photo was exactly that.
        if (selectionMode && selected.size() == 1) {
            String key = selected.iterator().next();
            for (MediaItem m : items) if (key.equals(m.key())) return m;
            for (MediaItem m : MediaRepo.ALL) if (key.equals(m.key())) return m;
        }
        if (items != null && !items.isEmpty()) return items.get(0);
        if (!MediaRepo.ALL.isEmpty()) return MediaRepo.ALL.get(0);
        return null;
    }

    private String subjectKey() {
        MediaItem m = createSubject();
        return m == null ? "" : m.key();
    }

    /** "IMG_2031.jpg · Smaller file" - the photo first, because that is the part that can surprise him. */
    private String labelFor(MediaItem m, String tail) {
        if (m == null) return "No photos yet";
        String name = m.name == null ? "newest photo" : m.name;
        if (name.length() > 16) name = name.substring(0, 15) + "\u2026";
        return name + " \u00B7 " + tail;
    }

    /** Re-labels the Create tiles when the photo behind them changed, and does nothing otherwise. */
    private void refreshCreateTiles() {
        if (createTiles.isEmpty()) return;
        String key = subjectKey();
        if (key.equals(createTileKey)) return;
        createTileKey = key;
        MediaItem m = createSubject();
        for (Object[] row : createTiles) {
            TextView label = (TextView) row[0];
            String tail = (String) row[1];
            ImageView mini = (ImageView) row[2];
            label.setText(labelFor(m, tail));
            if (m != null) Thumbs.load(this, m, mini);   // the async, cached path: no decode on the UI thread
        }
    }

    /** Names the subject on the tile, so a Create action never picks a photo behind your back. */
    private String subjectLabel(String tail) { return labelFor(createSubject(), tail); }

    private View bigCard(String title, String sub, int iconRes, View.OnClickListener l) {
        return bigCard(title, sub, iconRes, null, l);
    }

    /**
     * A Create card. When the card acts on a photo, that photo is shown as a small thumbnail in the
     * subject line: four cards printing the same truncated file name told the eye nothing.
     */
    private View bigCard(String title, String tail, int iconRes, MediaItem subject, View.OnClickListener l) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.BOTTOM);
        Glass.apply(this, card, 22);
        card.setPadding(Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14));
        card.addView(Ui.icon(this, iconRes, Ui.ACCENT, 22),
                new LinearLayout.LayoutParams(Ui.dp(this, 22), Ui.dp(this, 22)));
        TextView t = Ui.text(this, title, 14, Ui.TEXT, true);
        t.setPadding(0, Ui.dp(this, 8), 0, 0);
        card.addView(t);
        if (subject != null) {
            LinearLayout line = new LinearLayout(this);
            line.setOrientation(LinearLayout.HORIZONTAL);
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.setPadding(0, Ui.dp(this, 6), 0, 0);
            ImageView mini = new ImageView(this);
            mini.setScaleType(ImageView.ScaleType.CENTER_CROP);
            mini.setBackground(Ui.round(Ui.SURFACE2, 8, this));
            mini.setClipToOutline(true);
            Thumbs.load(this, subject, mini);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(Ui.dp(this, 24), Ui.dp(this, 24));
            mlp.setMargins(0, 0, Ui.dp(this, 8), 0);
            line.addView(mini, mlp);
            TextView subLabel = Ui.text(this, labelFor(subject, tail), 11, Ui.DIM, false);
            // one line: the photo name is the part that must stay readable, so the tail gives way
            subLabel.setSingleLine(true);
            subLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);
            line.addView(subLabel);
            card.addView(line);
            // kept so the label can be corrected in place when his selection changes
            createTiles.add(new Object[]{subLabel, tail, mini});
        } else {
            card.addView(Ui.text(this, tail, 11, Ui.DIM, false));
        }
        card.setOnClickListener(l);
        return card;
    }

    private void openCreate(int which) {
        if (which == 0) startCollagePick(null);
        else if (which == 1) {
            MediaItem subject = createSubject();
            if (subject == null || subject.uri == null) { Ui.toast(this, "No photos yet"); return; }
            WallpaperActivity.TARGET = subject.uri;
            startActivity(new Intent(this, WallpaperActivity.class));
        } else if (which == 2) {
            MediaItem subject = createSubject();
            if (subject == null || subject.uri == null) { Ui.toast(this, "No photos yet"); return; }
            Intent edit = new Intent(this, EditorActivity.class);
            edit.putExtra("uri", subject.uri.toString());
            startActivity(edit);
        } else {
            List<MediaItem> shown = shownItems();
            if (shown.isEmpty()) { Ui.toast(this, "No photos to compress"); return; }
            CompressActivity.ITEMS = new ArrayList<MediaItem>(shown);
            startActivity(new Intent(this, CompressActivity.class));
        }
    }

    private String versionName() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (Throwable t) { return ""; }
    }

    private String albumCountLabel(int n) { return n + (n == 1 ? " album" : " albums"); }

    /**
     * A gallery that hides a real photo is worse than one that shows a ghost, so nothing is dropped
     * without being counted on the screen he is looking at.
     */
    private void showSkippedLine() {
        if (checkLine == null) return;
        int dropped = MediaRepo.SKIPPED_ABSENT + MediaRepo.SKIPPED_EMPTY + MediaRepo.SKIPPED_NO_PATH;
        int unchecked = MediaRepo.SKIPPED_UNCONFIRMED;
        if (partialPhotoAccess()) {
            // he allowed some photos, not all: say so rather than let the library look complete
            checkLine.setText("Showing only the photos you allowed \u00B7 tap to allow all");
            checkLine.setVisibility(View.VISIBLE);
            return;
        }
        if (dropped == 0 && unchecked == 0) { checkLine.setVisibility(View.GONE); return; }
        // short enough to stay one line in the header; the detail is behind the tap
        StringBuilder b = new StringBuilder();
        if (dropped > 0) b.append(dropped).append(" not on the phone");
        if (unchecked > 0) {
            if (b.length() > 0) b.append(" \u00B7 ");
            b.append(unchecked).append(" could not be checked");
        }
        b.append(" \u00B7 tap");
        checkLine.setText(b.toString());
        checkLine.setVisibility(View.VISIBLE);
    }

    private void explainSkipped() {
        int dropped = MediaRepo.SKIPPED_ABSENT + MediaRepo.SKIPPED_EMPTY + MediaRepo.SKIPPED_NO_PATH;
        int unchecked = MediaRepo.SKIPPED_UNCONFIRMED;
        int onCard = MediaRepo.SKIPPED_UNCONFIRMED_CARD;
        int elsewhere = unchecked - onCard;
        StringBuilder m = new StringBuilder();
        m.append(dropped).append(dropped == 1 ? " entry" : " entries")
                .append(" the phone's photo index lists could not be matched to a file that is there, so ")
                .append(dropped == 1 ? "it is" : "they are").append(" not shown. Their index entries are left ")
                .append("alone - hiding a wrong entry is safe, deleting one is not until we know what it is.");
        if (elsewhere > 0) {
            m.append("\n\n").append(elsewhere).append(elsewhere == 1 ? " photo" : " photos")
                    .append(" could not be opened by the phone, so the app cannot tell whether ")
                    .append(elsewhere == 1 ? "it is" : "they are").append(" there. Shown with a red tint, ")
                    .append("counted here, never hidden.");
        }
        if (onCard > 0) {
            m.append("\n\n").append(onCard).append(onCard == 1 ? " photo is" : " photos are")
                    .append(" on a card the phone reports but will not let the app read. There the file may ")
                    .append("well exist behind a permission the app does not have, so ")
                    .append(onCard == 1 ? "it is" : "they are").append(" shown with a red tint rather than hidden.");
        }
        m.append("\n\nNothing is hidden without being counted here.");
        new AlertDialog.Builder(this)
                .setTitle("What is not shown")
                .setMessage(m.toString())
                .setPositiveButton("Close", null)
                .show();
    }

    private String countLabel(int n) {
        return n + (n == 1 ? " item" : " items");
    }

    private List<MediaItem> shownItems() {
        if (tab == 2) {
            List<MediaItem> favs = new ArrayList<MediaItem>();
            for (MediaItem m : items) if (MediaRepo.FAVS.contains(m.key())) favs.add(m);
            return favs;
        }
        List<MediaItem> base = items;
        if (albumFilter != null) {
            base = new ArrayList<MediaItem>();
            for (MediaItem m : items) if (m.bucketId == albumFilter) base.add(m);
        }
        if (filter == 1) {
            List<MediaItem> favs = new ArrayList<MediaItem>();
            for (MediaItem m : base) if (MediaRepo.FAVS.contains(m.key())) favs.add(m);
            base = favs;
        } else if (filter == 2) {
            List<MediaItem> vids = new ArrayList<MediaItem>();
            for (MediaItem m : base) if (m.video) vids.add(m);
            base = vids;
        } else if (filter == 3) {
            List<MediaItem> shots = new ArrayList<MediaItem>();
            for (MediaItem m : base) if (m.bucket != null && m.bucket.toLowerCase().contains("screenshot")) shots.add(m);
            base = shots;
        }
        if (query.length() == 0) return base;
        List<MediaItem> out = new ArrayList<MediaItem>();
        String q = query.toLowerCase();
        for (MediaItem m : base) {
            if ((m.bucket != null && m.bucket.toLowerCase().contains(q))
                    || (m.name != null && m.name.toLowerCase().contains(q))
                    || MediaRepo.dayLabel(m.dateSec).toLowerCase().contains(q)) out.add(m);
        }
        return out;
    }

    private void refreshViews() {
        List<MediaItem> shown = shownItems();
        SHOWN = shown;
        int cols = Prefs.columns(this);
        int w = getResources().getDisplayMetrics().widthPixels;
        int cell = Math.max(Ui.dp(this, 60), (w - Ui.dp(this, 16) - (cols - 1) * Ui.dp(this, 2)) / cols);
        adapter.setData(shown, cols, cell);
        updateSelectionUi();   // the count follows whatever is on screen, every time the screen changes
        titleView.setText(tab == 1 ? "Albums" : (tab == 3 ? "Backup" : (tab == 2 ? "Favourites"
                : (query.length() > 0 ? "\"" + query + "\"" : (albumName == null ? "Memoria" : albumName)))));
        showSkippedLine();
        if (!hasPermission()) subtitleView.setText("Photo access needed");
        else if (!loaded && shown.isEmpty()) subtitleView.setText("");   // no count before the scan
        else if (MediaRepo.LAST_ERROR.length() > 0 && shown.isEmpty()) subtitleView.setText("");
        else subtitleView.setText(tab == 0 || tab == 2 ? countLabel(shown.size()) : (tab == 1 ? albumCountLabel(albumsList().size()) : ""));
        if (emptyState != null) {
            boolean empty = (tab == 0 || tab == 2) && shown.isEmpty();
            emptyState.setVisibility(empty ? View.VISIBLE : View.GONE);
            if (empty) {
                emptyState.bringToFront();
                boolean fav = tab == 2;
                // a failed read is not an empty gallery: say which one it is
                boolean failed = !fav && MediaRepo.LAST_ERROR.length() > 0;
                emptyIcon.setImageResource(fav ? R.drawable.ic_fav : R.drawable.ic_photos);
                // a scan still running is not an empty gallery: say which one it is
                boolean scanning = !fav && !failed && !loaded;
                emptyTitle.setText(scanning ? "Loading your photos"
                        : (fav ? "No favourites yet" : (failed ? "Could not read your photos" : "No photos found")));
                // the sentence and the button have to describe the same step: work out which
                // action this state can offer, then say exactly that
                boolean blocked = !hasPermission() && !canPromptForPermission();
                if (failed) {
                    // the exception belongs in Logs, not on the empty state: say what to do instead
                    MemoriaLog.log("media", MediaRepo.LAST_ERROR);
                    emptySub.setText(blocked
                            ? "Photo access is off. Allow it in Settings, then come back."
                            : "Memoria could not read your gallery. Try again.");
                } else if (scanning) {
                    emptySub.setText("Reading your gallery. A large library takes a few seconds.");
                } else {
                    emptySub.setText(fav ? "Open any photo and tap the heart to keep it here."
                            : (blocked ? "Photo access is off. Allow it in Settings, then come back."
                            : "Allow photo access, then try again."));
                }
                emptyAction.setText(fav ? "Browse photos"
                        : (blocked ? "Open settings"
                        : (failed || !hasPermission() ? "Try again" : "Reload")));
                // while the scan runs there is nothing to press: the button would be a dead control
                emptyAction.setVisibility(scanning ? View.GONE : View.VISIBLE);
            }
        }
        refreshAlbums();
    }

    private static class Album {
        long bucketId;
        String name;
        int count;
        MediaItem cover;
        long newest;
    }

    private List<Album> albumsList() {
        Map<Long, Album> map = new LinkedHashMap<Long, Album>();
        for (MediaItem m : items) {
            Album a = map.get(m.bucketId);
            if (a == null) {
                a = new Album();
                a.bucketId = m.bucketId;
                a.name = m.bucket;
                a.cover = m;
                a.newest = m.dateSec;
                map.put(m.bucketId, a);
            }
            a.count++;
        }
        List<Album> list = new ArrayList<Album>(map.values());
        int sort = Prefs.albumSort(this);
        if (sort == 1) {
            java.util.Collections.sort(list, new java.util.Comparator<Album>() {
                public int compare(Album a, Album b) { return Long.compare(a.newest, b.newest); }
            });
        } else if (sort == 2) {
            java.util.Collections.sort(list, new java.util.Comparator<Album>() {
                public int compare(Album a, Album b) {
                    String an = a.name == null ? "" : a.name.toLowerCase();
                    String bn = b.name == null ? "" : b.name.toLowerCase();
                    return an.compareTo(bn);
                }
            });
        } else if (sort == 3) {
            java.util.Collections.sort(list, new java.util.Comparator<Album>() {
                public int compare(Album a, Album b) { return Integer.compare(b.count, a.count); }
            });
        }
        return list;
    }

    private void refreshAlbums() {
        if (albums.getAdapter() != null) ((BaseAdapter) albums.getAdapter()).notifyDataSetChanged();
    }

    private class AlbumsAdapter extends BaseAdapter {
        // the list is rebuilt from the media on every call, so one pass must not see it change
        // between the count and the row: the same list answers both
        private List<Album> pass = null;

        public int getCount() {
            pass = albumsList();
            return pass.size();
        }
        public Object getItem(int i) {
            List<Album> l = (pass != null) ? pass : albumsList();
            return (i >= 0 && i < l.size()) ? l.get(i) : null;
        }
        public long getItemId(int i) { return i; }

        public View getView(int i, View reuse, ViewGroup p) {
            List<Album> list = (pass != null) ? pass : albumsList();
            if (i < 0 || i >= list.size()) {
                View blank = new View(MainActivity.this);
                blank.setLayoutParams(new AbsListView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(MainActivity.this, 40)));
                return blank;
            }
            Album a = list.get(i);
            LinearLayout wrap;
            ImageView iv;
            TextView name, cnt;
            if (reuse instanceof LinearLayout && ((LinearLayout) reuse).getChildCount() == 1) {
                // a long album list scrolls through the same views instead of building new ones
                wrap = (LinearLayout) reuse;
                LinearLayout row0 = (LinearLayout) wrap.getChildAt(0);
                iv = (ImageView) row0.getChildAt(0);
                LinearLayout col0 = (LinearLayout) row0.getChildAt(1);
                name = (TextView) col0.getChildAt(0);
                cnt = (TextView) col0.getChildAt(1);
            } else {
                wrap = new LinearLayout(MainActivity.this);
                wrap.setPadding(Ui.dp(MainActivity.this, 20), Ui.dp(MainActivity.this, 5), Ui.dp(MainActivity.this, 20), Ui.dp(MainActivity.this, 5));
                LinearLayout row = new LinearLayout(MainActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(Ui.dp(MainActivity.this, 10), Ui.dp(MainActivity.this, 10), Ui.dp(MainActivity.this, 12), Ui.dp(MainActivity.this, 10));
                wrap.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                iv = new ImageView(MainActivity.this);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setBackground(Ui.round(Ui.SURFACE2, 14, MainActivity.this));
                iv.setClipToOutline(true);
                int s = Ui.dp(MainActivity.this, 56);
                row.addView(iv, new LinearLayout.LayoutParams(s, s));
                LinearLayout col = new LinearLayout(MainActivity.this);
                col.setOrientation(LinearLayout.VERTICAL);
                col.setPadding(Ui.dp(MainActivity.this, 14), 0, 0, 0);
                name = Ui.text(MainActivity.this, "", 15, Ui.TEXT, true);
                cnt = Ui.text(MainActivity.this, "", 12, Ui.DIM, false);
                cnt.setPadding(0, Ui.dp(MainActivity.this, 3), 0, 0);
                col.addView(name);
                col.addView(cnt);
                row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                // the chevron is the same icon family as everything else, not a text glyph
                row.addView(Ui.icon(MainActivity.this, R.drawable.ic_chevron, Ui.DIM, 16));
            }
            LinearLayout row = (LinearLayout) wrap.getChildAt(0);
            boolean albumSelected = false;
            if (selectionMode) {
                albumSelected = true;
                boolean any = false;
                for (MediaItem mm : items) {
                    if (mm.bucketId == a.bucketId) {
                        any = true;
                        if (!selected.contains(mm.key())) { albumSelected = false; break; }
                    }
                }
                if (!any) albumSelected = false;
            }
            // the selected row takes the theme accent, never one theme's purple
            row.setBackground(albumSelected
                    ? Ui.roundStroke((0x22 << 24) | (Ui.ACCENT & 0x00FFFFFF), 18, Ui.ACCENT, MainActivity.this)
                    : Ui.glass(MainActivity.this, 18));
            name.setText(a.name);
            cnt.setText(countLabel(a.count));
            iv.setImageResource(R.drawable.ic_photos);
            if (a.cover != null) Thumbs.load(MainActivity.this, a.cover, iv);
            return wrap;
        }
    }

    private void toggleAlbum(Album a) {
        List<MediaItem> inside = new ArrayList<MediaItem>();
        for (MediaItem m : items) if (m.bucketId == a.bucketId) inside.add(m);
        boolean allSelected = true;
        for (MediaItem m : inside) if (!selected.contains(m.key())) { allSelected = false; break; }
        for (MediaItem m : inside) {
            if (allSelected) selected.remove(m.key());
            else selected.add(m.key());
        }
        selectionMode = !selected.isEmpty();
        updateSelectionUi();
        adapter.refresh();
        refreshAlbums();
    }

    private LinearLayout buildSelectionBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Ui.SURFACE_SOLID);
        bar.setPadding(Ui.dp(this, 18), Ui.dp(this, 8), Ui.dp(this, 12), Ui.dp(this, 8));
        // an X where every gallery puts one; back does the same, and so does Exit selection
        selClose = Ui.icon(this, R.drawable.ic_close, Ui.TEXT, 20);
        selClose.setPadding(Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 10));
        selClose.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (collagePick) exitCollagePick(); else exitSelection();
            }
        });
        LinearLayout.LayoutParams xlp = new LinearLayout.LayoutParams(
                Ui.dp(this, Ui.ICON_TARGET), Ui.dp(this, Ui.ICON_TARGET));
        xlp.setMargins(0, 0, Ui.dp(this, 6), 0);
        bar.addView(selClose, xlp);

        selCount = Ui.text(this, "0 selected", 14, Ui.TEXT, true);
        bar.addView(selCount, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        // three real actions plus an overflow, each with a proper tap target
        View share = selButton(R.drawable.ic_share, new View.OnClickListener() {
            public void onClick(View v) { shareSelected(); }
        });
        View del = selButton(R.drawable.ic_delete, new View.OnClickListener() {
            public void onClick(View v) { deleteSelected(); }
        });
        View more = selButton(R.drawable.ic_more, new View.OnClickListener() {
            public void onClick(View v) { selectionMore(); }
        });
        bar.addView(share);
        bar.addView(del);
        bar.addView(more);
        selIcons.add(share);
        selIcons.add(del);
        selIcons.add(more);

        // the collage picker borrows this bar: one way of choosing photos, not two
        collageCancel = Ui.pillButton(this, "Cancel", false);
        collageCancel.setTextSize(12);
        collageCancel.setVisibility(View.GONE);
        collageCancel.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { exitCollagePick(); }
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.setMargins(0, 0, Ui.dp(this, 8), 0);
        bar.addView(collageCancel, clp);

        collageConfirm = Ui.pillButton(this, "Collage", true);
        collageConfirm.setTextSize(12);
        collageConfirm.setVisibility(View.GONE);
        collageConfirm.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { confirmCollage(); }
        });
        bar.addView(collageConfirm, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return bar;
    }

    /** One icon with a 44dp tap target, drawn centred so it is never squeezed out of its box. */
    private View selButton(int res, View.OnClickListener l) {
        FrameLayout box = new FrameLayout(this);
        box.setBackground(Ui.glass(this, 999));
        box.setClickable(true);
        box.setOnClickListener(l);
        ImageView iv = Ui.icon(this, res, Ui.TEXT, Ui.ICON_ACTION);
        FrameLayout.LayoutParams ip = new FrameLayout.LayoutParams(
                Ui.dp(this, Ui.ICON_ACTION), Ui.dp(this, Ui.ICON_ACTION));
        ip.gravity = Gravity.CENTER;
        box.addView(iv, ip);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                Ui.dp(this, Ui.ICON_TARGET), Ui.dp(this, Ui.ICON_TARGET));
        lp.setMargins(Ui.dp(this, 8), 0, 0, 0);
        box.setLayoutParams(lp);
        return box;
    }

    /** Everything that does not fit in the bar lives here, behind one clear button. */
    private void selectionMore() {
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        final List<MediaItem> sel = selectedItems();
        // with exactly one photo chosen, the actions that used to live in the hold sheet belong
        // here: same photo, same place as every other action on a selection
        final boolean single = sel.size() == 1;

        if (single) {
            addSheetRow(list, "Make a collage with it", new Runnable() {
                public void run() { sheetDismiss.run(); startCollagePick(sel.get(0)); }
            });
            addSheetRow(list, "Write on it", new Runnable() {
                public void run() {
                    sheetDismiss.run();
                    Intent edit = new Intent(MainActivity.this, EditorActivity.class);
                    edit.putExtra("uri", sel.get(0).uri.toString());
                    startActivity(edit);
                }
            });
            addSheetRow(list, "Use as wallpaper", new Runnable() {
                public void run() {
                    sheetDismiss.run();
                    WallpaperActivity.TARGET = sel.get(0).uri;
                    startActivity(new Intent(MainActivity.this, WallpaperActivity.class));
                }
            });
            addSheetRow(list, "Make it bigger", new Runnable() {
                public void run() {
                    sheetDismiss.run();
                    UpscaleActivity.ITEMS = new ArrayList<MediaItem>();
                    UpscaleActivity.ITEMS.add(sel.get(0));
                    startActivity(new Intent(MainActivity.this, UpscaleActivity.class));
                }
            });
            addSheetRow(list, "Shrink it", new Runnable() {
                public void run() {
                    sheetDismiss.run();
                    CompressActivity.ITEMS = new ArrayList<MediaItem>();
                    CompressActivity.ITEMS.add(sel.get(0));
                    startActivity(new Intent(MainActivity.this, CompressActivity.class));
                }
            });
            addSheetRow(list, "Favourite", new Runnable() {
                public void run() { sheetDismiss.run(); favSelected(); }
            });
        } else {
            addSheetRow(list, "Select all", new Runnable() {
                public void run() {
                    for (MediaItem m : shownItems()) selected.add(m.key());
                    selectionMode = true;
                    updateSelectionUi();
                    adapter.refresh();
                    sheetDismiss.run();
                }
            });
            addSheetRow(list, "Favourite", new Runnable() {
                public void run() { sheetDismiss.run(); favSelected(); }
            });
            addSheetRow(list, "Make a collage", new Runnable() {
                public void run() {
                    List<MediaItem> chosen = selectionOrExplain();
                    if (chosen == null) return;
                    CollageActivity.ITEMS = chosen;
                    sheetDismiss.run();
                    startActivity(new Intent(MainActivity.this, CollageActivity.class));
                }
            });
        }
        addSheetRow(list, single ? "Compress" : "Compress", new Runnable() {
            public void run() {
                List<MediaItem> chosen = selectionOrExplain();
                if (chosen == null) return;
                CompressActivity.ITEMS = chosen;
                sheetDismiss.run();
                startActivity(new Intent(MainActivity.this, CompressActivity.class));
            }
        });
        addSheetRow(list, "Move to vault", new Runnable() {
            public void run() { sheetDismiss.run(); moveToVault(); }
        });
        addSheetRow(list, "Exit selection", new Runnable() {
            public void run() { sheetDismiss.run(); exitSelection(); }
        });

        final android.app.Dialog d = Sheet.show(this, single ? "Selected photo" : "Selected", list);
        sheetDismiss = new Runnable() {
            public void run() { try { d.dismiss(); } catch (Throwable ignored) { } }
        };
    }

    /** One line in an action sheet, so every entry is built the same way. */
    private void addSheetRow(LinearLayout list, String label, final Runnable action) {
        TextView row = Ui.text(this, label, 15, Ui.TEXT, false);
        row.setPadding(Ui.dp(this, 4), Ui.dp(this, 13), Ui.dp(this, 4), Ui.dp(this, 13));
        row.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { action.run(); }
        });
        list.addView(row);
    }

    private Runnable sheetDismiss = new Runnable() { public void run() { } };

    public void onOpen(int index, MediaItem m) {
        Intent i = new Intent(this, ViewerActivity.class);
        i.putExtra("index", index);
        // for a result, so a photo deleted inside the viewer cannot stay in the grid behind it
        startActivityForResult(i, REQ_VIEW);
    }

    public void onPeek(int index, MediaItem m, View cell) {
        // kept for the album list, which still shows a cover full screen on hold
        QuickPreview.show(this, m, cell);
    }

    public void onToggle(int index, MediaItem m) {
        if (!selectionMode) {
            selectionMode = true;
            selected.clear();
        }
        String k = m.key();
        if (selected.contains(k)) {
            selected.remove(k);
        } else {
            if (collagePick && selectedItems().size() >= 9) {
                Ui.toast(this, "A collage holds up to 9 photos");
                return;
            }
            selected.add(k);
        }
        // in the picker an empty selection is a state to explain, not a reason to close it
        if (selected.isEmpty() && !collagePick) selectionMode = false;
        updateSelectionUi();
        adapter.refresh();
    }

    public boolean isSelection() { return selectionMode; }

    public boolean isSelected(MediaItem m) { return selected.contains(m.key()); }

    private void updateSelectionUi() {
        if (selectionBar == null) return;   // called while the screen is still being built
        selectionBar.setVisibility(selectionMode ? View.VISIBLE : View.GONE);
        if (navWrap != null) navWrap.setVisibility(selectionMode ? View.GONE : View.VISIBLE);
        if (searchPill != null) searchPill.setVisibility(selectionMode ? View.GONE
                : ((tab == 0 || (tab == 1 && !showingBackup)) ? View.VISIBLE : View.GONE));
        // the bar must count what an action will actually act on, not keys left over from another view
        int actionable = selectedItems().size();
        if (actionable == 0 && !selected.isEmpty()) {
            // A view change no longer drops anything, so this is the one case left: the photo itself
            // went away between selecting it and acting on it. One going quietly is noise; eight is
            // the failure this morning was about.
            int lost = selected.size();
            selected.clear();
            if (lost >= 2) Ui.toast(this, "Selection cleared - those photos are no longer in the gallery");
        }
        boolean pick = collagePick;
        // the picker already has its own Cancel; the bar shows one way out, never two
        if (selClose != null) selClose.setVisibility(pick ? View.GONE : View.VISIBLE);
        if (collageConfirm != null) collageConfirm.setVisibility(pick ? View.VISIBLE : View.GONE);
        if (collageCancel != null) collageCancel.setVisibility(pick ? View.VISIBLE : View.GONE);
        for (int i = 0; i < selIcons.size(); i++) {
            selIcons.get(i).setVisibility(pick ? View.GONE : View.VISIBLE);
        }
        if (pick) {
            boolean ok = actionable >= 2 && actionable <= 9;
            // dimmed, not disabled: tapping it has to be able to say why
            if (collageConfirm != null) collageConfirm.setAlpha(ok ? 1f : 0.5f);
            String why = actionable < 2 ? " \u00B7 choose at least 2"
                    : (actionable > 9 ? " \u00B7 up to 9" : " \u00B7 tap Collage");
            selCount.setText(actionable + (actionable == 1 ? " photo" : " photos") + why);
        } else {
            selCount.setText(actionable + " selected");
        }
    }

    /** Create -> Make a collage: the grid becomes the picker, with one photo already chosen if given. */
    private void startCollagePick(MediaItem preselect) {
        if (items == null || items.isEmpty()) { Ui.toast(this, "No photos to choose from yet"); return; }
        collagePick = true;
        selectionMode = true;
        selected.clear();
        if (preselect != null) selected.add(preselect.key());
        setTab(0);
        updateSelectionUi();
        adapter.refresh();
        Ui.toast(this, "Choose 2 to 9 photos");
    }

    /** Selection mode with this one photo chosen, from anywhere that is not the grid itself. */
    private void selectOne(MediaItem m) {
        if (m == null) return;
        collagePick = false;
        selectionMode = true;
        selected.clear();
        selected.add(m.key());
        setTab(0);
        updateSelectionUi();
        adapter.refresh();
    }

    private void confirmCollage() {
        List<MediaItem> sel = selectedItems();
        if (sel.size() < 2) { Ui.toast(this, "Choose at least 2 photos"); return; }
        if (sel.size() > 9) { Ui.toast(this, "A collage holds up to 9 photos"); return; }
        CollageActivity.ITEMS = new ArrayList<MediaItem>(sel);
        collagePick = false;
        selectionMode = false;
        selected.clear();
        updateSelectionUi();
        adapter.refresh();
        startActivity(new Intent(this, CollageActivity.class));
    }

    private void exitCollagePick() {
        collagePick = false;
        selectionMode = false;
        selected.clear();
        updateSelectionUi();
        adapter.refresh();
        setTab(2);   // back where he started
    }

    private void exitSelection() {
        selectionMode = false;
        selected.clear();
        updateSelectionUi();
        adapter.refresh();
    }

    /**
     * The selected photos, or null after saying why there are none. A tap that does nothing and
     * says nothing is indistinguishable from a broken app, so nothing here returns in silence.
     */
    private List<MediaItem> selectionOrExplain() {
        List<MediaItem> sel = selectedItems();
        if (!sel.isEmpty()) return sel;
        if (!selected.isEmpty()) {
            // he did select something, it is just not in the list he is looking at now
            Ui.toast(this, "Those photos are not in this view. Go back to Photos and select them there.");
        } else {
            Ui.toast(this, "Select photos first");
        }
        return null;
    }

    /**
     * A selection key that no longer matches a photo is dropped, and he is told once. Without this
     * a key left over from another view or from a photo that has since gone sits in the set and
     * every action silently acts on fewer items than he selected.
     */
    private void pruneSelection() {
        if (selected.isEmpty()) return;
        java.util.Set<String> live = new java.util.HashSet<String>();
        for (MediaItem m : items) live.add(m.key());
        int before = selected.size();
        selected.retainAll(live);
        int gone = before - selected.size();
        if (gone <= 0) return;
        if (selected.isEmpty()) selectionMode = false;
        // a key can go for two reasons - the file is gone, or it is not in this list any more - and
        // this cannot tell them apart, so it says the neutral one instead of the alarming one
        Ui.toast(this, gone + (gone == 1 ? " selected photo is" : " selected photos are") + " not in this list");
        updateSelectionUi();
        if (adapter != null) adapter.refresh();
    }

    /**
     * What he selected, not what the current screen happens to show. The set is keyed by photo, so
     * a selection made in Photos survives a look into an album or a search, and an action acts on
     * all of it - which is what the count in the bar has always promised.
     */
    private List<MediaItem> selectedItems() {
        List<MediaItem> out = new ArrayList<MediaItem>();
        for (MediaItem m : items) if (selected.contains(m.key())) out.add(m);
        return out;
    }

    private void moveToVault() {
        final List<MediaItem> sel = selectionOrExplain();
        if (sel == null) return;
        if (!VaultStore.hasPin(this)) {
            startActivity(new Intent(this, VaultActivity.class));
            Ui.toast(this, "Set a vault PIN first, then select photos again");
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Move " + sel.size() + " to the vault?")
                .setMessage("They are encrypted and removed from the gallery, so they will not show in any other app.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Move", new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int w) { askPinThenMove(sel); }
                }).show();
    }

    private void askPinThenMove(final List<MediaItem> sel) {
        final EditText in = new EditText(this);
        in.setHint("Vault PIN");
        in.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        in.setTextColor(Ui.TEXT);
        in.setHintTextColor(Ui.DIM);
        new AlertDialog.Builder(this).setTitle("Enter your PIN").setView(in)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Move", new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int w) {
                        String pin = in.getText().toString().trim();
                        if (!VaultStore.checkPin(MainActivity.this, pin)) { Ui.toast(MainActivity.this, "Wrong PIN"); return; }
                        doMove(sel, pin);
                    }
                }).show();
    }

    private void doMove(final List<MediaItem> sel, final String pin) {
        Ui.toast(this, "Encrypting…");
        new Thread(new Runnable() {
            public void run() {
                int ok = 0, tooBig = 0;
                final ArrayList<MediaItem> moved = new ArrayList<MediaItem>();
                for (MediaItem m : sel) {
                    if (VaultStore.add(MainActivity.this, m, pin)) {
                        moved.add(m);
                        ok++;
                    } else if (m.size > VaultStore.maxVaultBytes()) {
                        tooBig++;
                    }
                }
                final int count = ok, tooBigCount = tooBig;
                ui.post(new Runnable() {
                    public void run() {
                        String msg = count + " encrypted into the vault";
                        if (tooBigCount > 0) {
                            msg += " \u00B7 " + tooBigCount + " too large to encrypt on this phone (limit "
                                    + Ui.size(VaultStore.maxVaultBytes()) + ")";
                        }
                        Ui.toast(MainActivity.this, msg);
                        removeOriginals(moved);
                        exitSelection();
                    }
                });
            }
        }).start();
    }

    /** The photo now lives in the vault, so the copy in the gallery has to really go. */
    private void removeOriginals(ArrayList<MediaItem> items) {
        if (items.isEmpty()) return;
        int gone = 0;
        for (MediaItem m : items) if (TrashStore.deleteFile(this, m)) gone++;
        MediaRepo.NEEDS_RELOAD = true;
        loadMedia();
        if (gone < items.size()) {
            Ui.toast(this, (items.size() - gone) + " original" + (items.size() - gone == 1 ? "" : "s")
                    + " could not be removed from the gallery");
        }
    }

    private void shareSelected() {
        List<MediaItem> sel = selectionOrExplain();
        if (sel == null) return;
        ArrayList<Uri> uris = new ArrayList<Uri>();
        boolean anyVideo = false;
        for (MediaItem m : sel) { uris.add(m.uri); if (m.video) anyVideo = true; }
        Intent i;
        if (uris.size() == 1) {
            i = new Intent(Intent.ACTION_SEND);
            i.putExtra(Intent.EXTRA_STREAM, uris.get(0));
        } else {
            i = new Intent(Intent.ACTION_SEND_MULTIPLE);
            i.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        }
        i.setType(anyVideo ? "*/*" : "image/*");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivity(Intent.createChooser(i, "Share")); }
        catch (Throwable t) { Ui.toast(this, "No app to share with"); }
    }

    private void favSelected() {
        List<MediaItem> sel = selectionOrExplain();
        if (sel == null) return;
        boolean allFav = true;
        for (MediaItem m : sel) if (!MediaRepo.FAVS.contains(m.key())) allFav = false;
        for (MediaItem m : sel) {
            if (allFav) MediaRepo.FAVS.remove(m.key());
            else MediaRepo.FAVS.add(m.key());
        }
        saveFavs();
        Ui.toast(this, allFav ? "Removed from favourites" : "Added to favourites");
        exitSelection();
        refreshViews();
    }

    private void deleteSelected() {
        final List<MediaItem> sel = selectionOrExplain();
        if (sel == null) return;
        // removing a photo needs the write permission, not just the read one the app checks to
        // browse. Ask for it here, with a reason, instead of failing item by item later.
        if (!TrashStore.canDelete(this)) {
            pendingDelete = sel;
            Ui.toast(this, "Memoria needs permission to remove photos, not only to show them");
            requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_WRITE);
            return;
        }
        confirmDelete(sel);
    }

    /** The last thing before anything moves: how many, and which of them he cannot see. */
    private void confirmDelete(final List<MediaItem> sel) {
        new AlertDialog.Builder(this)
                .setTitle("Delete " + sel.size() + (sel.size() == 1 ? " item?" : " items?"))
                .setMessage("They go to Trash and can be put back for 30 days."
                        + offScreenNote(sel))
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete", new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int w) { doDelete(sel); }
                }).show();
    }

    /**
     * The delete runs on its own thread and shows what it is doing. Moving one item copies its
     * bytes and removes the original, which on this phone is slow enough that a loop of them here
     * froze the screen: he had no numbers and no way to stop.
     */
    /**
     * Android does not let an app write to the memory card, however granted its storage permission
     * is. The one way through is the folder picker, and it is worth one explanation before it opens.
     */
    void showCardOffer(int n) {
        // asked once, declined once, then the toast and the Settings row carry it: no nagging
        if (Prefs.cardDeclined(this) && !CardStore.has(this)) return;
        boolean already = CardStore.has(this);
        String msg = already
                ? "The folder you allowed does not include " + (n == 1 ? "this photo" : "these photos")
                        + ". Pick the card again and Memoria can remove them."
                : "Allow Memoria to remove photos from the memory card. Android will ask you to pick "
                        + "the card once, and it is remembered. Photos on the phone's own storage are "
                        + "not affected.";
        new AlertDialog.Builder(this)
                .setTitle(n == 1 ? "1 photo is on the memory card" : n + " photos are on the memory card")
                .setMessage(msg)
                .setNegativeButton("Not now", new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int w) { Prefs.setCardDeclined(MainActivity.this, true); }
                })
                .setPositiveButton(already ? "Pick again" : "Allow", new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int w) {
                        try { startActivityForResult(CardStore.picker(), REQ_CARD); }
                        catch (Throwable t) { Ui.toast(MainActivity.this, "This phone has no folder picker"); }
                    }
                }).show();
    }

    /**
     * The permission is granted and the phone still refuses to remove files - the maker's own
     * storage switch. Saying "nothing could be moved" again and stopping there is a wall.
     */
    private void showBlockedByPhone() {
        new AlertDialog.Builder(this)
                .setTitle("Your phone is blocking Memoria")
                .setMessage("The app has permission to remove photos, but your phone is refusing. "
                        + "Open the app's settings and allow Storage (Vivo calls it Storage or "
                        + "File and media), then try again. Nothing was deleted.")
                .setNegativeButton("Not now", null)
                .setPositiveButton("Open settings", new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int w) { openAppSettings(); }
                }).show();
    }

    /** With a selection that reaches past this screen, the confirm says so in its own sentence. */
    private String offScreenNote(List<MediaItem> sel) {
        java.util.Set<String> here = new java.util.HashSet<String>();
        for (MediaItem m : SHOWN) here.add(m.key());
        int away = 0;
        for (MediaItem m : sel) if (!here.contains(m.key())) away++;
        if (away == 0) return "";
        return " " + away + (away == 1 ? " of them is not on this screen." : " of them are not on this screen.");
    }

    private void doDelete(List<MediaItem> sel) {
        if (DeleteJob.busy()) { Ui.toast(this, "A delete is still running"); return; }
        DeleteJob job = new DeleteJob(sel);
        DeleteJob.onFinished = new Runnable() {
            public void run() {
                MediaRepo.NEEDS_RELOAD = true;     // the grid reloads on resume even if this screen is gone
                if (isFinishing()) return;
                if (android.os.Build.VERSION.SDK_INT >= 17 && isDestroyed()) return;
                // after a delete, what is still selected is what still needs deleting - the same
                // rule whether one item did not move or all of them did, so a retry is one tap
                boolean nothingMoved = DeleteJob.LAST_DONE == 0;
                java.util.List<String> keep = DeleteJob.LAST_FAILED_KEYS;
                if (keep == null || keep.isEmpty()) {
                    exitSelection();
                } else {
                    selected.clear();
                    selected.addAll(keep);
                    selectionMode = true;
                    updateSelectionUi();
                }
                loadMedia();
                if (nothingMoved && DeleteJob.LAST_BLOCKED) {
                    // a dialog over a screen he has already left would wait for him in the wrong place
                    if (resumedNow) showBlockedByPhone(); else pendingBlockedDialog = true;
                } else if (DeleteJob.LAST_ON_CARD > 0) {
                    if (resumedNow) showCardOffer(DeleteJob.LAST_ON_CARD); else pendingCardDialog = DeleteJob.LAST_ON_CARD;
                }
            }
        };
        job.start(this);
        DeleteJob.attach(this);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_DELETE) {
            if (res == RESULT_OK) { Ui.toast(this, "Deleted"); loadMedia(); }
            exitSelection();
        }
        if (req == REQ_CARD) {
            Uri picked = (res == RESULT_OK && data != null) ? data.getData() : null;
            if (picked == null) {
                Ui.toast(this, "Nothing was allowed. Card photos stay where they are.");
            } else if (CardStore.take(this, picked)) {
                Ui.toast(this, "Memory card allowed \u00B7 your selection is still there");
            } else {
                Ui.toast(this, "That folder could not be kept. Nothing changed.");
            }
        }
        if (req == REQ_VIEW && MediaRepo.NEEDS_RELOAD) {
            MediaRepo.NEEDS_RELOAD = false;
            loadMedia();
        }
    }

    private void rebuildAlbumSortChips() {
        if (albumSortRow == null) return;
        albumSortRow.removeAllViews();
        String[] names = {"Newest", "Oldest", "Name", "Largest"};
        int active = Prefs.albumSort(this);
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            TextView chip = Ui.chip(this, names[i], active == i);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, Ui.dp(this, 8), 0);
            chip.setLayoutParams(lp);
            chip.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    Prefs.setAlbumSort(MainActivity.this, idx);
                    rebuildAlbumSortChips();
                    refreshAlbums();
                }
            });
            albumSortRow.addView(chip);
        }
        if (!albumsList().isEmpty()) {
            TextView pick = Ui.chip(this, "Select", false);
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            plp.setMargins(Ui.dp(this, 6), 0, Ui.dp(this, 8), 0);
            pick.setLayoutParams(plp);
            pick.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    selectionMode = true;
                    selected.clear();
                    updateSelectionUi();
                    refreshAlbums();
                }
            });
            albumSortRow.addView(pick);
        }
    }

    private void rebuildChips() {
        if (chipsRow == null) return;
        chipsRow.removeAllViews();
        final String[] names = {"All", "Favourites", "Videos", "Screenshots"};
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            TextView chip = Ui.chip(this, names[i], filter == i);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, Ui.dp(this, 8), 0);
            chip.setLayoutParams(lp);
            chip.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    filter = idx;
                    rebuildChips();
                    refreshViews();
                }
            });
            chipsRow.addView(chip);
        }
        // holding a photo opens the quick look now, so choosing starts from this chip
        if (!items.isEmpty()) {
            TextView pick = Ui.chip(this, "Select", false);
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            plp.setMargins(Ui.dp(this, 6), 0, Ui.dp(this, 8), 0);
            pick.setLayoutParams(plp);
            pick.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    selectionMode = true;
                    selected.clear();
                    updateSelectionUi();
                    adapter.refresh();
                }
            });
            chipsRow.addView(pick);
        }
    }

    private void askSearch() {
        final EditText input = field("Album, file name or date", query);
        new AlertDialog.Builder(this).setTitle("Search")
                .setView(input)
                .setPositiveButton("Search", new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int w) {
                        query = input.getText().toString().trim();
                        setTab(0);
                        refreshViews();
                    }
                })
                .setNegativeButton("Clear", new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int w) {
                        query = "";
                        setTab(0);
                        refreshViews();
                    }
                }).show();
    }

    private void openSettings() {
        final String[] labels = new String[]{
                "Theme: " + Ui.THEME_NAMES[Prefs.theme(this)],
                "Appearance: " + (Prefs.dark(this) ? "Dark" : "Light"),
                "Grid: " + Prefs.columns(this) + " columns",
                "Auto backup: " + (Prefs.autoBackup(this) ? "On" : "Off"),
                "About Memoria"};
        new AlertDialog.Builder(this).setTitle("Settings").setItems(labels, new android.content.DialogInterface.OnClickListener() {
            public void onClick(android.content.DialogInterface d, int which) {
                if (which == 0) {
                    new AlertDialog.Builder(MainActivity.this).setTitle("Theme").setItems(Ui.THEME_NAMES, new android.content.DialogInterface.OnClickListener() {
                        public void onClick(android.content.DialogInterface dd, int w) {
                            Prefs.setTheme(MainActivity.this, w);
                            recreate();
                        }
                    }).show();
                } else if (which == 1) {
                    Prefs.setDark(MainActivity.this, !Prefs.dark(MainActivity.this));
                    recreate();
                } else if (which == 2) {
                    final String[] cols = new String[]{"3 columns", "4 columns", "5 columns"};
                    new AlertDialog.Builder(MainActivity.this).setTitle("Grid size").setItems(cols, new android.content.DialogInterface.OnClickListener() {
                        public void onClick(android.content.DialogInterface dd, int w) {
                            Prefs.setColumns(MainActivity.this, w + 3);
                            refreshViews();
                        }
                    }).show();
                } else if (which == 3) {
                    Prefs.setAutoBackup(MainActivity.this, !Prefs.autoBackup(MainActivity.this));
                    refreshBackupStatus();
                } else {
                    new AlertDialog.Builder(MainActivity.this).setTitle("Memoria " + versionName())
                            .setMessage("Gallery, editor and cloud backup.\n\nBuilt for Android 7 and newer.")
                            .setPositiveButton("Close", null).show();
                }
            }
        }).show();
    }

    private TextView backupStatus;
    private ProgressBar backupProgress;
    private TextView backupNow;
    private TextView backupStop;
    private EditText tokenField, repoField;
    private CheckBox autoBox, wifiBox;

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(Ui.glass(this));
        c.setPadding(Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(Ui.dp(this, 14), Ui.dp(this, 6), Ui.dp(this, 14), Ui.dp(this, 6));
        c.setLayoutParams(lp);
        return c;
    }

    private Button primaryButton(String label, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(Ui.onAccent());
        b.setTextSize(15);
        b.setBackground(Ui.round(Ui.ACCENT, 14, this));
        b.setOnClickListener(l);
        b.setPadding(Ui.dp(this, 16), Ui.dp(this, 10), Ui.dp(this, 16), Ui.dp(this, 10));
        return b;
    }

    private EditText field(String hint, String value) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setText(value);
        e.setTextSize(14);
        e.setTextColor(Ui.TEXT);
        e.setHintTextColor(Ui.DIM);
        e.setBackground(Ui.roundStroke(Ui.SURFACE2, 12, Ui.STROKE, this));
        e.setPadding(Ui.dp(this, 12), Ui.dp(this, 8), Ui.dp(this, 12), Ui.dp(this, 8));
        e.setSingleLine(true);
        return e;
    }

    private ScrollView buildBackupTab() {
        ScrollView sc = new ScrollView(this);
        sc.setBackgroundColor(0x00000000);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 26));
        sc.addView(col);

        LinearLayout chipRow = new LinearLayout(this);
        chipRow.setPadding(Ui.dp(this, 20), Ui.dp(this, 8), Ui.dp(this, 20), 0);
        statusChip = Ui.text(this, "", 12, 0xFF6EE7B7, true);
        statusChip.setPadding(Ui.dp(this, 14), Ui.dp(this, 9), Ui.dp(this, 14), Ui.dp(this, 9));
        statusChip.setBackground(Ui.roundStroke(0x1F34D399, 999, 0x5534D399, this));
        chipRow.addView(statusChip);
        col.addView(chipRow);

        LinearLayout setup = card();   // the backup setup card; the Vault is the locked album, a different thing
        setup.addView(Ui.micro(this, "Private backup"));
        // The three steps say where the setup actually stands, not where it started.
        boolean haveToken = Prefs.hfToken(this).length() >= 8;
        boolean verified = haveToken && Prefs.hfUser(this).length() > 0;
        boolean backedUp = Prefs.lastBackup(this) > 0;
        int s1 = haveToken ? 2 : 1;
        int s2 = verified ? 2 : (haveToken ? 1 : 0);
        int s3 = backedUp ? 2 : (verified ? 1 : 0);
        setup.addView(stepRow("01", "Create token", "Open Hugging Face and make a write token", s1));
        setup.addView(stepRow("02", "Paste and verify", "We check it against your account", s2));
        setup.addView(stepRow("03", "Secure backup", "Encrypted on this phone before upload", s3));

        TextView makeToken = Ui.pillButton(this, "Create a free token", false);
        makeToken.setVisibility(haveToken ? View.GONE : View.VISIBLE);   // nothing to create once a token is in
        makeToken.setTextColor(0xFF1A1206);
        makeToken.setBackground(Ui.pillYellow(this));
        makeToken.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://huggingface.co/settings/tokens/new?tokenType=write")));
                } catch (Throwable t) { Ui.toast(MainActivity.this, "No browser found"); }
            }
        });
        LinearLayout.LayoutParams mtlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mtlp.setMargins(0, Ui.dp(this, 14), 0, 0);
        setup.addView(makeToken, mtlp);

        tokenField = field("Paste your token (hf_...)", Prefs.hfToken(this));
        LinearLayout.LayoutParams tfp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tfp.setMargins(0, Ui.dp(this, 12), 0, 0);
        setup.addView(tokenField, tfp);
        repoField = field("Dataset name", Prefs.hfRepo(this));
        LinearLayout.LayoutParams rfp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rfp.setMargins(0, Ui.dp(this, 10), 0, 0);
        setup.addView(repoField, rfp);
        TextView test = Ui.pillButton(this, "Save and verify", false);
        test.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { saveAndTest(); }
        });
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.setMargins(0, Ui.dp(this, 12), 0, 0);
        setup.addView(test, tlp);
        col.addView(setup);

        LinearLayout size = card();
        LinearLayout sizeRow = new LinearLayout(this);
        sizeRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout sizeCol = new LinearLayout(this);
        sizeCol.setOrientation(LinearLayout.VERTICAL);
        sizeValue = Ui.text(this, "0 B", 26, Ui.TEXT, true);
        sizeValue.setLetterSpacing(-0.02f);
        sizeMeta = Ui.text(this, "Nothing backed up yet", 12, Ui.DIM, false);
        sizeCol.addView(sizeValue);
        sizeCol.addView(sizeMeta);
        sizeRow.addView(sizeCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        size.addView(sizeRow);
        backupProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        backupProgress.setMax(100);
        backupProgress.setProgress(0);
        backupProgress.setVisibility(View.GONE);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 6));
        plp.setMargins(0, Ui.dp(this, 12), 0, 0);
        size.addView(backupProgress, plp);
        col.addView(size);

        LinearLayout rules = card();
        rules.addView(toggleRow("Wi-Fi only", "Never spend mobile data", Prefs.wifiOnly(this), new ToggleView.OnChange() {
            public void onChanged(boolean v) { Prefs.setWifiOnly(MainActivity.this, v); }
        }));
        rules.addView(dividerLine());
        rules.addView(toggleRow("Charging only", "Start when the phone is plugged in", Prefs.chargingOnly(this), new ToggleView.OnChange() {
            public void onChanged(boolean v) { Prefs.setChargingOnly(MainActivity.this, v); }
        }));
        rules.addView(dividerLine());
        rules.addView(toggleRow("Encrypt before upload", "AES-256, key stays on this phone", Prefs.encrypt(this), new ToggleView.OnChange() {
            public void onChanged(boolean v) { setEncryption(v); }
        }));
        rules.addView(dividerLine());
        LinearLayout passRow = new LinearLayout(this);
        passRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout passCol = new LinearLayout(this);
        passCol.setOrientation(LinearLayout.VERTICAL);
        passCol.addView(Ui.text(this, "Vault passphrase", 15, Ui.TEXT, true));
        passCol.addView(Ui.text(this, Prefs.passphrase(this).length() >= 6 ? "Set on this phone" : "Not set yet", 12, Ui.DIM, false));
        passRow.addView(passCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView setPass = Ui.chip(this, Prefs.passphrase(this).length() >= 6 ? "Change" : "Set", false);
        setPass.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { askPassphrase(); }
        });
        passRow.addView(setPass);
        rules.addView(passRow);
        col.addView(rules);

        LinearLayout restore = card();
        restore.addView(Ui.text(this, "Restore", 15, Ui.TEXT, true));
        TextView rh = Ui.text(this, "See what is in the cloud and bring it back to this phone.", 12, Ui.DIM, false);
        rh.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 10));
        restore.addView(rh);
        TextView browse = Ui.pillButton(this, "Browse cloud backup", false);
        browse.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { browseCloud(); }
        });
        restore.addView(browse);
        col.addView(restore);

        backupNow = Ui.pillButton(this, "Back up now", true);
        backupNow.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { startBackup(); }
        });
        LinearLayout.LayoutParams bnp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bnp.setMargins(Ui.dp(this, 20), Ui.dp(this, 16), Ui.dp(this, 20), 0);
        col.addView(backupNow, bnp);

        backupStop = Ui.pillButton(this, "Stop", false);
        backupStop.setVisibility(View.GONE);
        backupStop.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { BackupService.stop(MainActivity.this); }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.setMargins(Ui.dp(this, 20), Ui.dp(this, 8), Ui.dp(this, 20), 0);
        col.addView(backupStop, slp);

        return sc;
    }

    private TextView statusChip, sizeValue, sizeMeta;

    /** A setup step: 0 = still to come, 1 = the one you are on, 2 = done. A done step shows a tick,
     *  because a filled number reads as "next" as easily as it reads as "finished". */
    private View stepRow(String number, String title, String sub, int state) {
        boolean done = state == 2;
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.TOP);
        row.setPadding(0, Ui.dp(this, 10), 0, 0);
        TextView num = Ui.text(this, done ? "\u2713" : number, done ? 14 : 12,
                done ? Ui.ACCENT : (state == 1 ? 0xFFFFFFFF : Ui.DIM), true);
        num.setGravity(Gravity.CENTER);
        num.setBackground(state == 1 ? Ui.pill(this) : Ui.pillGhost(this));
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(Ui.dp(this, 34), Ui.dp(this, 34));
        nlp.setMargins(0, 0, Ui.dp(this, 12), 0);
        row.addView(num, nlp);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t = Ui.text(this, title, 15, state == 1 ? Ui.TEXT : Ui.DIM, state == 1);
        if (done) t.setPaintFlags(t.getPaintFlags() | android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);
        col.addView(t);
        TextView s = Ui.text(this, sub, 12, Ui.DIM, false);
        s.setPadding(0, Ui.dp(this, 2), 0, 0);
        col.addView(s);
        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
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

    private View dividerLine() {
        View v = new View(this);
        v.setBackgroundColor(Ui.STROKE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(this, 1)));
        lp.setMargins(0, Ui.dp(this, 12), 0, Ui.dp(this, 12));
        v.setLayoutParams(lp);
        return v;
    }

    private void setEncryption(boolean on) {
        if (on && Prefs.passphrase(this).length() < 6) {
            askPassphrase();
            return;
        }
        if (on && !Prefs.warnedKey(this)) {
            new AlertDialog.Builder(this)
                    .setTitle("Keep this passphrase safe")
                    .setMessage("Backups are encrypted on this phone with AES-256. The passphrase is never uploaded. If you lose it, the backups cannot be restored by anyone, including you.")
                    .setNegativeButton("Cancel", new android.content.DialogInterface.OnClickListener() {
                        public void onClick(android.content.DialogInterface d, int w) { Prefs.setEncrypt(MainActivity.this, false); recreate(); }
                    })
                    .setPositiveButton("I understand", new android.content.DialogInterface.OnClickListener() {
                        public void onClick(android.content.DialogInterface d, int w) {
                            Prefs.setWarnedKey(MainActivity.this, true);
                            Prefs.setEncrypt(MainActivity.this, true);
                            recreate();
                        }
                    }).show();
            return;
        }
        Prefs.setEncrypt(this, on);
        recreate();
    }

    private void askPassphrase() {
        final EditText in = new EditText(this);
        in.setHint("At least 6 characters");
        in.setTextColor(Ui.TEXT);
        in.setHintTextColor(Ui.DIM);
        in.setText(Prefs.passphrase(this));
        new AlertDialog.Builder(this).setTitle("Vault passphrase")
                .setMessage("Used to encrypt backups on this phone. It never leaves the device.")
                .setView(in)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int w) {
                        String p = in.getText().toString();
                        if (p.length() < 6) { Ui.toast(MainActivity.this, "Use at least 6 characters"); return; }
                        Prefs.setPassphrase(MainActivity.this, p);
                        Prefs.setEncrypt(MainActivity.this, true);
                        recreate();
                    }
                }).show();
    }

    private void refreshBackupStatus() {
        if (statusChip == null) return;
        String token = Prefs.hfToken(this);
        String user = Prefs.hfUser(this);
        if (token.length() < 8) {
            statusChip.setText("\u25CF  Not connected yet");
            statusChip.setTextColor(Ui.DIM);
        } else {
            statusChip.setText("\u25CF  Connected" + (user.length() > 0 ? " as " + user : ""));
            statusChip.setTextColor(Ui.dark ? 0xFF6EE7B7 : 0xFF0E7A55);
        }
        int count = BackupDb.count(this);
        long bytes = BackupDb.totalBytes(this);
        sizeValue.setText(bytes > 0 ? Ui.size(bytes) : "0 B");
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("d MMM, h:mm a", java.util.Locale.ENGLISH);
        long last = Prefs.lastBackup(this);
        sizeMeta.setText(count == 0 ? "Nothing backed up yet"
                : (count + (count == 1 ? " file" : " files") + (last > 0 ? " \u00B7 last run " + f.format(new java.util.Date(last)) : "")));
    }

    private void saveAndTest() {
        final String token = tokenField.getText().toString().trim();
        final String repo = repoField.getText().toString().trim();
        if (token.length() < 8) { Ui.toast(this, "Paste your Hugging Face token first"); return; }
        Prefs.setHfToken(this, token);
        Prefs.setHfRepo(this, repo.length() == 0 ? "memoria-backup" : repo);
        Ui.toast(this, "Checking token…");
        new Thread(new Runnable() {
            public void run() {
                String user = null;
                String err = null;
                try { user = HFClient.whoami(token); } catch (Throwable t) { err = t.getMessage(); }
                final String u = user;
                final String e = err;
                ui.post(new Runnable() {
                    public void run() {
                        if (u != null) {
                            Prefs.setHfUser(MainActivity.this, u);
                            Ui.toast(MainActivity.this, "Connected as " + u);
                            refreshBackupStatus();
                        } else {
                            Ui.toast(MainActivity.this, "Could not connect: " + (e == null ? "check the token" : e));
                        }
                    }
                });
            }
        }).start();
    }

    private void startBackup() {
        if (BackupService.running) { Ui.toast(this, "A backup is already running"); return; }
        if (Prefs.hfToken(this).length() < 8) { Ui.toast(this, "Add your Hugging Face token first"); return; }
        if (Prefs.encrypt(this) && Prefs.passphrase(this).length() < 6) {
            Ui.toast(this, "Set a backup passphrase of at least 6 characters first");
            return;
        }
        BackupService.start(this);
        backupStop.setVisibility(View.VISIBLE);
        backupNow.setEnabled(false);
        backupProgress.setVisibility(View.VISIBLE);
        backupProgress.setProgress(0);
    }

    private void browseCloud() {
        final String token = Prefs.hfToken(this);
        if (token.length() < 8) { Ui.toast(this, "Add your Hugging Face token first"); return; }
        Ui.toast(this, "Loading cloud list…");
        new Thread(new Runnable() {
            public void run() {
                List<String> files = new ArrayList<String>();
                List<String> dirs = new ArrayList<String>();
                String err = null;
                try {
                    dirs = HFClient.listDirs(token, Prefs.hfRepo(MainActivity.this), "");
                    files = HFClient.list(token, Prefs.hfRepo(MainActivity.this), "");
                } catch (Throwable t) { err = t.getMessage(); }
                final List<String> f = files;
                final List<String> d = dirs;
                final String e = err;
                ui.post(new Runnable() {
                    public void run() {
                        if (e != null) { Ui.toast(MainActivity.this, "Cloud error: " + e); return; }
                        if (!d.isEmpty()) showFolderDialog(d, f);
                        else showCloudDialog(f);
                    }
                });
            }
        }).start();
    }

    private void showFolderDialog(final List<String> dirs, final List<String> allFiles) {
        final String[] names = new String[dirs.size() + 1];
        for (int i = 0; i < dirs.size(); i++) {
            String p = dirs.get(i);
            names[i] = p.substring(p.lastIndexOf('/') + 1);
        }
        names[dirs.size()] = "Everything";
        new AlertDialog.Builder(this).setTitle("Restore from cloud")
                .setItems(names, new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int which) {
                        if (which == dirs.size()) { showCloudDialog(allFiles); return; }
                        openFolder(dirs.get(which));
                    }
                })
                .setNegativeButton("Cancel", null).show();
    }

    private void openFolder(final String folder) {
        Ui.toast(this, "Loading " + folder + "…");
        new Thread(new Runnable() {
            public void run() {
                List<String> files = new ArrayList<String>();
                String err = null;
                try { files = HFClient.list(Prefs.hfToken(MainActivity.this), Prefs.hfRepo(MainActivity.this), folder); }
                catch (Throwable t) { err = t.getMessage(); }
                final List<String> f = files;
                final String e = err;
                ui.post(new Runnable() {
                    public void run() {
                        if (e != null) { Ui.toast(MainActivity.this, "Cloud error: " + e); return; }
                        showCloudDialog(f);
                    }
                });
            }
        }).start();
    }

    private void showCloudDialog(final List<String> files) {
        if (files.isEmpty()) {
            new AlertDialog.Builder(this).setTitle("Cloud backup").setMessage("Nothing in the cloud yet. Run a backup first.")
                    .setPositiveButton("Close", null).show();
            return;
        }
        final String[] arr = files.toArray(new String[0]);
        new AlertDialog.Builder(this).setTitle(files.size() + " files in cloud")
                .setItems(arr, null)
                .setPositiveButton("Download all", new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int w) { downloadAll(files); }
                })
                .setNegativeButton("Close", null).show();
    }

    /** Reads a file into memory only where the format forces it (encrypted backups). */
    private static byte[] readWhole(java.io.File f) {
        try {
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream((int) Math.min(f.length(), 32 * 1024 * 1024));
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            return bo.toByteArray();
        } catch (Throwable t) {
            return null;
        }
    }

    private void downloadAll(final List<String> files) {
        Ui.toast(this, "Downloading " + files.size() + " files…");
        new Thread(new Runnable() {
            public void run() {
                int ok = 0, skipped = 0;
                String token = Prefs.hfToken(MainActivity.this);
                String repo = Prefs.hfRepo(MainActivity.this);
                Uri lastSaved = null;
                for (String path : files) {
                    String name = path.substring(path.lastIndexOf('/') + 1);
                    boolean enc = name.endsWith(".enc");
                    if (enc && Prefs.passphrase(MainActivity.this).length() < 6) { skipped++; continue; }
                    java.io.File tmp = new java.io.File(getCacheDir(), "dl_" + System.currentTimeMillis() + ".part");
                    try {
                        HFClient.downloadTo(token, repo, path, tmp);
                        if (!tmp.exists() || tmp.length() == 0) { skipped++; continue; }
                        Uri saved = null;
                        if (enc) {
                            // an encrypted file has to be decrypted whole; that cost is the format's, not the copy's
                            byte[] data = readWhole(tmp);
                            if (data == null) { skipped++; continue; }
                            try { data = Crypto.decrypt(data, Prefs.passphrase(MainActivity.this)); }
                            catch (Throwable t) { skipped++; continue; }
                            saved = Save.bytes(MainActivity.this, data, name.substring(0, name.length() - 4));
                        } else {
                            saved = Save.file(MainActivity.this, tmp, name);
                        }
                        if (saved != null) { ok++; lastSaved = saved; } else skipped++;
                    } catch (Throwable t) {
                        skipped++;
                    } finally {
                        try { tmp.delete(); } catch (Throwable ignored) { }
                    }
                }
                final int done = ok, missed = skipped;
                final Uri lastFile = lastSaved;
                ui.post(new Runnable() {
                    public void run() {
                        if (lastFile != null) {
                            SavedBar.show(MainActivity.this, done + (done == 1 ? " file" : " files") + " restored",
                                    lastFile.toString());
                        }
                        Ui.toast(MainActivity.this, done + (done == 1 ? " file" : " files") + " saved to Pictures/Memoria"
                                + (missed > 0 ? " \u00B7 " + missed + " skipped" : ""));
                        loadMedia();
                    }
                });
            }
        }).start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        DeleteJob.attach(this);   // a delete that outlived the screen shows its numbers again
        if (Ui.NEEDS_RECREATE) {
            Ui.NEEDS_RECREATE = false;
            recreate();
            return;
        }
        resumedNow = true;
        registerMediaReceiver();
        String sig = volumesNow();
        if (volumeSignature != null && !sig.equals(volumeSignature)) MediaRepo.NEEDS_RELOAD = true;
        volumeSignature = sig;
        if (pendingBlockedDialog) { pendingBlockedDialog = false; showBlockedByPhone(); }
        if (pendingCardDialog > 0) { int n = pendingCardDialog; pendingCardDialog = 0; showCardOffer(n); }
        Thumbs.onStats = new Runnable() {
            public void run() { updateDiag(); }
        };
        BackupService.listener = new BackupService.Listener() {
            public void onProgress(int done, int total) {
                if (backupProgress == null) return;
                backupProgress.setVisibility(View.VISIBLE);
                backupProgress.setMax(Math.max(1, total));
                backupProgress.setProgress(done);
                if (backupNow != null) backupNow.setEnabled(false);
                if (backupStop != null) backupStop.setVisibility(View.VISIBLE);
            }
            public void onDone(int uploaded, int skipped, int failed, String error) {
                if (backupProgress != null) backupProgress.setVisibility(View.GONE);
                if (backupNow != null) backupNow.setEnabled(true);
                if (backupStop != null) backupStop.setVisibility(View.GONE);
                if (error != null) Ui.toast(MainActivity.this, error);
                else Ui.toast(MainActivity.this, uploaded + (uploaded == 1 ? " file" : " files") + " backed up"
                            + (skipped > 0 ? ", " + skipped + " skipped" : "")
                            + (failed > 0 ? ", " + failed + " failed" : ""));
                refreshBackupStatus();
            }
        };
        if (Prefs.autoBackup(this) && Prefs.hfToken(this).length() > 8 && items.size() > 0) {
            long last = Prefs.lastBackup(this);
            if (System.currentTimeMillis() - last > 6 * 60 * 60 * 1000L && !BackupService.running) BackupService.startAuto(this);
        }
        if (adapter != null) adapter.refresh();
        if (MediaRepo.NEEDS_RELOAD) { MediaRepo.NEEDS_RELOAD = false; loadMedia(); }
        if (tab == 3) refreshBackupStatus();
        // a save made on another screen reloads the grid the moment the file is indexed; if the
        // scan is slow, two short retries still land it instead of waiting for the next open
        MediaRepo.reloadListener = new Runnable() {
            public void run() {
                // a batch of saves fires one callback per file: coalesce them into one reload
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (grid == null) return;
                        grid.removeCallbacks(reloadSoon);
                        grid.postDelayed(reloadSoon, 600);
                    }
                });
            }
        };
        retryScan(0);
    }

    private final Runnable reloadSoon = new Runnable() {
        public void run() {
            MediaRepo.NEEDS_RELOAD = false;
            loadMedia();
        }
    };

    /** Bounded: at most two rechecks, only while a scan is still outstanding. */
    private void retryScan(final int attempt) {
        if (attempt >= 2) return;
        grid.postDelayed(new Runnable() {
            public void run() {
                if (!MediaRepo.SCAN_PENDING && !MediaRepo.NEEDS_RELOAD) return;
                if (MediaRepo.SCAN_PENDING) { retryScan(attempt + 1); return; }
                MediaRepo.NEEDS_RELOAD = false;
                loadMedia();
            }
        }, attempt == 0 ? 2500L : 4000L);
    }

    @Override
    protected void onPause() {
        resumedNow = false;
        unregisterMediaReceiver();
        MediaRepo.reloadListener = null;
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        DeleteJob.detach(this);
        BackupService.listener = null;
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (collagePick) { exitCollagePick(); return; }
        if (selectionMode) { exitSelection(); return; }
        if (query.length() > 0) { query = ""; refreshViews(); return; }
        if (albumFilter != null) { albumFilter = null; albumName = null; refreshViews(); return; }
        super.onBackPressed();
    }
}
