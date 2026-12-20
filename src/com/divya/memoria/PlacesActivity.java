package com.divya.memoria;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.List;

/**
 * Places: the photos' own GPS tags plotted on OpenStreetMap tiles, with a plain pin
 * grid when the tiles cannot be fetched. Place names come from a cached lookup of the
 * cluster centre; without a connection the card shows the coordinates instead.
 */
public class PlacesActivity extends BaseActivity {

    private static final int ZOOM = 11;
    private FrameLayout mapArea;
    private LinearLayout cards;
    private TextView credit;
    private List<PlacesSupport.Place> places;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(Ui.background(this));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 8));
        top.addView(Ui.iconButton(this, R.drawable.ic_back, Ui.TEXT, 22, new View.OnClickListener() {
            public void onClick(View v) { finish(); }
        }));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(Ui.dp(this, 8), 0, 0, 0);
        titles.addView(Ui.heading(this, "Places"));
        TextView sub = Ui.text(this, "From the location saved in your photos", 12, Ui.DIM, false);
        titles.addView(sub);
        top.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(top);

        mapArea = new FrameLayout(this);
        mapArea.setBackgroundColor(Ui.dark ? 0xFF0C2333 : Ui.SURFACE2);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        mlp.setMargins(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 16), 0);
        root.addView(mapArea, mlp);

        credit = Ui.text(this, "© OpenStreetMap", 10, Ui.DIM, false);   // a token, because the map area is light in light mode
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.gravity = Gravity.BOTTOM | Gravity.END;
        clp.setMargins(0, 0, Ui.dp(this, 10), Ui.dp(this, 8));
        mapArea.addView(credit, clp);

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        cards = new LinearLayout(this);
        cards.setOrientation(LinearLayout.HORIZONTAL);
        cards.setPadding(Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 16), Ui.dp(this, 16));
        hs.addView(cards);
        root.addView(hs, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(root);
        load();
    }

    private void load() {
        new Thread(new Runnable() {
            public void run() {
                final List<PlacesSupport.Place> found = PlacesSupport.clusters(PlacesActivity.this);
                runOnUiThread(new Runnable() {
                    public void run() {
                        places = found;
                        drawMap();
                        drawCards();
                    }
                });
            }
        }).start();
    }

    private void drawCards() {
        cards.removeAllViews();
        if (places == null || places.isEmpty()) {
            TextView none = Ui.text(this,
                    "No places yet. Photos with a location saved by the camera appear here.",
                    13, Ui.DIM, false);
            none.setPadding(Ui.dp(this, 4), Ui.dp(this, 8), Ui.dp(this, 4), Ui.dp(this, 8));
            cards.addView(none);
            return;
        }
        for (final PlacesSupport.Place p : places) {
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(this, 132),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, Ui.dp(this, 10), 0);
            col.setLayoutParams(lp);

            ImageView cover = new ImageView(this);
            cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
            cover.setBackground(Ui.round(Ui.SURFACE2, 16, this));
            cover.setClipToOutline(true);
            MediaItem m = new MediaItem();
            m.id = p.coverId;
            m.uri = android.content.ContentUris.withAppendedId(
                    android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, p.coverId);
            Thumbs.load(this, m, cover);
            col.addView(cover, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 92)));

            TextView name = Ui.text(this, p.label, 12, Ui.TEXT, true);
            name.setPadding(0, Ui.dp(this, 6), 0, 0);
            name.setMaxLines(1);
            col.addView(name);
            col.addView(Ui.text(this, Ui.count(p.count, "item", "items"), 11, Ui.DIM, false));

            col.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    PlacePhotosActivity.open(PlacesActivity.this, p.lat, p.lon, p.label);
                }
            });
            cards.addView(col);

            if (!p.named) namePlace(p, name);
        }
    }

    /** One lookup per place, cached, so a second visit never asks again. */
    private void namePlace(final PlacesSupport.Place p, final TextView label) {
        new Thread(new Runnable() {
            public void run() {
                final String name = PlacesSupport.nameFor(PlacesActivity.this, p);
                runOnUiThread(new Runnable() {
                    public void run() {
                        p.label = name;
                        label.setText(name);
                    }
                });
            }
        }).start();
    }

    private void drawMap() {
        mapArea.removeAllViews();
        mapArea.addView(credit);
        if (places == null || places.isEmpty()) return;
        final PlacesSupport.Place first = places.get(0);
        final int[] centre = PlacesSupport.tileOf(first.lat, first.lon, ZOOM);
        final int size = Ui.dp(this, 256);
        // a 3x3 block of tiles, centred on the busiest place
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                final ImageView tile = new ImageView(this);
                tile.setScaleType(ImageView.ScaleType.FIT_XY);
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(size, size);
                lp.leftMargin = (dx + 1) * size;
                lp.topMargin = (dy + 1) * size;
                mapArea.addView(tile, lp);
                loadTile(tile, ZOOM, centre[0] + dx, centre[1] + dy);
            }
        }
        mapArea.post(new Runnable() {
            public void run() {
                int w = mapArea.getWidth(), h = mapArea.getHeight();
                if (w == 0 || h == 0) return;
                float originX = w / 2f - size * 1.5f;
                float originY = h / 2f - size * 1.5f;
                final int pinDp = Ui.dp(PlacesActivity.this, 16);
                java.util.List<float[]> taken = new java.util.ArrayList<float[]>();
                for (final PlacesSupport.Place p : places) {
                    double n = Math.pow(2, ZOOM);
                    double px = (p.lon + 180.0) / 360.0 * n;
                    double latRad = Math.toRadians(p.lat);
                    double py = (1.0 - Math.log(Math.tan(latRad) + 1 / Math.cos(latRad)) / Math.PI) / 2.0 * n;
                    float x = originX + (float) ((px - centre[0]) * size);
                    float y = originY + (float) ((py - centre[1]) * size);
                    // two places in the same spot used to hide each other: walk a small ring until clear
                    int tries = 0;
                    while (tries < 12) {
                        boolean clash = false;
                        for (float[] t2 : taken) {
                            if (Math.abs(t2[0] - x) < pinDp && Math.abs(t2[1] - y) < pinDp) { clash = true; break; }
                        }
                        if (!clash) break;
                        double ang = tries * Math.PI / 3.0;
                        x += (float) (Math.cos(ang) * pinDp);
                        y += (float) (Math.sin(ang) * pinDp);
                        tries++;
                    }
                    taken.add(new float[]{x, y});
                    // a 16 dp dot is not a tap target: the dot keeps its size and sits inside a
                    // transparent 48 dp box that takes the touch
                    int touchDp = Ui.dp(PlacesActivity.this, 48);
                    android.widget.FrameLayout hit = new android.widget.FrameLayout(PlacesActivity.this);
                    View dot = new View(PlacesActivity.this);
                    dot.setBackground(Ui.round(0xFFFF4D8D, pinDp / 2, PlacesActivity.this));
                    android.widget.FrameLayout.LayoutParams dlp =
                            new android.widget.FrameLayout.LayoutParams(pinDp, pinDp);
                    dlp.gravity = android.view.Gravity.CENTER;
                    hit.addView(dot, dlp);
                    FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(touchDp, touchDp);
                    plp.leftMargin = (int) x - touchDp / 2;
                    plp.topMargin = (int) y - touchDp / 2;
                    hit.setOnClickListener(new View.OnClickListener() {
                        public void onClick(View v) {
                            PlacePhotosActivity.open(PlacesActivity.this, p.lat, p.lon, p.label);
                        }
                    });
                    mapArea.addView(hit, plp);
                }
            }
        });
    }

    private void loadTile(final ImageView into, final int z, final int x, final int y) {
        new Thread(new Runnable() {
            public void run() {
                Bitmap bmp = null;
                try {
                    HttpURLConnection conn = (HttpURLConnection) new URL(PlacesSupport.tileUrl(z, x, y)).openConnection();
                    conn.setRequestProperty("User-Agent", "Memoria/1.9 (Android photo gallery)");
                    conn.setConnectTimeout(7000);
                    conn.setReadTimeout(7000);
                    InputStream in = conn.getInputStream();
                    bmp = BitmapFactory.decodeStream(in);
                    in.close();
                } catch (Throwable t) {
                    bmp = null;
                }
                final Bitmap result = bmp;
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (result != null) {
                            into.setImageBitmap(result);
                        } else {
                            // no tile: keep our own background and say the map is offline
                            into.setBackgroundColor(Ui.dark ? 0xFF12293A : Ui.SURFACE2);
                            credit.setText("Map offline · © OpenStreetMap when online");
                        }
                    }
                });
            }
        }).start();
    }
}
