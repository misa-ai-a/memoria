package deckers.thibault.aves.channel.calls

import android.app.WallpaperManager
import android.app.WallpaperManager.FLAG_LOCK
import android.app.WallpaperManager.FLAG_SYSTEM
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import deckers.thibault.aves.channel.calls.Coresult.Companion.safe
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import io.flutter.plugin.common.MethodChannel.MethodCallHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream

/**
 * Setting the wallpaper, including the lock screen, which is the part that does
 * not work the same way on every phone.
 *
 * What the platform guarantees: FLAG_LOCK is public since Android 7, but on
 * several OEM builds (Vivo/Funtouch, Xiaomi MIUI, Huawei) the framework silently
 * ignores it and the lock id never changes. So the id is the test, not the return
 * value, and when the id does not move the app hands the photo to the phone's own
 * wallpaper app instead of claiming the phone cannot do it.
 */
class WallpaperHandler(private val context: Context) : MethodCallHandler {
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onMethodCall(call: MethodCall, result: MethodChannel.Result) {
        when (call.method) {
            "setWallpaper" -> ioScope.launch { safe(call, result, ::setWallpaper) }
            "openWallpaperChooser" -> ioScope.launch { safe(call, result, ::openWallpaperChooser) }
            else -> result.notImplemented()
        }
    }

    private fun setWallpaper(call: MethodCall, result: MethodChannel.Result) {
        val bytes = call.argument<ByteArray>("bytes")
        val home = call.argument<Boolean>("home")
        val lock = call.argument<Boolean>("lock")
        if (bytes == null || home == null || lock == null) {
            result.error("setWallpaper-args", "missing arguments", null)
            return
        }

        val manager = WallpaperManager.getInstance(context)
        // Only these two say anything about the phone or its policy.
        if (!manager.isWallpaperSupported) {
            result.error("setWallpaper-notsupported", "failed because setting wallpaper is not supported", null)
            return
        }
        if (!manager.isSetWallpaperAllowed) {
            result.error("setWallpaper-notallowed", "failed because setting wallpaper is not allowed", null)
            return
        }

        val bitmap = decodeScaled(bytes)
        if (bitmap == null) {
            result.error("setWallpaper-decode", "failed to decode the picture", null)
            return
        }

        val applied = HashMap<String, Any>()

        // Home screen and lock screen are set with two separate calls. The
        // combined FLAG_SYSTEM or FLAG_LOCK call is unreliable on OEM builds.
        if (home) {
            val before = wallpaperId(manager, FLAG_SYSTEM)
            var changed = false
            try {
                manager.setBitmap(bitmap, null, true, FLAG_SYSTEM)
                Thread.sleep(300)
                changed = wallpaperId(manager, FLAG_SYSTEM) != before
            } catch (e: Exception) {
                changed = false
            }
            if (!changed) {
                try {
                    manager.setStream(ByteArrayInputStream(bytes), null, true, FLAG_SYSTEM)
                    Thread.sleep(300)
                    changed = wallpaperId(manager, FLAG_SYSTEM) != before
                } catch (ignored: Exception) {
                }
            }
            applied["home"] = wallpaperId(manager, FLAG_SYSTEM)
            applied["homeOk"] = if (changed) 1 else 0
        }

        if (lock) {
            val before = wallpaperId(manager, FLAG_LOCK)
            var changed = false
            try {
                manager.setBitmap(bitmap, null, true, FLAG_LOCK)
                Thread.sleep(1000)
                changed = wallpaperId(manager, FLAG_LOCK) != before
            } catch (e: Exception) {
                changed = false
            }
            if (!changed) {
                // One silent retry down the other code path: some builds drop the
                // bitmap call and take the stream one.
                try {
                    manager.setStream(ByteArrayInputStream(bytes), null, true, FLAG_LOCK)
                    Thread.sleep(1000)
                    changed = wallpaperId(manager, FLAG_LOCK) != before
                } catch (ignored: Exception) {
                }
            }
            applied["lock"] = wallpaperId(manager, FLAG_LOCK)
            applied["lockOk"] = if (changed) 1 else 0
        }

        bitmap.recycle()
        result.success(applied)
    }

    /**
     * The phone's own wallpaper app, with this photo, for the phones whose lock
     * screen cannot be set through the framework. The crop intent is the one the
     * platform documents for this; ACTION_ATTACH_DATA is the last resort.
     */
    private fun openWallpaperChooser(call: MethodCall, result: MethodChannel.Result) {
        val uri = call.argument<String>("uri")
        val parsed = uri?.let { Uri.parse(it) }
        val manager = WallpaperManager.getInstance(context)

        if (parsed != null) {
            try {
                val intent = manager.getCropAndSetWallpaperIntent(parsed)
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                context.startActivity(intent)
                result.success(true)
                return
            } catch (ignored: Exception) {
                // The photo is not in a place the wallpaper service can read, or
                // this build has no crop activity: try the generic hand-off.
            }
        }

        val attach = Intent(Intent.ACTION_ATTACH_DATA).apply {
            if (parsed != null) {
                setDataAndType(parsed, "image/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            putExtra("mimeType", "image/*")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            val chooser = Intent.createChooser(attach, null)
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
            result.success(true)
        } catch (e: Exception) {
            result.success(false)
        }
    }

    private fun wallpaperId(manager: WallpaperManager, which: Int): Int = try {
        manager.getWallpaperId(which)
    } catch (e: Exception) {
        -1
    }

    /**
     * A 2160x4800 picture decoded whole is a memory risk on a 4 GB phone and buys
     * nothing: the wallpaper service scales it to the screen anyway.
     */
    private fun decodeScaled(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val metrics = context.resources.displayMetrics
        val maxWidth = maxOf(metrics.widthPixels, 1)
        val maxHeight = maxOf(metrics.heightPixels, 1)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxWidth || bounds.outHeight / (sample * 2) >= maxHeight) {
            sample *= 2
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    companion object {
        const val CHANNEL = "deckers.thibault/aves/wallpaper"
    }
}
