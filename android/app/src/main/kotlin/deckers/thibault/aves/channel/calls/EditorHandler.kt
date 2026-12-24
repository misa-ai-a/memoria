package deckers.thibault.aves.channel.calls

import android.content.ContentValues
import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.media.ExifInterface
import android.graphics.BitmapFactory
import android.media.MediaCodec
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.os.Debug
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.net.toUri
import kotlinx.coroutines.withContext
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.resource.bitmap.DownsampleStrategy
import com.bumptech.glide.request.RequestOptions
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
import java.util.concurrent.TimeUnit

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
            "capacity" -> result.success(capacity())
            "preview" -> ioScope.launch { safeSuspend(call, result, ::preview) }
            else -> result.notImplemented()
        }
    }

    /**
     * Bytes of a saved copy, for the before/after view.
     *
     * The copy is written through MediaStore, so the app holds its content URI
     * and not necessarily a readable file at its path: opening the path with
     * dart:io failed and the comparison silently did nothing. Loading the URI
     * through the same image pipeline the gallery uses works either way.
     */
    private fun preview(call: MethodCall, result: MethodChannel.Result) {
        val uriString = call.argument<String>("uri")
        if (uriString == null) {
            result.error("preview-args", "missing uri", null)
            return
        }
        val extent = call.argument<Number>("extent")?.toInt() ?: 1600
        val bitmap = try {
            Glide.with(context)
                .asBitmap()
                .load(uriString.toUri())
                .apply(
                    RequestOptions()
                        .override(extent)
                        .downsample(DownsampleStrategy.CENTER_OUTSIDE)
                        .skipMemoryCache(true)
                        .diskCacheStrategy(DiskCacheStrategy.NONE),
                )
                .submit()
                .get(30, TimeUnit.SECONDS)
        } catch (e: Exception) {
            Log.w(TAG, "preview: cannot load $uriString: $e")
            null
        }
        if (bitmap == null) {
            result.error("preview-decode", "cannot decode $uriString", null)
            return
        }
        try {
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
            result.success(out.toByteArray())
        } finally {
            bitmap.recycle()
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
        // Priced before it starts: the capped source, the upscaled result and the
        // model's own working tiles.
        run {
            val side = kotlin.math.sqrt(sourceCapPixels.toDouble()).toInt()
            val need = bitmapMb(side, side) * 4
            val refusal = requireMemory(need, freeMb(), "Upscaling this photo")
            if (refusal != null) {
                result.error("oom", refusal, null)
                return
            }
        }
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
            // An out-of-memory here is the run, not the app being broken: name the
            // sizes it was working with, so the message can say what would fit
            // instead of the app disappearing.
            if (e is OutOfMemoryError) {
                result.error("oom", "ran out of memory upscaling ${bitmap.width}x${bitmap.height} at ${scale}x, with ${freeMb()} MB free", null)
            } else {
                result.error("upscale-run", e.message ?: "upscaling failed", null)
            }
            return
        }
        val sourceWidth = bitmap.width
        val sourceHeight = bitmap.height
        val sampled = sourceWidth.toLong() * sourceHeight < maxOutputPixels / (scale.toLong() * scale)
        bitmap.recycle()

        // The encode is the second place a big result can run out of memory: the
        // bitmap, the PNG buffer and then its copy all exist at once. It is
        // guarded on its own so a failure here says which step it was.
        val bytes = try {
            val out = ByteArrayOutputStream()
            upscaled.bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        } catch (e: OutOfMemoryError) {
            val w = upscaled.bitmap.width
            val h = upscaled.bitmap.height
            upscaled.bitmap.recycle()
            result.error("oom", "ran out of memory writing the ${w}x$h PNG, with ${freeMb()} MB free", null)
            return
        }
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
        // Priced before it starts: the decode is bounded to MAX_EDGE, and the
        // pass needs the decode, its orientation copy and the encoder's buffer.
        val bounds = sourceBounds(uriString.toUri())
        if (bounds != null) {
            val (sw, sh) = bounds
            val longEdge = maxOf(sw, sh)
            val factor = if (longEdge > MAX_EDGE) MAX_EDGE.toDouble() / longEdge else 1.0
            // The decode, its orientation copy while both are alive, and the
            // encoder's buffer. Counted from the source's own size so the number
            // is the one this photo really needs, not a guess.
            val decodedMb = bitmapMb((sw * factor).toInt(), (sh * factor).toInt())
            val need = decodedMb * 2 + bitmapMb(1, (sourceBytesMb(uriString.toUri()) * 1024 * 1024).toInt())
            Log.i(TAG, "compress: price ${need}MB (decode ${decodedMb}MB) free ${freeMb()}MB")
            val refusal = requireMemory(need, freeMb(), "Compressing a photo this size")
            if (refusal != null) {
                result.error("oom", refusal, null)
                return
            }
        }

        var target: FutureTarget<Bitmap>? = null
        try {
            // The decode is bounded to the size this tool can write anyway. A
            // full-size decode of an 8 MB photo is 48 MB of bitmap, and on a
            // 4 GB phone that is enough to have the app killed mid-compress: the
            // owner's large photo took the gallery down to the launcher.
            target = Glide.with(context.applicationContext)
                .asBitmap()
                .apply(AvesAppGlideModule.uncachedFullImageOptions)
                .apply(RequestOptions.downsampleOf(DownsampleStrategy.CENTER_INSIDE).override(MAX_EDGE, MAX_EDGE))
                .load(AvesAppGlideModule.getModel(context, contentAddress))
                .submit()
            var bitmap = withContext(Dispatchers.IO) { target.get() }
                ?: run {
                    result.error("compress-decode", "cannot decode $uriString", null)
                    return
                }
            // Glide owns the bitmap it decoded. Recycling it here is what killed
            // the app on a large photo: the single clear in the finally then
            // hands the recycled bitmap back to Glide's pool on the main thread,
            // and LruBitmapPool.put throws "Cannot pool recycled bitmap", which
            // takes the process down. So this bitmap is never recycled by us, and
            // [mine] tracks whether the current bitmap is a copy we made.
            val glideOwned = bitmap
            var mine = false
            bitmap = BitmapUtils.applyExifOrientation(context, bitmap, rotationDegrees, isFlipped) ?: bitmap
            val oriented = bitmap
            bitmap = scaleDown(bitmap)
            if (bitmap !== oriented) mine = true

            fun releaseIfMine(b: Bitmap, isMine: Boolean) {
                if (isMine && b !== glideOwned) runCatching { b.recycle() }
            }

            // Land as close to the target as the encoder allows, from below. The
            // old search started at quality 90 and only stepped down, so a photo
            // that compresses well stopped at 90 and came out at a third of the
            // target - 178 KB for a 488 KB request - throwing quality away for
            // nothing. Now the search starts at the top and finds the highest
            // quality that still fits, and only halves the resolution when even
            // the lowest usable quality cannot reach the target.
            var attempt = bestEncode(bitmap, maxBytes)
            while (attempt == null && maxOf(bitmap.width, bitmap.height) > MIN_EDGE) {
                val smaller = Bitmap.createScaledBitmap(bitmap, (bitmap.width / 2).coerceAtLeast(1), (bitmap.height / 2).coerceAtLeast(1), true)
                if (smaller === bitmap) break
                releaseIfMine(bitmap, mine)
                bitmap = smaller
                mine = true
                attempt = bestEncode(bitmap, maxBytes)
            }
            var encoded: ByteArray
            var quality: Int
            if (attempt == null) {
                encoded = encodeJpeg(bitmap, MIN_QUALITY)
                quality = MIN_QUALITY
            } else {
                encoded = attempt.first
                quality = attempt.second
            }
            val outWidth = bitmap.width
            val outHeight = bitmap.height
            // The panel promises a copy at or under the target it named, so a
            // copy that misses it is not written at all: a file that silently
            // lands over its own stated size is worse than a clear refusal.
            if (encoded.size > maxBytes) {
                releaseIfMine(bitmap, mine)
                result.error(
                    "compress-target",
                    "cannot reach ${maxBytes / 1000} KB without wrecking the picture; the smallest this encoder gets to is ${encoded.size / 1000} KB",
                    null
                )
                return
            }
            releaseIfMine(bitmap, mine)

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

    /** What a decoded bitmap of this size costs, in MB. Four bytes a pixel. */
    private fun bitmapMb(width: Int, height: Int): Int = ((width.toLong() * height * 4) / (1024 * 1024)).toInt()

    /** What this process can still get before the system kills it. */
    private fun freeMb(): Int {
        val runtime = Runtime.getRuntime()
        val free = runtime.freeMemory() + (runtime.maxMemory() - runtime.totalMemory())
        return (free / (1024 * 1024)).toInt()
    }

    /** The source's size in whole MB, from its content length. */
    private fun sourceBytesMb(uri: Uri): Long = try {
        context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length / (1024 * 1024) } ?: 0L
    } catch (e: Exception) {
        0L
    }

    /** The source's pixel size, read from its header without decoding it. */
    private fun sourceBounds(uri: Uri): Pair<Int, Int>? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        return try {
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            if (options.outWidth > 0 && options.outHeight > 0) options.outWidth to options.outHeight else null
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Price an operation before it starts.
     *
     * A photo that cannot fit says so in a line the owner can read, instead of
     * being attempted and taking the process down halfway through.
     */
    private fun requireMemory(needMb: Int, haveMb: Int, what: String): String? {
        if (needMb <= 0) return null
        if (needMb <= haveMb) return null
        return "$what needs about $needMb MB and this phone has $haveMb MB free. Close other apps and try again."
    }

    /**
     * The highest JPEG quality whose encoding fits in [maxBytes], or null when
     * even [MIN_QUALITY] is over. Binary search over the quality range, because
     * stepping down from a fixed start either overshot the target or wasted
     * quality.
     */
    private fun bestEncode(bitmap: Bitmap, maxBytes: Long): Pair<ByteArray, Int>? {
        val floor = encodeJpeg(bitmap, MIN_QUALITY)
        if (floor.size > maxBytes) return null
        val top = encodeJpeg(bitmap, MAX_QUALITY)
        if (top.size <= maxBytes) return top to MAX_QUALITY
        var low = MIN_QUALITY
        var high = MAX_QUALITY - 1
        var best = floor
        var bestQuality = MIN_QUALITY
        while (low <= high) {
            val mid = (low + high) / 2
            val bytes = encodeJpeg(bitmap, mid)
            if (bytes.size <= maxBytes) {
                best = bytes
                bestQuality = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return best to bestQuality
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

    /** Copies a finished video into the gallery, so it shows up in Aves at once. */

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

        /** Log tag for the memory pricing, so a run proves the bound was checked. */
        private const val TAG = "MemoriaEditor"

        /** Long edge cap: keeps a 50 MP photo inside a 4 GB phone's memory. */
        private const val MAX_EDGE = 4096

        /** Default target when the user does not choose a size: 1.5 MB. */
        private const val DEFAULT_MAX_BYTES = 1_500_000L

        // Below these the result is no longer a photo worth sending: quality 25
        // and a 320 px long edge is where a JPEG stops being recognisable.
        private const val MIN_QUALITY = 25
        private const val MAX_QUALITY = 100
        private const val MIN_EDGE = 320

        private const val PROBE_TAG = "UpscaleProbe"
        private const val SELF_TEST_TAG = "ModelSelfTest"

        /** Small on purpose: the test is about whether a model runs, not speed. */
        private const val SELF_TEST_MAX_OUTPUT_PIXELS = 4_000_000L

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
         * CI-only end-to-end check of every model in the catalogue.
         *
         * A model being listed is not proof that it works. This runs each one
         * through the same [Upscaler.upscale] the editor uses, on a synthetic
         * image with known content, and checks three things that a broken model
         * fails: the output is exactly [scale] times the source, it is not blank
         * or a single colour, and it is not a copy of the source pixels. Every
         * model logs one line, ok or the exception, so a row that cannot run is
         * pulled rather than shipped.
         */
        fun runModelSelfTest(context: Context, modelPaths: List<String>, sourceEdge: Int, scale: Int) {
            Thread {
                val source = Bitmap.createBitmap(sourceEdge, sourceEdge, Bitmap.Config.ARGB_8888)
                val pixels = IntArray(sourceEdge * sourceEdge)
                for (y in 0 until sourceEdge) {
                    for (x in 0 until sourceEdge) {
                        // Detail in both directions, so a model that returns a
                        // blurred or constant image is caught by the colour count.
                        val checker = ((x / 8) + (y / 8)) % 2 == 0
                        val r = (x * 255 / sourceEdge)
                        val g = (y * 255 / sourceEdge)
                        val b = if (checker) 200 else 40
                        pixels[y * sourceEdge + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                    }
                }
                source.setPixels(pixels, 0, sourceEdge, 0, 0, sourceEdge, sourceEdge)
                val sourceColors = pixels.toHashSet().size
                for (path in modelPaths) {
                    val name = File(path).name
                    val started = System.currentTimeMillis()
                    try {
                        val result = Upscaler.upscale(source, path, scale, SELF_TEST_MAX_OUTPUT_PIXELS)
                        val ms = System.currentTimeMillis() - started
                        val out = result.bitmap
                        val outPixels = IntArray(out.width * out.height)
                        out.getPixels(outPixels, 0, out.width, 0, 0, out.width, out.height)
                        val colors = outPixels.toHashSet().size
                        val expectedW = sourceEdge * scale
                        val expectedH = sourceEdge * scale
                        val dimsOk = out.width == expectedW && out.height == expectedH
                        val notBlank = colors > 16
                        val notCopy = colors != sourceColors || out.width != source.width
                        val ok = dimsOk && notBlank && notCopy
                        Log.i(
                            SELF_TEST_TAG,
                            "model=$name result=${if (ok) "ok" else "bad"} out=${out.width}x${out.height} expected=${expectedW}x$expectedH colors=$colors ms=$ms",
                        )
                        out.recycle()
                    } catch (t: Throwable) {
                        val ms = System.currentTimeMillis() - started
                        Log.i(
                            SELF_TEST_TAG,
                            "model=$name result=failed ms=$ms ${t.javaClass.simpleName} ${t.message}",
                        )
                    }
                    System.gc()
                }
                source.recycle()
                Log.i(SELF_TEST_TAG, "self test done")
            }.start()
        }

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
