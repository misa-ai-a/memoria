package com.divya.memoria;

import android.net.Uri;

public class MediaItem {
    public long id;
    public long bucketId;
    public String bucket;
    public long dateSec;
    public long size;
    public String mime;
    public String name;
    public String path;   // where the file really lives, when the phone will tell us
    public boolean pathFromRow;   // true when the path came from the row itself, not a lookup
    public boolean unconfirmed;   // shown, but the app could not check whether the file is there
    public boolean video;
    public long durationMs;
    public int width, height;
    public Uri uri;
    public boolean fav;

    public String key() { return (video ? "v" : "i") + id; }
}
