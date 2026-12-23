package deckers.thibault.aves.channel.calls

import android.app.WallpaperManager
import android.app.WallpaperManager.FLAG_LOCK
import android.app.WallpaperManager.FLAG_SYSTEM
import android.content.Context
import deckers.thibault.aves.channel.calls.Coresult.Companion.safe
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import io.flutter.plugin.common.MethodChannel.MethodCallHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class WallpaperHandler(private val context: Context) : MethodCallHandler {
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onMethodCall(call: MethodCall, result: MethodChannel.Result) {
        when (call.method) {
            "setWallpaper" -> ioScope.launch { safe(call, result, ::setWallpaper) }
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
        if (!manager.isWallpaperSupported) {
            result.error("setWallpaper-notsupported", "failed because setting wallpaper is not supported", null)
            return
        }

        if (!manager.isSetWallpaperAllowed) {
            result.error("setWallpaper-notallowed", "failed because setting wallpaper is not allowed", null)
            return
        }

        // Ask the system for every screen that was chosen, in one call, then
        // believe the call rather than the id read-back: on some OEM builds
        // (Vivo/Funtouch among them) getWallpaperId(FLAG_LOCK) answers -1 or 0
        // even after the lock screen has taken the picture, and turning that
        // into "this phone did not take a lock screen wallpaper" tells the owner
        // his phone cannot do something it can.
        var acceptedHome = false
        var acceptedLock = false
        try {
            bytes.inputStream().use { input ->
                val flags = (if (home) FLAG_SYSTEM else 0) or (if (lock) FLAG_LOCK else 0)
                manager.setStream(input, null, true, flags)
            }
            acceptedHome = home
            acceptedLock = lock
        } catch (e: Exception) {
            // A combined home+lock call is refused by some OEM builds. Set one
            // screen at a time before calling anything a failure.
            if (home) {
                try {
                    bytes.inputStream().use { manager.setStream(it, null, true, FLAG_SYSTEM) }
                    acceptedHome = true
                } catch (ignored: Exception) {
                }
            }
            if (lock) {
                try {
                    bytes.inputStream().use { manager.setStream(it, null, true, FLAG_LOCK) }
                    acceptedLock = true
                } catch (e2: Exception) {
                    result.error("setWallpaper-lock", e2.message, null)
                    return
                }
            }
            if (!acceptedHome && !acceptedLock) {
                result.error("setWallpaper", e.message, null)
                return
            }
        }
        // The ids are kept for the log and the capture walk, not for the claim.
        val homeId = try {
            if (home) manager.getWallpaperId(FLAG_SYSTEM) else -1
        } catch (e: Exception) {
            -1
        }
        val lockId = try {
            if (lock) manager.getWallpaperId(FLAG_LOCK) else -1
        } catch (e: Exception) {
            -1
        }
        result.success(mapOf(
            "home" to homeId,
            "lock" to lockId,
            "acceptedHome" to if (acceptedHome) 1 else 0,
            "acceptedLock" to if (acceptedLock) 1 else 0,
        ))
    }

    companion object {
        const val CHANNEL = "deckers.thibault/aves/wallpaper"
    }
}