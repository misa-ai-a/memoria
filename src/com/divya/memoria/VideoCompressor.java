package com.divya.memoria;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.net.Uri;
import android.view.Surface;

import java.io.File;
import java.nio.ByteBuffer;

/** Re-encodes a video track with MediaCodec. Audio is copied when it is already AAC. */
public class VideoCompressor {

    public interface Callback {
        boolean isCancelled();
        void onProgress(int percent, String stage);
    }

    public static class Result {
        public File file;
        public long bytes;
        public int width, height, bitrate;
        public boolean audioCopied;
        public String note;
    }

    public static class Cancelled extends Exception { }

    public static Result compress(Context c, Uri uri, boolean maxSave, Callback cb) throws Exception {
        MediaExtractor ex = new MediaExtractor();
        ex.setDataSource(c, uri, null);
        int vTrack = -1, aTrack = -1;
        MediaFormat vFormat = null, aFormat = null;
        for (int i = 0; i < ex.getTrackCount(); i++) {
            MediaFormat f = ex.getTrackFormat(i);
            String mime = f.getString(MediaFormat.KEY_MIME);
            if (mime == null) continue;
            if (vTrack < 0 && mime.startsWith("video/")) { vTrack = i; vFormat = f; }
            else if (aTrack < 0 && mime.startsWith("audio/")) { aTrack = i; aFormat = f; }
        }
        if (vTrack < 0 || vFormat == null) { ex.release(); throw new Exception("No video track in this file"); }

        String srcMime = vFormat.getString(MediaFormat.KEY_MIME);
        int srcW = vFormat.containsKey(MediaFormat.KEY_WIDTH) ? vFormat.getInteger(MediaFormat.KEY_WIDTH) : 0;
        int srcH = vFormat.containsKey(MediaFormat.KEY_HEIGHT) ? vFormat.getInteger(MediaFormat.KEY_HEIGHT) : 0;
        if (srcW <= 0 || srcH <= 0) { ex.release(); throw new Exception("This video has no usable size"); }
        long durationUs = vFormat.containsKey(MediaFormat.KEY_DURATION) ? vFormat.getLong(MediaFormat.KEY_DURATION) : 0;
        int srcBitrate = vFormat.containsKey(MediaFormat.KEY_BIT_RATE)
                ? vFormat.getInteger(MediaFormat.KEY_BIT_RATE) : (int) (srcW * srcH * 4L);
        int fps = 30;
        try {
            if (vFormat.containsKey(MediaFormat.KEY_FRAME_RATE)) fps = Math.round(vFormat.getFloat(MediaFormat.KEY_FRAME_RATE));
        } catch (Throwable ignored) {
            try { fps = vFormat.getInteger(MediaFormat.KEY_FRAME_RATE); } catch (Throwable ignored2) { }
        }
        if (fps <= 0 || fps > 120) fps = 30;

        // Target size and bitrate come from one place, so the estimate on the compress screen and
        // the encoder cannot disagree.
        int[] dims = scaledSize(srcW, srcH, maxSave);
        int outW = dims[0], outH = dims[1];
        int outBitrate = outBitrateFor(srcW, srcH, srcBitrate, maxSave);

        int rotation = 0;
        try {
            if (vFormat.containsKey("rotation-degrees")) rotation = vFormat.getInteger("rotation-degrees");
        } catch (Throwable ignored) { }
        ex.selectTrack(vTrack);

        MediaFormat encFormat = MediaFormat.createVideoFormat("video/avc", outW, outH);
        encFormat.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        encFormat.setInteger(MediaFormat.KEY_BIT_RATE, outBitrate);
        encFormat.setInteger(MediaFormat.KEY_FRAME_RATE, fps);
        encFormat.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);

        MediaCodec encoder = MediaCodec.createEncoderByType("video/avc");
        encoder.configure(encFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        Surface surface = encoder.createInputSurface();
        encoder.start();

        MediaCodec decoder;
        try {
            decoder = MediaCodec.createDecoderByType(srcMime);
            decoder.configure(vFormat, surface, null, 0);
            decoder.start();
        } catch (Throwable t) {
            encoder.stop(); encoder.release(); surface.release(); ex.release();
            throw new Exception("This video's codec cannot be re-encoded on this phone");
        }

        File out = new File(c.getCacheDir(), "vc_" + System.currentTimeMillis() + ".mp4");
        MediaMuxer muxer = new MediaMuxer(out.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        try { muxer.setOrientationHint(rotation); } catch (Throwable ignored) { }
        int muxVideo = -1, muxAudio = -1;
        boolean muxStarted = false;

        MediaExtractor audioEx = null;
        boolean audioCopied = false;
        if (aTrack >= 0 && aFormat != null) {
            String am = aFormat.getString(MediaFormat.KEY_MIME);
            if (am == null || !am.equals("audio/mp4a-latm")) {
                try { decoder.stop(); } catch (Throwable ignored) { }
                try { decoder.release(); } catch (Throwable ignored) { }
                try { encoder.stop(); } catch (Throwable ignored) { }
                try { encoder.release(); } catch (Throwable ignored) { }
                try { surface.release(); } catch (Throwable ignored) { }
                try { ex.release(); } catch (Throwable ignored) { }
                throw new Exception("Audio in this video is not AAC, so it cannot be copied safely");
            }
            if (true) {
                audioEx = new MediaExtractor();
                audioEx.setDataSource(c, uri, null);
                audioEx.selectTrack(aTrack);
                audioCopied = true;
            }
        }

        ByteBuffer[] decIn = decoder.getInputBuffers();
        ByteBuffer[] decOut = decoder.getOutputBuffers();
        ByteBuffer[] encOut = encoder.getOutputBuffers();
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        MediaCodec.BufferInfo audioInfo = new MediaCodec.BufferInfo();

        ByteBuffer audioBuf = ByteBuffer.allocate(256 * 1024);
        boolean decInDone = false, decOutDone = false, encDone = false, eosSignaled = false;
        long lastPts = 0;
        long lastActivity = android.os.SystemClock.elapsedRealtime();
        int lastPercent = -1;

        try {
            while (!encDone) {
                if (cb != null && cb.isCancelled()) throw new Cancelled();

                if (!decInDone) {
                    int inIndex = decoder.dequeueInputBuffer(10000);
                    if (inIndex >= 0) {
                        int size = ex.readSampleData(decIn[inIndex], 0);
                        if (size < 0) {
                            decoder.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            decInDone = true;
                        } else {
                            long pts = ex.getSampleTime();
                            decoder.queueInputBuffer(inIndex, 0, size, pts, 0);
                            ex.advance();
                            lastPts = pts;
                        }
                    }
                }

                if (!decOutDone) {
                    int outIndex = decoder.dequeueOutputBuffer(info, 0);
                    if (outIndex >= 0) {
                        lastActivity = android.os.SystemClock.elapsedRealtime();
                        decoder.releaseOutputBuffer(outIndex, true);
                        if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            decOutDone = true;
                            // the encoder only finishes when it is told the surface input has ended
                            if (!eosSignaled) {
                                try { encoder.signalEndOfInputStream(); } catch (Throwable ignored) { }
                                eosSignaled = true;
                            }
                        }
                    }
                }

                int encIndex = encoder.dequeueOutputBuffer(info, 10000);
                if (encIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    muxVideo = muxer.addTrack(encoder.getOutputFormat());
                    if (audioEx != null && aFormat != null) muxAudio = muxer.addTrack(aFormat);
                    muxer.start();
                    muxStarted = true;
                } else if (encIndex >= 0) {
                    lastActivity = android.os.SystemClock.elapsedRealtime();
                    if (info.size > 0 && muxStarted) {
                        muxer.writeSampleData(muxVideo, encOut[encIndex], info);
                    }
                    encoder.releaseOutputBuffer(encIndex, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) encDone = true;
                }

                if (muxStarted && audioEx != null && muxAudio >= 0) {
                    int read = audioEx.readSampleData(audioBuf, 0);
                    if (read > 0) {
                        audioInfo.set(0, read, audioEx.getSampleTime(), audioEx.getSampleFlags());
                        muxer.writeSampleData(muxAudio, audioBuf, audioInfo);
                        audioEx.advance();
                    }
                }

                if (android.os.SystemClock.elapsedRealtime() - lastActivity > 30000) {
                    throw new Exception("The encoder stopped responding on this video");
                }

                if (cb != null && durationUs > 0) {
                    int pct = (int) Math.min(99, (lastPts * 100) / durationUs);
                    if (pct != lastPercent) {
                        lastPercent = pct;
                        cb.onProgress(pct, "Encoding video");
                    }
                }
            }
            // finish the audio track so the tail is not lost
            if (muxStarted && audioEx != null && muxAudio >= 0) {
                int read = audioEx.readSampleData(audioBuf, 0);
                while (read > 0) {
                    audioInfo.set(0, read, audioEx.getSampleTime(), audioEx.getSampleFlags());
                    muxer.writeSampleData(muxAudio, audioBuf, audioInfo);
                    audioEx.advance();
                    read = audioEx.readSampleData(audioBuf, 0);
                }
            }
        } catch (Cancelled ce) {
            try { out.delete(); } catch (Throwable ignored) { }
            throw ce;
        } catch (Throwable t) {
            try { out.delete(); } catch (Throwable ignored) { }
            throw t;
        } finally {
            try { decoder.stop(); } catch (Throwable ignored) { }
            try { decoder.release(); } catch (Throwable ignored) { }
            try { encoder.stop(); } catch (Throwable ignored) { }
            try { encoder.release(); } catch (Throwable ignored) { }
            try { surface.release(); } catch (Throwable ignored) { }
            try { if (muxStarted) muxer.stop(); } catch (Throwable ignored) { }
            try { muxer.release(); } catch (Throwable ignored) { }
            try { ex.release(); } catch (Throwable ignored) { }
            try { if (audioEx != null) audioEx.release(); } catch (Throwable ignored) { }
        }

        Result r = new Result();
        r.file = out;
        r.bytes = out.length();
        r.width = outW;
        r.height = outH;
        r.bitrate = outBitrate;
        r.audioCopied = audioCopied;
        if (r.bytes <= 0) throw new Exception("The encoder produced an empty file");
        return r;
    }


    /** Output size: the long edge capped at 1280 for max save, even numbers always. */
    public static int[] scaledSize(int srcW, int srcH, boolean maxSave) {
        int outW = srcW, outH = srcH;
        if (maxSave) {
            int longEdge = Math.max(srcW, srcH);
            int cap = 1280;
            if (longEdge > cap) {
                float scale = cap / (float) longEdge;
                outW = (int) (srcW * scale);
                outH = (int) (srcH * scale);
            }
        }
        outW = Math.max(2, outW & ~1);
        outH = Math.max(2, outH & ~1);
        return new int[]{outW, outH};
    }

    /**
     * Output bitrate. The floor never lifts the result above the source's own bitrate: a low-bitrate
     * clip compressed at "max save" used to come out LARGER than the original, which is the one thing
     * a compressor must never do.
     */
    public static int outBitrateFor(int srcW, int srcH, int srcBitrate, boolean maxSave) {
        int[] size = scaledSize(srcW, srcH, maxSave);
        int outW = size[0], outH = size[1];
        int src = srcBitrate > 0 ? srcBitrate : (int) (outW * outH * 4L);
        int out = maxSave ? (int) (src * 0.45) : (int) (src * 0.72);
        int floor = maxSave ? 700000 : 1500000;
        if (floor > src) floor = src;              // never spend more bits than the file already uses
        out = Math.max(floor, Math.min(out, 12000000));
        if (outW * outH < 640 * 480) out = Math.min(out, 2500000);
        return Math.max(200000, out);
    }

    /** What the compress screen shows before you commit: the same arithmetic the encoder will use. */
    public static long estimateBytes(long srcBytes, long durationMs, int srcW, int srcH, boolean maxSave) {
        long secs = Math.max(1, durationMs / 1000);
        int srcBitrate = srcBytes > 0 ? (int) Math.min(Integer.MAX_VALUE, srcBytes * 8 / secs) : 0;
        int out = outBitrateFor(srcW, srcH, srcBitrate, maxSave);
        return (long) out / 8 * secs;
    }

    public static String describe(boolean maxSave) {
        return maxSave ? "Max save · up to 1280 px, about half the bitrate"
                : "High quality preserved · same size, about 70% of the bitrate";
    }
}
