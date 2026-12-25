package deckers.thibault.aves.channel.calls

import android.app.WallpaperManager
import android.app.WallpaperManager.FLAG_LOCK
import android.app.WallpaperManager.FLAG_SYSTEM
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import deckers.thibault.aves.channel.calls.Coresult.Companion.safe
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import io.flutter.plugin.common.MethodChannel.MethodCallHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Setting the wallpaper, including the lock screen, which is the part that does
 * not work the same way on every phone.
 *
 * Two rules, learned the hard way on the owner's Vivo V9 (Android 9):
 *
 * 1. Nothing the phone stores is a gate. That phone keeps naming a downloaded
 *    lock-screen style in `lock_screen_theme_id_2` and `lock_screen_zip_id`
 *    after the owner switched back to Light, so a check on those keys refused a
 *    call the phone would have taken, and told him to pick a style he already
 *    had. The call is made, always.
 * 2. The call's own answer is not proof either. On that phone the lock id moves
 *    on every FLAG_LOCK call while the lock screen keeps its own picture. So the
 *    picture is read back from the lock wallpaper file and compared with what
 *    was sent; when the read-back is not this photo, nothing is claimed and the
 *    photo is handed to the phone's own wallpaper app instead.
 */
class WallpaperHandler(private val context: Context) : MethodCallHandler {
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onMethodCall(call: MethodCall, result: MethodChannel.Result) {
        when (call.method) {
            "setWallpaper" -> ioScope.launch { safe(call, result, ::setWallpaper) }
            "openWallpaperChooser" -> ioScope.launch { safe(call, result, ::openWallpaperChooser) }
            "openLockStyleSettings" -> ioScope.launch { safe(call, result, ::openLockStyleSettings) }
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
        // What the phone says about its own lock screen, read only, at the moment
        // of the tap. It is reported, never used to decide anything.
        applied.putAll(vendorLockState())

        // Home screen and lock screen are set with two separate calls. The
        // combined FLAG_SYSTEM or FLAG_LOCK call is unreliable on OEM builds: on
        // the owner's Vivo it set the home screen and wiped the lock wallpaper
        // (LOCK id 144 to -1).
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
            // The lock attempt gets the picture at the size the lock screen
            // itself asks for, with an explicit crop covering all of it. A
            // downscaled bitmap with no crop hint is what some OEM wallpaper
            // services quietly refuse.
            val lockBitmap = lockSizedBitmap(bytes) ?: bitmap
            val lockCrop = Rect(0, 0, lockBitmap.width, lockBitmap.height)
            var moved = false
            try {
                manager.setBitmap(lockBitmap, lockCrop, true, FLAG_LOCK)
                Thread.sleep(1000)
                moved = wallpaperId(manager, FLAG_LOCK) != before
            } catch (ignored: Exception) {
            }
            if (!moved) {
                // Retry down the stream path with the same crop, and give the
                // wallpaper service a moment longer: on some builds the first
                // call is dropped and the second is the one that lands.
                try {
                    manager.setStream(ByteArrayInputStream(bytes), lockCrop, true, FLAG_LOCK)
                    Thread.sleep(1200)
                    moved = wallpaperId(manager, FLAG_LOCK) != before
                } catch (ignored: Exception) {
                }
            }
            if (!moved) {
                // One last try at the plain call, in case the crop rect itself
                // was the reason this build refused it.
                try {
                    manager.setBitmap(bitmap, null, true, FLAG_LOCK)
                    Thread.sleep(1500)
                    moved = wallpaperId(manager, FLAG_LOCK) != before
                } catch (ignored: Exception) {
                }
            }

            val after = wallpaperId(manager, FLAG_LOCK)
            // A phone whose lock id is already -1 before the call has no
            // framework lock wallpaper to write to: the id cannot move, and that
            // is not our call failing. Losing a lock id that existed is failure.
            val emptySlot = before == -1 && after == -1
            applied["lockBefore"] = before
            applied["lock"] = after
            applied["lockEmptySlot"] = if (emptySlot) 1 else 0
            applied["lockLost"] = if (before != -1 && after == -1) 1 else 0

            // What the phone actually holds now. The lock wallpaper file is read
            // back and compared with the picture that was sent: an id that moved
            // is not proof that the lock screen shows this photo, and on this
            // Vivo it moved while the screen kept its own picture.
            val lockFilePresent = try {
                manager.getWallpaperFile(FLAG_LOCK) != null
            } catch (e: Exception) {
                false
            }
            val match = maxOf(
                lockPictureMatch(lockBitmap),
                if (lockBitmap !== bitmap) lockPictureMatch(bitmap) else 0,
            )

            // The phone's own record names the package that set the lock
            // wallpaper, in Settings.System lockscreen_wallpaper_res as
            // "<package>,<path>". It can contradict us when another app set it.
            // Unreadable is unknown, never failure.
            val res = try {
                Settings.System.getString(context.contentResolver, "lockscreen_wallpaper_res") ?: ""
            } catch (e: Exception) {
                ""
            }
            val resPackage = res.substringBefore(',')
            val resKnown = resPackage.isNotBlank()
            val resOurs = resKnown && resPackage == context.packageName
            applied["lockFile"] = if (lockFilePresent) 1 else 0
            applied["lockPicture"] = match
            applied["lockResKnown"] = if (resKnown) 1 else 0
            applied["lockResOurs"] = if (resOurs) 1 else 0
            applied["lockResPackage"] = resPackage

            // The picture is the proof: the id moved, the lock file exists and
            // its pixels are this photo. Anything less is not called a success.
            // The phone's attribution is reported but does not veto: on this Vivo
            // it names the last app that wrote the slot and can lag behind ours.
            val verified = !emptySlot && moved && after != -1 && lockFilePresent && match >= MATCH_THRESHOLD
            applied["lockOk"] = if (verified && !forcedLockFailure()) 1 else 0
            applied.putAll(vendorLockState())

            if (lockBitmap !== bitmap) runCatching { lockBitmap.recycle() }
        }

        bitmap.recycle()
        result.success(applied)
    }

    /**
     * The picture at the size the lock screen asks for. WallpaperManager exposes
     * the desired minimum dimensions; when a build reports none, the screen size
     * is the best available answer.
     */
    private fun lockSizedBitmap(bytes: ByteArray): Bitmap? {
        val manager = WallpaperManager.getInstance(context)
        var wantWidth = 0
        var wantHeight = 0
        try {
            wantWidth = manager.desiredMinimumWidth
            wantHeight = manager.desiredMinimumHeight
        } catch (ignored: Exception) {
        }
        if (wantWidth <= 0 || wantHeight <= 0) {
            val metrics = context.resources.displayMetrics
            wantWidth = metrics.widthPixels
            wantHeight = metrics.heightPixels
        }
        return decodeToSize(bytes, wantWidth, wantHeight)
    }

    private fun decodeToSize(bytes: ByteArray, wantWidth: Int, wantHeight: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= wantWidth && bounds.outHeight / (sample * 2) >= wantHeight) {
            sample *= 2
        }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        // Scale up to the size the lock screen asks for, never beyond: the
        // wallpaper service crops rather than stretches, and a picture smaller
        // than the lock screen is what gets letterboxed or refused.
        val scale = maxOf(wantWidth.toFloat() / decoded.width, wantHeight.toFloat() / decoded.height)
        if (scale <= 1f) return decoded
        val scaled = Bitmap.createScaledBitmap(decoded, (decoded.width * scale).roundToInt(), (decoded.height * scale).roundToInt(), true)
        if (scaled !== decoded) runCatching { decoded.recycle() }
        return scaled
    }

    /**
     * How much the picture the phone holds for the lock screen looks like the one
     * that was sent, as a percentage. The lock wallpaper file is decoded small
     * and compared cell by cell with the reference decoded the same way, so a
     * scale or crop the wallpaper service applied does not read as a mismatch.
     * 0 means it could not be read at all, which is unknown, not equal.
     */
    private fun lockPictureMatch(reference: Bitmap): Int {
        val manager = WallpaperManager.getInstance(context)
        var stored: Bitmap? = null
        try {
            manager.getWallpaperFile(FLAG_LOCK)?.use { pfd ->
                stored = BitmapFactory.decodeFileDescriptor(pfd.fileDescriptor, null, BitmapFactory.Options().apply { inSampleSize = 4 })
            }
        } catch (ignored: Exception) {
        }
        val read = stored ?: return 0
        return try {
            matchPercent(signature(read), signature(reference))
        } catch (ignored: Exception) {
            0
        } finally {
            runCatching { read.recycle() }
        }
    }

    private fun signature(bitmap: Bitmap): IntArray {
        val side = 16
        val small = Bitmap.createScaledBitmap(bitmap, side, side, true)
        val pixels = IntArray(side * side)
        small.getPixels(pixels, 0, side, 0, 0, side, side)
        if (small !== bitmap) runCatching { small.recycle() }
        return pixels
    }

    private fun matchPercent(a: IntArray, b: IntArray): Int {
        if (a.isEmpty() || a.size != b.size) return 0
        var sum = 0L
        for (i in a.indices) {
            val pa = a[i]
            val pb = b[i]
            sum += abs(((pa shr 16) and 0xFF) - ((pb shr 16) and 0xFF)).toLong()
            sum += abs(((pa shr 8) and 0xFF) - ((pb shr 8) and 0xFF)).toLong()
            sum += abs((pa and 0xFF) - (pb and 0xFF)).toLong()
        }
        val mean = sum.toDouble() / (a.size * 3)
        return (100 - (mean * 100 / 255).roundToInt()).coerceIn(0, 100)
    }

    /**
     * The phone's own wallpaper app, with this photo, for the phones whose lock
     * screen cannot be set through the framework. The crop intent is the one the
     * platform documents for this; ACTION_ATTACH_DATA is the fallback.
     *
     * The photo is also written to the app's cache and shared through its file
     * provider, because the crop activity cannot read every URI an entry can
     * have (a removable-storage path, a document provider), and a hand-off that
     * opens with nothing to set would be worse than no hand-off.
     */
    private fun openWallpaperChooser(call: MethodCall, result: MethodChannel.Result) {
        val manager = WallpaperManager.getInstance(context)
        val candidates = ArrayList<Uri>()

        val original = call.argument<String>("uri")?.let {
            try {
                Uri.parse(it)
            } catch (ignored: Exception) {
                null
            }
        }
        if (original != null && original.scheme == "content") candidates.add(original)

        val bytes = call.argument<ByteArray>("bytes")
        if (bytes != null) {
            try {
                val dir = File(context.cacheDir, "wallpaper")
                dir.mkdirs()
                val file = File(dir, "memoria-wallpaper.png")
                file.writeBytes(bytes)
                candidates.add(FileProvider.getUriForFile(context, "${context.packageName}.file_provider", file))
            } catch (ignored: Exception) {
            }
        }
        if (original != null && candidates.none { it == original }) candidates.add(original)

        for (uri in candidates) {
            try {
                val intent = manager.getCropAndSetWallpaperIntent(uri)
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                intent.clipData = ClipData.newRawUri("", uri)
                context.startActivity(intent)
                result.success(true)
                return
            } catch (ignored: Exception) {
                // This URI is not one the wallpaper service can crop, or this
                // build has no crop activity: try the next route.
            }
        }

        val target = candidates.firstOrNull()
        val attach = Intent(Intent.ACTION_ATTACH_DATA).apply {
            if (target != null) {
                setDataAndType(target, "image/*")
                clipData = ClipData.newRawUri("", target)
            }
            putExtra("mimeType", "image/*")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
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

    /**
     * Opens the screen where the owner switches the lock-screen style. There is no
     * public intent for it, so this tries the phone's own settings activities in
     * turn and falls back to the settings root, reporting which one opened rather
     * than pretending it landed on the right screen.
     */
    private fun openLockStyleSettings(call: MethodCall, result: MethodChannel.Result) {
        val candidates = listOf(
            Intent().setComponent(android.content.ComponentName("com.vivo.settings", "com.vivo.settings.Settings\$LockScreenStyleSettingsActivity")),
            Intent().setComponent(android.content.ComponentName("com.vivo.settings", "com.vivo.settings.Settings\$LockScreenSettingsActivity")),
            Intent("com.vivo.settings.LOCK_SCREEN_STYLE"),
            Intent(Settings.ACTION_DISPLAY_SETTINGS),
            Intent(Settings.ACTION_SETTINGS),
        )
        for (intent in candidates) {
            try {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                result.success(intent.component?.className ?: intent.action ?: "settings")
                return
            } catch (ignored: Exception) {
            }
        }
        result.success("")
    }

    /**
     * The phone's own lock-screen state, as far as it can be read without any
     * special access. `lockChangeEnabled` is -1 when the key is absent, which is
     * what every non-BBK phone reports. Reported for the log and for wording, and
     * used to decide nothing: on the owner's Vivo the change switch reads 0 while
     * a lock wallpaper set from this app does land.
     */
    private fun vendorLockState(): Map<String, Any> {
        val cr = context.contentResolver
        fun intKey(key: String): Int = try {
            Settings.System.getInt(cr, key)
        } catch (e: Exception) {
            -1
        }
        fun strKey(key: String): String? = try {
            Settings.System.getString(cr, key)
        } catch (e: Exception) {
            null
        }
        return mapOf(
            "lockChangeEnabled" to intKey("change_lockscreen_wallpaper_enable"),
            "lockTheme" to (strKey("lock_screen_theme_id_2") ?: ""),
            "desktopWallpaperRes" to (strKey("desktop_wallpaper_res") ?: ""),
            "lockscreenWallpaperRes" to (strKey("lockscreen_wallpaper_res") ?: ""),
        )
    }

    private fun forcedLockFailure(): Boolean = try {
        Settings.Global.getInt(context.contentResolver, "memoria_force_lock_fail", 0) == 1
    } catch (e: Exception) {
        false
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

        // Two pictures of the same photo, one scaled by the wallpaper service,
        // land in the high nineties; two different photos land far below.
        private const val MATCH_THRESHOLD = 92
    }
}
