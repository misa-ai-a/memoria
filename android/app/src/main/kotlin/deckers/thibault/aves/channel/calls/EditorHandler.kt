package deckers.thibault.aves.channel.calls

import android.content.ContentValues
import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.media.ExifInterface
import android.graphics.BitmapFactory
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Debug
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.net.toUri
import kotlinx.coroutines.withContext
import com.bumptech.glide.Glide
import com.bumptech.glide.request.FutureTarget
import deckers.thibault.aves.glide.AvesAppGlideModule
import deckers.thibault.aves.model.ContentAddress
import deckers.thibault.aves.utils.MimeTypes
import deckers.thibault.aves.utils.image.BitmapUtils
import deckers.thibault.aves.channel.calls.Coresult.Companion.safeSuspend
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import io.flutter.plugin.common.MethodChannel.MethodCallHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

/**
 * Compression for the in-app editor.
 *
 * Decodes the source image, caps the long edge at [MAX_EDGE] to keep memory sane
 * on 4 GB phones, then searches the JPEG quality that fits the requested size.
 * The result is written to the gallery through MediaStore and its URI returned,
 * so the editor never leaves a file the gallery cannot see.
 */
class EditorHandler(
    private val context: Context,
    private val onProgress: (Double) -> Unit = {},
) : MethodCallHandler {
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onMethodCall(call: MethodCall, result: MethodChannel.Result) {
        when (call.method) {
            "compress" -> ioScope.launch { safeSuspend(call, result, ::compress) }
            "upscale" -> ioScope.launch { safeSuspend(call, result, ::upscale) }
            "trim" -> ioScope.launch { safeSuspend(call, result, ::trimVideo) }
            "capacity" -> result.success(capacity())
            else -> result.notImplemented()
        }
    }

    /**
     * Upscales the source with a downloaded ONNX model and saves a lossless PNG
     * next to the original. The model runs tile by tile (see [Upscaler]), and the
     * source is capped at [Upscaler.MAX_INPUT_EDGE] so a 4 GB phone can hold the result.
     */
    private suspend fun upscale(call: MethodCall, result: MethodChannel.Result) {
        val uriString = call.argument<String>("uri")
        if (uriString == null) {
            result.error("upscale-args", "missing uri", null)
            return
        }
        val modelPath = call.argument<String>("modelPath")
        if (modelPath == null) {
            result.error("upscale-args", "missing modelPath", null)
            return
        }
        val modelFile = File(modelPath)
        if (!modelFile.isFile) {
            result.error("upscale-model", "model not found at $modelPath", null)
            return
        }
        val baseName = call.argument<String>("name") ?: "image"
        val scale = call.argument<Number>("targetScale")?.toInt() ?: Upscaler.NATIVE_SCALE
        val maxOutputPixels = call.argument<Number>("maxOutputPixels")?.toLong() ?: DEFAULT_MAX_OUTPUT_PIXELS

        // The source is decoded no larger than the output budget allows at this
        // factor, so a huge photo is sampled to what will fit instead of being
        // decoded at full size and then failing.
        val sourceCapPixels = maxOutputPixels / (scale.toLong() * scale)
        val bitmap = try {
            decodeCappedToPixels(uriString, sourceCapPixels)
        } catch (e: Exception) {
            null
        }
        if (bitmap == null) {
            result.error("upscale-decode", "cannot decode $uriString", null)
            return
        }

        val upscaled = try {
            if (scale > Upscaler.NATIVE_SCALE) {
                // The model is a 4x one, so a larger factor is a second pass over
                // the first result rather than interpolation dressed up as detail.
                val first = Upscaler.upscale(bitmap, modelPath, Upscaler.NATIVE_SCALE, maxOutputPixels) { done, total ->
                    onProgress(done.toDouble() / total / 2)
                }
                try {
                    Upscaler.upscale(first.bitmap, modelPath, scale / Upscaler.NATIVE_SCALE, maxOutputPixels) { done, total ->
                        onProgress(0.5 + done.toDouble() / total / 2)
                    }
                } finally {
                    first.bitmap.recycle()
                }
            } else {
                Upscaler.upscale(bitmap, modelPath, scale, maxOutputPixels) { done, total ->
                    onProgress(done.toDouble() / total)
                }
            }
        } catch (e: Throwable) {
            bitmap.recycle()
            result.error("upscale-run", e.message ?: "upscaling failed", null)
            return
        }
        val sourceWidth = bitmap.width
        val sourceHeight = bitmap.height
        val sampled = sourceWidth.toLong() * sourceHeight < maxOutputPixels / (scale.toLong() * scale)
        bitmap.recycle()

        val out = ByteArrayOutputStream()
        upscaled.bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        val bytes = out.toByteArray()
        val outWidth = upscaled.bitmap.width
        val outHeight = upscaled.bitmap.height
        upscaled.bitmap.recycle()

        val targetName = "${baseName}_${scale}x_${System.currentTimeMillis()}.png"
        val saved = saveToGallery(targetName, bytes, "image/png")
        if (saved == null) {
            result.error("upscale-save", "cannot write $targetName", null)
            return
        }
        result.success(
            mapOf(
                "uri" to saved.toString(),
                "path" to galleryFile(targetName).absolutePath,
                "bytes" to bytes.size,
                "width" to outWidth,
                "height" to outHeight,
                "scale" to scale,
                "sourceWidth" to sourceWidth,
                "sourceHeight" to sourceHeight,
                "sourceSampled" to sampled,
            )
        )
    }

    /** What this device can hold for one upscale, so the UI can price each factor. */
    private fun capacity(): Map<String, Any> {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        return mapOf(
            "largeMemoryClassMb" to am.largeMemoryClass,
            "memoryClassMb" to am.memoryClass,
            "totalMemMb" to (info.totalMem / 1048576).toInt(),
            // What is free right now: the total says what the device could do on
            // an empty phone, not what is left with the gallery and its
            // thumbnails in memory beside the upscale.
            "availMemMb" to (info.availMem / 1048576).toInt(),
        )
    }

    /**
     * Decodes [uriString] with at most [maxPixels] pixels, halving until it fits.
     * The long edge is not the unit here: the budget is what the operation will
     * have to hold, so the decode is bounded by pixels rather than by a side.
     */
    private fun decodeCappedToPixels(uriString: String, maxPixels: Long): Bitmap? {
        val bytes = context.contentResolver.openInputStream(uriString.toUri())?.use { it.readBytes() } ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while ((bounds.outWidth.toLong() / sample) * (bounds.outHeight.toLong() / sample) > maxPixels) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }

    /** Carries the tags a gallery actually uses from the source to the copy. */
    private fun copyMetadata(sourceUri: String, target: File): Boolean = try {
        if (!target.isFile) {
            false
        } else {
            val input = context.contentResolver.openInputStream(sourceUri.toUri())
            if (input == null) {
                false
            } else {
                input.use {
                    val from = ExifInterface(it)
                    val to = ExifInterface(target.absolutePath)
                    for (tag in METADATA_TAGS) {
                        from.getAttribute(tag)?.let { value -> to.setAttribute(tag, value) }
                    }
                    to.saveAttributes()
                    true
                }
            }
        }
    } catch (e: Exception) {
        Log.w(CHANNEL, "could not copy metadata", e)
        false
    }

    private fun galleryFile(name: String): File {
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Memoria")
        return File(dir, name)
    }

    private fun decodeCapped(uriString: String, maxEdge: Int): Bitmap? {
        val bytes = context.contentResolver.openInputStream(uriString.toUri())?.use { it.readBytes() } ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight, maxEdge)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
        val longEdge = maxOf(decoded.width, decoded.height)
        if (longEdge <= maxEdge) {
            return decoded
        }
        val ratio = maxEdge.toFloat() / longEdge
        val scaled = Bitmap.createScaledBitmap(
            decoded,
            (decoded.width * ratio).toInt().coerceAtLeast(1),
            (decoded.height * ratio).toInt().coerceAtLeast(1),
            true,
        )
        if (scaled !== decoded) {
            decoded.recycle()
        }
        return scaled
    }

    private suspend fun compress(call: MethodCall, result: MethodChannel.Result) {
        val uriString = call.argument<String>("uri")
        if (uriString == null) {
            result.error("compress-args", "missing uri", null)
            return
        }
        val maxBytes = call.argument<Number>("maxBytes")?.toLong() ?: DEFAULT_MAX_BYTES
        val baseName = call.argument<String>("name") ?: "image"

        val mimeType = call.argument<String>("mimeType") ?: MimeTypes.JPEG
        val rotationDegrees = call.argument<Number>("rotationDegrees")?.toInt() ?: 0
        val isFlipped = call.argument<Boolean>("isFlipped") ?: false

        // Decode the way Aves' own export does (ImageProvider.convertSingle): the
        // source goes through Glide's full-image pipeline, which handles HEIF,
        // tiled and multi-page sources that a raw BitmapFactory decode cannot,
        // and the EXIF orientation is applied explicitly afterwards. A raw decode
        // of a phone photo can come back rotated, and then the copy is saved
        // sideways.
        val contentAddress = ContentAddress(
            mimeType = mimeType,
            uri = uriString.toUri(),
            path = null,
            pageId = null,
        )
        var target: FutureTarget<Bitmap>? = null
        try {
            target = Glide.with(context.applicationContext)
                .asBitmap()
                .apply(AvesAppGlideModule.uncachedFullImageOptions)
                .load(AvesAppGlideModule.getModel(context, contentAddress))
                .submit()
            var bitmap = withContext(Dispatchers.IO) { target.get() }
                ?: run {
                    result.error("compress-decode", "cannot decode $uriString", null)
                    return
                }
            // The Glide target is NOT cleared here. Clearing it hands the bitmap
            // back to Glide's pool while this function still needs it, and the
            // compressor then receives a recycled bitmap: "Can't compress a
            // recycled bitmap". The single clear is in the finally below, after
            // the copy has been written.
            bitmap = BitmapUtils.applyExifOrientation(context, bitmap, rotationDegrees, isFlipped) ?: bitmap
            bitmap = scaleDown(bitmap)

            // Search quality first, then halve the edges and search again, until
            // the target is met or the photo is down to [MIN_EDGE] px. A single
            // halving could not reach the small sizes the size picker offers.
            var quality = 90
            var encoded = encodeJpeg(bitmap, quality)
            while (encoded.size > maxBytes && quality > MIN_QUALITY) {
                quality -= 5
                encoded = encodeJpeg(bitmap, quality)
            }
            while (encoded.size > maxBytes && maxOf(bitmap.width, bitmap.height) > MIN_EDGE) {
                val smaller = Bitmap.createScaledBitmap(bitmap, (bitmap.width / 2).coerceAtLeast(1), (bitmap.height / 2).coerceAtLeast(1), true)
                if (smaller === bitmap) break
                runCatching { bitmap.recycle() }
                bitmap = smaller
                quality = 80
                encoded = encodeJpeg(bitmap, quality)
                while (encoded.size > maxBytes && quality > MIN_QUALITY) {
                    quality -= 5
                    encoded = encodeJpeg(bitmap, quality)
                }
            }
            val outWidth = bitmap.width
            val outHeight = bitmap.height
            // The panel promises a copy at or under the target it named, so a
            // copy that misses it is not written at all: a file that silently
            // lands over its own stated size is worse than a clear refusal.
            if (encoded.size > maxBytes) {
                runCatching { bitmap.recycle() }
                result.error(
                    "compress-target",
                    "cannot reach ${maxBytes / 1000} KB without wrecking the picture; the smallest this encoder gets to is ${encoded.size / 1000} KB",
                    null
                )
                return
            }
            runCatching { bitmap.recycle() }

            val targetName = "${baseName}_compressed_${System.currentTimeMillis()}.jpg"
            val saved = saveToGallery(targetName, encoded)
            if (saved == null) {
                result.error("compress-save", "cannot write $targetName", null)
                return
            }
            // The copy is re-encoded, so the date, the place and the camera do
            // not survive on their own. They are what makes a photo findable in
            // a gallery, so they are carried over explicitly.
            val metadataCopied = copyMetadata(uriString, galleryFile(targetName))
            result.success(
                mapOf(
                    "uri" to saved.toString(),
                    "path" to galleryFile(targetName).absolutePath,
                    "bytes" to encoded.size,
                    "width" to outWidth,
                    "height" to outHeight,
                    "quality" to quality,
                    "targetBytes" to maxBytes,
                    "metadataCopied" to metadataCopied,
                )
            )
        } finally {
            // Clearing the Glide target must happen after the bitmap is written,
            // and only if there is one.
            target?.let { runCatching { Glide.with(context.applicationContext).clear(it) } }
        }
    }

    private fun encodeJpeg(bitmap: Bitmap, quality: Int): ByteArray {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
        return out.toByteArray()
    }

    private fun sampleSizeFor(width: Int, height: Int, maxEdge: Int = MAX_EDGE): Int {
        var sample = 1
        var longEdge = maxOf(width, height)
        while (longEdge / sample > maxEdge) {
            sample *= 2
            longEdge /= 2
        }
        return sample
    }

    private fun scaleDown(bitmap: Bitmap): Bitmap {
        val longEdge = maxOf(bitmap.width, bitmap.height)
        if (longEdge <= MAX_EDGE) {
            return bitmap
        }
        val ratio = MAX_EDGE.toFloat() / longEdge
        // The source is left alone: it may be the bitmap Glide handed over, and
        // recycling it here is what made a later compress fail on a recycled
        // bitmap.
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * ratio).toInt().coerceAtLeast(1),
            (bitmap.height * ratio).toInt().coerceAtLeast(1),
            true,
        )
    }

    /**
     * Trims a video between two timestamps and saves the result to the gallery.
     *
     * Streams are copied, not re-encoded: the trim is lossless and finishes in
     * seconds on a 4 GB phone. Samples are written with their presentation time
     * shifted to zero so the output starts where the user asked.
     */
    private suspend fun trimVideo(call: MethodCall, result: MethodChannel.Result) {
        val uriString = call.argument<String>("uri")
        if (uriString == null) {
            result.error("trim-args", "missing uri", null)
            return
        }
        val startMs = call.argument<Number>("startMs")?.toLong()
        val endMs = call.argument<Number>("endMs")?.toLong()
        if (startMs == null || endMs == null || endMs <= startMs) {
            result.error("trim-args", "invalid range", null)
            return
        }
        val name = call.argument<String>("name") ?: "trimmed"

        val uri = uriString.toUri()
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var temp: File? = null
        try {
            extractor.setDataSource(context, uri, null)
            val trackCount = extractor.trackCount
            if (trackCount == 0) {
                result.error("trim-source", "no tracks", null)
                return
            }

            val tempFile = File.createTempFile("trim-", ".mp4", context.cacheDir)
            temp = tempFile
            val localMuxer = MediaMuxer(tempFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = localMuxer

            // Add every track once, then remember the muxer index for each extractor index.
            val trackIndex = HashMap<Int, Int>()
            val formats = HashMap<Int, MediaFormat>()
            for (i in 0 until trackCount) {
                val format = extractor.getTrackFormat(i)
                formats[i] = format
                trackIndex[i] = localMuxer.addTrack(format)
            }
            localMuxer.start()

            // A fresh MediaExtractor has no track selected, so readSampleData
            // returns nothing until every track we mux is selected.
            for (i in 0 until trackCount) {
                extractor.selectTrack(i)
            }
            extractor.seekTo(startMs * 1000, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            if (extractor.sampleTime < 0) {
                extractor.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            }

            val maxBuffer = formats.values.maxOf { format ->
                if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) else 1 shl 20
            }
            val buffer = java.nio.ByteBuffer.allocateDirect(maxBuffer.coerceAtLeast(1 shl 20))
            val info = MediaCodec.BufferInfo()
            var written = 0
            var baseTimeUs = -1L
            val perTrack = HashMap<Int, Int>()

            while (true) {
                val sampleTimeUs = extractor.sampleTime
                if (sampleTimeUs < 0 || sampleTimeUs > endMs * 1000) break
                val track = extractor.sampleTrackIndex
                val size = extractor.readSampleData(buffer, 0)
                if (size > 0 && track >= 0 && trackIndex.containsKey(track)) {
                    // The seek lands on the sync frame at or before startMs, so
                    // rebasing on startMs can go negative and the muxer refuses
                    // it. Rebase on the first sample we actually read.
                    if (baseTimeUs < 0) {
                        baseTimeUs = sampleTimeUs
                    }
                    info.offset = 0
                    info.size = size
                    info.presentationTimeUs = sampleTimeUs - baseTimeUs
                    info.flags = extractor.sampleFlags
                    localMuxer.writeSampleData(trackIndex[track]!!, buffer, info)
                    written++
                    perTrack[track] = (perTrack[track] ?: 0) + 1
                }
                if (!extractor.advance()) break
            }

            if (written == 0) {
                result.error("trim-empty", "no samples between ${startMs}ms and ${endMs}ms (tracks=$trackCount, first=${extractor.sampleTime}, size=${extractor.readSampleData(java.nio.ByteBuffer.allocateDirect(1 shl 16), 0)})", null)
                return
            }
            try {
                localMuxer.stop()
            } catch (e: Exception) {
                result.error("trim-muxer", "stop failed after $written samples on $trackCount track(s) $perTrack: ${e.message}", null)
                return
            }
            localMuxer.release()
            muxer = null

            val saved = saveVideoToGallery("${name}_trim.mp4", tempFile)
            if (saved == null) {
                result.error("trim-save", "could not save", null)
                return
            }
            result.success(
                mapOf(
                    "uri" to saved.toString(),
                    "bytes" to tempFile.length(),
                    "startMs" to if (baseTimeUs >= 0) baseTimeUs / 1000 else startMs,
                    "endMs" to endMs,
                )
            )
        } catch (e: Exception) {
            result.error("trim-failed", e.message ?: e.toString(), null)
        } finally {
            try { extractor.release() } catch (_: Exception) {}
            try { muxer?.release() } catch (_: Exception) {}
            temp?.delete()
        }
    }

    /** Copies a finished video into the gallery, so it shows up in Aves at once. */
    private fun saveVideoToGallery(name: String, source: File): Uri? {
        val relativePath = "${Environment.DIRECTORY_PICTURES}/Memoria"
        val mimeType = "video/mp4"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val uri = context.contentResolver.insert(collection, values) ?: return null
            context.contentResolver.openOutputStream(uri)?.use { out ->
                source.inputStream().use { it.copyTo(out) }
            }
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            context.contentResolver.update(uri, values, null, null)
            return uri
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Memoria")
            if (!dir.exists() && !dir.mkdirs()) return null
            val file = File(dir, name)
            source.inputStream().use { input -> FileOutputStream(file).use { input.copyTo(it) } }
            android.media.MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf(mimeType), null)
            return Uri.fromFile(file)
        }
    }

    private fun saveToGallery(name: String, bytes: ByteArray, mimeType: String = "image/jpeg"): Uri? {
        val relativePath = "${Environment.DIRECTORY_PICTURES}/Memoria"
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val uri = context.contentResolver.insert(collection, values) ?: return null
            context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            context.contentResolver.update(uri, values, null, null)
            uri
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Memoria")
            if (!dir.exists() && !dir.mkdirs()) {
                return null
            }
            val file = File(dir, name)
            FileOutputStream(file).use { it.write(bytes) }
            android.media.MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf(mimeType), null)
            Uri.fromFile(file)
        }
    }

    companion object {
        const val CHANNEL = "deckers.thibault.aves/editor"

        /** Long edge cap: keeps a 50 MP photo inside a 4 GB phone's memory. */
        private const val MAX_EDGE = 4096

        /** Default target when the user does not choose a size: 1.5 MB. */
        private const val DEFAULT_MAX_BYTES = 1_500_000L

        // Below these the result is no longer a photo worth sending: quality 25
        // and a 320 px long edge is where a JPEG stops being recognisable.
        private const val MIN_QUALITY = 25
        private const val MIN_EDGE = 320

        private const val PROBE_TAG = "UpscaleProbe"

        /** The probe deliberately runs past the shipping budget: it is measuring where the phone gives up. */
        private const val PROBE_MAX_OUTPUT_PIXELS = 200_000_000L

        private val METADATA_TAGS = arrayOf(
            ExifInterface.TAG_DATETIME_ORIGINAL,
            ExifInterface.TAG_DATETIME,
            ExifInterface.TAG_MAKE,
            ExifInterface.TAG_MODEL,
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.TAG_GPS_LATITUDE,
            ExifInterface.TAG_GPS_LATITUDE_REF,
            ExifInterface.TAG_GPS_LONGITUDE,
            ExifInterface.TAG_GPS_LONGITUDE_REF,
            ExifInterface.TAG_GPS_ALTITUDE,
            ExifInterface.TAG_GPS_ALTITUDE_REF,
        )

        /** Fallback budget when the caller sends none: about 24 MP of output. */
        private const val DEFAULT_MAX_OUTPUT_PIXELS = 24_000_000L

        /**
         * CI-only measurement, not reachable from the UI: upscales synthetic
         * images of growing size with the real model and logs peak memory for
         * each, so the scale ceiling comes from a run instead of from arithmetic
         * that forgot the model's own allocations.
         */
        fun runProbe(context: Context, modelPath: String, edges: List<Int>, scale: Int) {
            Thread {
                val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
                val deviceInfo = ActivityManager.MemoryInfo()
                am.getMemoryInfo(deviceInfo)
                Log.i(
                    PROBE_TAG,
                    "device totalMemMB=${deviceInfo.totalMem / 1048576} memoryClassMB=${am.memoryClass} largeMemoryClassMB=${am.largeMemoryClass} model=${File(modelPath).length() / 1024}KB",
                )
                for (edge in edges) {
                    val px = IntArray(edge * edge)
                    for (y in 0 until edge) {
                        for (x in 0 until edge) {
                            px[y * edge + x] = (0xFF shl 24) or ((x * 255 / edge) shl 16) or ((y * 255 / edge) shl 8) or 0x40
                        }
                    }
                    val src = Bitmap.createBitmap(edge, edge, Bitmap.Config.ARGB_8888)
                    src.setPixels(px, 0, edge, 0, 0, edge, edge)
                    px.fill(0)
                    val rt = Runtime.getRuntime()
                    var peakNative = Debug.getNativeHeapAllocatedSize()
                    var peakJava = rt.totalMemory() - rt.freeMemory()
                    val started = System.currentTimeMillis()
                    try {
                        val result = Upscaler.upscale(src, modelPath, scale, PROBE_MAX_OUTPUT_PIXELS) { _, _ ->
                            peakNative = maxOf(peakNative, Debug.getNativeHeapAllocatedSize())
                            peakJava = maxOf(peakJava, rt.totalMemory() - rt.freeMemory())
                        }
                        val ms = System.currentTimeMillis() - started
                        val outPx = result.bitmap.width.toLong() * result.bitmap.height
                        Log.i(
                            PROBE_TAG,
                            "edge=$edge scale=$scale out=${result.bitmap.width}x${result.bitmap.height} outPx=$outPx ms=$ms peakNativeMB=${peakNative / 1048576} peakJavaMB=${peakJava / 1048576} ${procMemory()} result=ok",
                        )
                        result.bitmap.recycle()
                    } catch (t: Throwable) {
                        val ms = System.currentTimeMillis() - started
                        Log.i(
                            PROBE_TAG,
                            "edge=$edge scale=$scale ms=$ms peakNativeMB=${peakNative / 1048576} peakJavaMB=${peakJava / 1048576} ${procMemory()} result=failed ${t.javaClass.simpleName} ${t.message}",
                        )
                    }
                    src.recycle()
                    System.gc()
                }
                Log.i(PROBE_TAG, "probe done")
            }.start()
        }

        /** Peak resident set of this process, which is what the system actually kills on. */
        private fun procMemory(): String = try {
            val lines = File("/proc/self/status").readLines()
            val rss = lines.firstOrNull { it.startsWith("VmRSS:") }?.split(Regex("\\s+"))?.getOrNull(1) ?: "?"
            val peak = lines.firstOrNull { it.startsWith("VmHWM:") }?.split(Regex("\\s+"))?.getOrNull(1) ?: "?"
            "rssKB=$rss peakRssKB=$peak"
        } catch (e: Exception) {
            "rssKB=?"
        }
    }
}
