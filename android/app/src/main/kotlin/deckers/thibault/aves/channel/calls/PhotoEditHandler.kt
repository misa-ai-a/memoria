/*
 * Part of the Aves-based gallery fork.
 *
 * The photo editor's engine: one call takes the original and the edits the
 * user has made, and writes one JPEG copy to Pictures/Aves. Everything happens
 * on a bounded bitmap so a 4 GB phone never has to hold a full 48 MP frame.
 *
 * Order matters and is fixed: decode -> crop -> rotate/flip -> colour ->
 * blur -> overlay (drawings and text) -> save.
 */

package deckers.thibault.aves.channel.calls

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.net.toUri
import deckers.thibault.aves.channel.calls.Coresult.Companion.safeSuspend
import io.flutter.plugin.common.BinaryMessenger
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream

class PhotoEditHandler(private val context: Context, messenger: BinaryMessenger) : MethodChannel.MethodCallHandler {
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        MethodChannel(messenger, CHANNEL).setMethodCallHandler(this)
    }

    override fun onMethodCall(call: MethodCall, result: MethodChannel.Result) {
        when (call.method) {
            "apply" -> ioScope.launch { safeSuspend(call, result, ::apply) }
            "writeOverlay" -> {
                try {
                    val bytes = call.argument<ByteArray>("png")
                    if (bytes == null || bytes.isEmpty()) {
                        result.error("overlay-args", "missing png", null)
                        return
                    }
                    val file = java.io.File(context.cacheDir, "overlay-${System.currentTimeMillis()}.png")
                    file.writeBytes(bytes)
                    result.success(file.absolutePath)
                } catch (e: Exception) {
                    result.error("overlay-failed", "overlay-failed-${e.javaClass.simpleName}", null)
                }
            }
            else -> result.notImplemented()
        }
    }

    /** Longest side of the working bitmap. 4000 keeps a 12 MP frame inside
     *  about 48 MB, which is what a 4 GB phone can afford next to the app. */
    private val maxDimension = 4000

    private suspend fun apply(call: MethodCall, result: MethodChannel.Result) {
        val uriString = call.argument<String>("uri")
        if (uriString.isNullOrBlank()) {
            result.error("edit-args", "missing uri", null)
            return
        }
        val name = call.argument<String>("name") ?: "edited"
        val rotate = call.argument<Int>("rotate") ?: 0
        val flipH = call.argument<Boolean>("flipH") ?: false
        val flipV = call.argument<Boolean>("flipV") ?: false
        val cropLeft = call.argument<Double>("cropLeft") ?: 0.0
        val cropTop = call.argument<Double>("cropTop") ?: 0.0
        val cropRight = call.argument<Double>("cropRight") ?: 1.0
        val cropBottom = call.argument<Double>("cropBottom") ?: 1.0
        val brightness = call.argument<Double>("brightness") ?: 0.0
        val contrast = call.argument<Double>("contrast") ?: 0.0
        val saturation = call.argument<Double>("saturation") ?: 0.0
        val warmth = call.argument<Double>("warmth") ?: 0.0
        val blurRadius = call.argument<Int>("blur") ?: 0
        val overlayPath = call.argument<String>("overlayPath")

        var bitmap: Bitmap? = null
        try {
            val uri = uriString.toUri()
            bitmap = decodeBounded(uri) ?: run {
                result.error("edit-decode", "could not read the photo", null)
                return
            }

            bitmap = crop(bitmap, cropLeft, cropTop, cropRight, cropBottom)
            bitmap = rotateAndFlip(bitmap, rotate, flipH, flipV)
            bitmap = colour(bitmap, brightness, contrast, saturation, warmth)
            if (blurRadius > 0) {
                bitmap = stackBlur(bitmap, blurRadius)
            }
            if (!overlayPath.isNullOrBlank()) {
                bitmap = compositeOverlay(bitmap, overlayPath)
            }

            val saved = save(bitmap, name)
            if (saved == null) {
                result.error("edit-save", "could not save the copy", null)
                return
            }
            result.success(
                mapOf(
                    "uri" to saved.toString(),
                    "bytes" to bitmap.byteCount.toLong(),
                    "width" to bitmap.width,
                    "height" to bitmap.height,
                )
            )
        } catch (e: OutOfMemoryError) {
            result.error("edit-memory", "the photo is too large for this phone", null)
        } catch (e: Exception) {
            Log.w(LOG_TAG, "apply failed: ${e.javaClass.simpleName}")
            result.error("edit-failed", "edit-failed-${e.javaClass.simpleName}", null)
        } finally {
            bitmap?.recycle()
        }
    }

    private fun decodeBounded(uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        var longest = maxOf(bounds.outWidth, bounds.outHeight)
        while (longest / sample > maxDimension) {
            sample *= 2
            longest /= 2
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }

    private fun crop(source: Bitmap, left: Double, top: Double, right: Double, bottom: Double): Bitmap {
        val l = (left.coerceIn(0.0, 1.0) * source.width).toInt()
        val t = (top.coerceIn(0.0, 1.0) * source.height).toInt()
        val r = (right.coerceIn(0.0, 1.0) * source.width).toInt()
        val b = (bottom.coerceIn(0.0, 1.0) * source.height).toInt()
        val w = (r - l).coerceAtLeast(1)
        val h = (b - t).coerceAtLeast(1)
        if (l == 0 && t == 0 && w == source.width && h == source.height) {
            return source
        }
        val out = Bitmap.createBitmap(source, l.coerceAtMost(source.width - 1), t.coerceAtMost(source.height - 1), w.coerceAtMost(source.width - l), h.coerceAtMost(source.height - t))
        if (out !== source) {
            source.recycle()
        }
        return out
    }

    private fun rotateAndFlip(source: Bitmap, rotate: Int, flipH: Boolean, flipV: Boolean): Bitmap {
        val degrees = ((rotate % 360) + 360) % 360
        if (degrees == 0 && !flipH && !flipV) {
            return source
        }
        val matrix = Matrix()
        matrix.postRotate(degrees.toFloat())
        matrix.postScale(if (flipH) -1f else 1f, if (flipV) -1f else 1f)
        val out = Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
        if (out !== source) {
            source.recycle()
        }
        return out
    }

    /**
     * brightness, contrast, saturation and warmth arrive as -1..1 offsets so
     * the sliders read the same way for every control.
     */
    private fun colour(source: Bitmap, brightness: Double, contrast: Double, saturation: Double, warmth: Double): Bitmap {
        if (brightness == 0.0 && contrast == 0.0 && saturation == 0.0 && warmth == 0.0) {
            return source
        }
        val matrix = ColorMatrix()
        // saturation
        val s = (1.0 + saturation).coerceIn(0.0, 3.0).toFloat()
        matrix.setSaturation(s)
        // contrast around mid grey
        val c = (1.0 + contrast).coerceIn(0.0, 3.0).toFloat()
        val t = ((1.0 - c) * 127.5).toFloat()
        val contrastMatrix = ColorMatrix(
            floatArrayOf(
                c, 0f, 0f, 0f, t,
                0f, c, 0f, 0f, t,
                0f, 0f, c, 0f, t,
                0f, 0f, 0f, 1f, 0f,
            )
        )
        matrix.postConcat(contrastMatrix)
        // brightness
        val b = (brightness * 100.0).toFloat()
        if (b != 0f) {
            matrix.postConcat(
                ColorMatrix(
                    floatArrayOf(
                        1f, 0f, 0f, 0f, b,
                        0f, 1f, 0f, 0f, b,
                        0f, 0f, 1f, 0f, b,
                        0f, 0f, 0f, 1f, 0f,
                    )
                )
            )
        }
        // warmth: push red up and blue down, or the reverse
        val w = (warmth * 40.0).toFloat()
        if (w != 0f) {
            matrix.postConcat(
                ColorMatrix(
                    floatArrayOf(
                        1f, 0f, 0f, 0f, w,
                        0f, 1f, 0f, 0f, 0f,
                        0f, 0f, 1f, 0f, -w,
                        0f, 0f, 0f, 1f, 0f,
                    )
                )
            )
        }
        val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(matrix)
        }
        canvas.drawBitmap(source, 0f, 0f, paint)
        source.recycle()
        return out
    }

    /**
     * A stack blur on a downscaled copy, scaled back up. On a phone that costs
     * a fraction of a full-resolution gaussian and reads the same at the sizes
     * this editor exports.
     */
    private fun stackBlur(source: Bitmap, radius: Int): Bitmap {
        val factor = (radius / 6).coerceIn(2, 16)
        val small = Bitmap.createScaledBitmap(
            source,
            (source.width / factor).coerceAtLeast(1),
            (source.height / factor).coerceAtLeast(1),
            true,
        )
        val blurred = boxBlur(small, radius.coerceIn(1, 25))
        val out = Bitmap.createScaledBitmap(blurred, source.width, source.height, true)
        if (small !== source) small.recycle()
        if (blurred !== small) blurred.recycle()
        source.recycle()
        return out
    }

    private fun boxBlur(source: Bitmap, radius: Int): Bitmap {
        val width = source.width
        val height = source.height
        val pixels = IntArray(width * height)
        source.getPixels(pixels, 0, width, 0, 0, width, height)
        val out = IntArray(width * height)
        val r = radius.coerceAtLeast(1)
        // horizontal
        for (y in 0 until height) {
            val row = y * width
            var sumR = 0
            var sumG = 0
            var sumB = 0
            var count = 0
            for (x in -r..r) {
                val cx = x.coerceIn(0, width - 1)
                val p = pixels[row + cx]
                sumR += (p shr 16) and 0xFF
                sumG += (p shr 8) and 0xFF
                sumB += p and 0xFF
                count++
            }
            for (x in 0 until width) {
                out[row + x] = (0xFF shl 24) or ((sumR / count) shl 16) or ((sumG / count) shl 8) or (sumB / count)
                val addX = (x + r + 1).coerceIn(0, width - 1)
                val subX = (x - r).coerceIn(0, width - 1)
                val add = pixels[row + addX]
                val sub = pixels[row + subX]
                sumR += ((add shr 16) and 0xFF) - ((sub shr 16) and 0xFF)
                sumG += ((add shr 8) and 0xFF) - ((sub shr 8) and 0xFF)
                sumB += (add and 0xFF) - (sub and 0xFF)
            }
        }
        // vertical
        val tmp = IntArray(width * height)
        for (x in 0 until width) {
            var sumR = 0
            var sumG = 0
            var sumB = 0
            var count = 0
            for (y in -r..r) {
                val cy = y.coerceIn(0, height - 1)
                val p = out[cy * width + x]
                sumR += (p shr 16) and 0xFF
                sumG += (p shr 8) and 0xFF
                sumB += p and 0xFF
                count++
            }
            for (y in 0 until height) {
                tmp[y * width + x] = (0xFF shl 24) or ((sumR / count) shl 16) or ((sumG / count) shl 8) or (sumB / count)
                val addY = (y + r + 1).coerceIn(0, height - 1)
                val subY = (y - r).coerceIn(0, height - 1)
                val add = out[addY * width + x]
                val sub = out[subY * width + x]
                sumR += ((add shr 16) and 0xFF) - ((sub shr 16) and 0xFF)
                sumG += ((add shr 8) and 0xFF) - ((sub shr 8) and 0xFF)
                sumB += (add and 0xFF) - (sub and 0xFF)
            }
        }
        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        result.setPixels(tmp, 0, width, 0, 0, width, height)
        return result
    }

    /** Drawings and text arrive as a transparent PNG the size of the photo. */
    private fun compositeOverlay(source: Bitmap, overlayPath: String): Bitmap {
        val overlay = BitmapFactory.decodeFile(overlayPath) ?: return source
        val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawBitmap(source, 0f, 0f, null)
        canvas.drawBitmap(overlay, null, android.graphics.Rect(0, 0, source.width, source.height), Paint(Paint.FILTER_BITMAP_FLAG))
        overlay.recycle()
        source.recycle()
        return out
    }

    private fun save(bitmap: Bitmap, name: String): Uri? {
        // Each copy gets its own name. Two saves from the same photo used to
        // write the same file, so the second one silently replaced the first.
        val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date())
        val fileName = "${name}_edit_${stamp}.jpg"
        val relativePath = "${Environment.DIRECTORY_PICTURES}/Aves"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val uri = context.contentResolver.insert(collection, values) ?: return null
            context.contentResolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
            }
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            context.contentResolver.update(uri, values, null, null)
            return uri
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Aves")
            if (!dir.exists() && !dir.mkdirs()) return null
            val file = File(dir, fileName)
            FileOutputStream(file).use { out -> bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out) }
            android.media.MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf("image/jpeg"), null)
            return Uri.fromFile(file)
        }
    }

    companion object {
        private const val CHANNEL = "deckers.thibault.aves/photoedit"
        private const val LOG_TAG = "AvesPhotoEdit"
    }
}
