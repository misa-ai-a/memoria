package com.divya.memoria;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.media.MediaMuxer;
import android.net.Uri;

import java.io.File;
import java.nio.ByteBuffer;

/** Container-level helpers: trim without re-encoding. */
public class VideoTools {

    /**
     * Copies the section of the file between startUs and endUs into dst without re-encoding.
     * The copy starts at the sync frame at or before startUs, so the first frame always decodes
     * (a stream cut mid-GOP would show a frozen or black opening). That means the copy can begin
     * up to one keyframe interval before the requested start.
     */
    public static void mux(Context c, Uri src, File dst, long startUs, long endUs) throws Exception {
        MediaExtractor ex = new MediaExtractor();
        ex.setDataSource(c, src, null);
        MediaMuxer mux = new MediaMuxer(dst.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        int rotation = rotationOf(c, src);
        if (rotation != 0) {
            try { mux.setOrientationHint(rotation); } catch (Throwable ignored) { }
        }

        int trackCount = ex.getTrackCount();
        int[] muxIndex = new int[trackCount];
        int added = 0;
        int maxSample = 1 << 20;
        for (int i = 0; i < trackCount; i++) {
            muxIndex[i] = -1;
            MediaFormat f = ex.getTrackFormat(i);
            String mime = f.getString(MediaFormat.KEY_MIME);
            if (mime == null) continue;
            boolean keep = mime.startsWith("video/") || mime.startsWith("audio/");
            if (!keep) continue;
            try {
                muxIndex[i] = mux.addTrack(f);
                added++;
            } catch (Throwable t) {
                muxIndex[i] = -1;
            }
            try {
                if (f.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                    maxSample = Math.max(maxSample, f.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE));
                }
            } catch (Throwable ignored) { }
        }
        if (added == 0) {
            try { mux.release(); } catch (Throwable ignored) { }
            try { ex.release(); } catch (Throwable ignored) { }
            throw new IllegalStateException("no audio or video track");
        }

        ex.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
        long base = -1;
        ByteBuffer buf = ByteBuffer.allocate(maxSample + 1024);
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        int guard = 0;
        try {
            mux.start();
            while (guard++ < 4000000) {
                int track = ex.getSampleTrackIndex();
                if (track < 0) break;
                long time = ex.getSampleTime();
                if (time < 0) break;
                if (base < 0) base = time;
                if (time > endUs) break;
                if (muxIndex[track] >= 0) {
                    buf.clear();
                    int size = ex.readSampleData(buf, 0);
                    if (size > 0) {
                        long pts = time - base;
                        if (pts < 0) pts = 0;
                        info.offset = 0;
                        info.size = size;
                        info.presentationTimeUs = pts;
                        info.flags = ex.getSampleFlags();
                        try {
                            mux.writeSampleData(muxIndex[track], buf, info);
                        } catch (Throwable ignored) { }
                    }
                }
                ex.advance();
            }
            mux.stop();
        } finally {
            try { mux.release(); } catch (Throwable ignored) { }
            try { ex.release(); } catch (Throwable ignored) { }
        }
    }

    public static int rotationOf(Context c, Uri src) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(c, src);
            String v = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
            return v == null ? 0 : Integer.parseInt(v.trim());
        } catch (Throwable t) {
            return 0;
        } finally {
            try { r.release(); } catch (Throwable ignored) { }
        }
    }

    /** Size of a file the app can read through a content uri; 0 when it will not say. */
    public static long sizeOf(Context c, Uri src) {
        try {
            android.database.Cursor cur = c.getContentResolver().query(src, null, null, null, null);
            if (cur != null) {
                try {
                    if (cur.moveToFirst()) {
                        int i = cur.getColumnIndex(android.provider.OpenableColumns.SIZE);
                        if (i >= 0 && !cur.isNull(i)) return cur.getLong(i);
                    }
                } finally { cur.close(); }
            }
        } catch (Throwable ignored) { }
        try {
            android.content.res.AssetFileDescriptor fd = c.getContentResolver().openAssetFileDescriptor(src, "r");
            if (fd != null) { try { return fd.getLength(); } finally { fd.close(); } }
        } catch (Throwable ignored) { }
        return 0;
    }

    public static long durationOf(Context c, Uri src) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(c, src);
            String v = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            return v == null ? 0 : Long.parseLong(v.trim());
        } catch (Throwable t) {
            return 0;
        } finally {
            try { r.release(); } catch (Throwable ignored) { }
        }
    }
}
