package deckers.thibault.aves.channel.calls

import android.app.WallpaperManager
import android.app.WallpaperManager.FLAG_LOCK
import android.app.WallpaperManager.FLAG_SYSTEM
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.provider.Settings
import deckers.thibault.aves.channel.calls.Coresult.Companion.safe
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import io.flutter.plugin.common.MethodChannel.MethodCallHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream
import kotlin.math.roundToInt

/**
 * Setting the wallpaper, including the lock screen, which is the part that does
 * not work the same way on every phone.
 *
 * What the platform guarantees: FLAG_LOCK is public since Android 7. The id is
 * the test, not the return value: a lock id that moved means the phone took the
 * picture, an unchanged one means it did not, and -1 means it has no lock
 * wallpaper of its own any more. When the id does not move the app hands the
 * photo to the phone's own wallpaper app instead of claiming success.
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
        // BBK (Vivo/iQOO) keeps its own lock-screen state in Settings.System. Reading
        // it says why a lock call cannot land - a system-level switch that is off, or
        // a lock-screen theme that owns the picture - instead of leaving the owner
        // with a generic failure. These are reads only: nothing here writes a key.
        val vendorBefore = vendorLockState()
        applied.putAll(vendorBefore)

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

        // A downloaded lock-screen style draws its own picture and its own clock,
        // and it overrides anything set through the framework or through the
        // cropper. Setting it would be a call that cannot win, so the lock part is
        // skipped and the owner is told which style to switch off instead. The
        // keys are read here, at the moment of the tap, because the style can
        // change while the app is open.
        val lockStyle = downloadedLockStyle()
        if (lock && lockStyle != null) {
            applied["lockStyleBlocked"] = 1
            applied["lockStyle"] = lockStyle
        }

        if (lock && lockStyle == null) {
            val before = wallpaperId(manager, FLAG_LOCK)
            // The lock attempt gets the picture at the size the lock screen
            // itself asks for, with an explicit crop covering all of it. A
            // downscaled bitmap with no crop hint is what some OEM wallpaper
            // services quietly refuse.
            val lockBitmap = lockSizedBitmap(bytes) ?: bitmap
            val lockCrop = Rect(0, 0, lockBitmap.width, lockBitmap.height)
            var changed = false
            try {
                manager.setBitmap(lockBitmap, lockCrop, true, FLAG_LOCK)
                Thread.sleep(1000)
                changed = wallpaperId(manager, FLAG_LOCK) != before
            } catch (e: Exception) {
                changed = false
            }
            if (!changed) {
                // Retry down the stream path with the same crop, and give the
                // wallpaper service a moment longer: on some builds the first
                // call is dropped and the second is the one that lands.
                try {
                    manager.setStream(ByteArrayInputStream(bytes), lockCrop, true, FLAG_LOCK)
                    Thread.sleep(1200)
                    changed = wallpaperId(manager, FLAG_LOCK) != before
                } catch (ignored: Exception) {
                }
            }
            if (!changed) {
                // One last try at the plain call, in case the crop rect itself
                // was the reason this build refused it.
                try {
                    manager.setBitmap(bitmap, null, true, FLAG_LOCK)
                    Thread.sleep(1500)
                    changed = wallpaperId(manager, FLAG_LOCK) != before
                } catch (ignored: Exception) {
                }
            }
            if (lockBitmap !== bitmap) runCatching { lockBitmap.recycle() }
            // The lock id is the only proof. A changed id means the phone took
            // the picture; an unchanged id means it did not; and -1 means the
            // phone now has no lock wallpaper of its own, so the lock screen
            // falls back to the home image and the call did not set anything.
            // The probe on the owner's Vivo showed exactly that after a combined
            // FLAG_SYSTEM|FLAG_LOCK call: SYSTEM 139 to 145, LOCK to -1.
            val after = wallpaperId(manager, FLAG_LOCK)
            applied["lockBefore"] = before
            applied["lock"] = after
            // The id proves the call was taken, not that the picture is what the
            // lock screen shows. Build 196 had no blocklist at all: it made this
            // call, the id moved on the owner's Vivo, it said the lock screen was
            // set, and his lock screen kept its own picture. So a make whose lock
            // screen keeps its own wallpaper is flagged, and the message offers
            // the phone's own wallpaper app instead of claiming the change.
            // A phone whose lock id is already -1 before the call has no framework
            // lock wallpaper to write to: the id cannot move, and that is not our
            // call failing. The owner's Vivo is in exactly this state now - LOCK
            // -1 and staying -1 - because the combined FLAG_SYSTEM|FLAG_LOCK call
            // wiped the slot earlier. Losing a lock id that existed is failure.
            val emptySlot = before == -1 && after == -1
            applied["lockEmptySlot"] = if (emptySlot) 1 else 0
            applied["lockLost"] = if (before != -1 && after == -1) 1 else 0

            // Three independent facts, instead of one id: the id moved, the lock
            // wallpaper file exists, and the phone's own record names this package.
            // Vivo keeps that record in Settings.System lockscreen_wallpaper_res as
            // "<package>,<path>", so it can confirm who set the lock picture - and
            // can contradict us when another app did. Unreadable is unknown, never
            // failure.
            val lockFilePresent = try {
                manager.getWallpaperFile(FLAG_LOCK) != null
            } catch (e: Exception) {
                false
            }
            val res = try {
                Settings.System.getString(context.contentResolver, "lockscreen_wallpaper_res") ?: ""
            } catch (e: Exception) {
                ""
            }
            val resPackage = res.substringBefore(',')
            val resKnown = resPackage.isNotBlank()
            val resOurs = resKnown && resPackage == context.packageName
            applied["lockFile"] = if (lockFilePresent) 1 else 0
            applied["lockResKnown"] = if (resKnown) 1 else 0
            applied["lockResOurs"] = if (resOurs) 1 else 0
            applied["lockResPackage"] = resPackage

            val verified = !emptySlot && changed && after != -1 && (!resKnown || resOurs)
            applied["lockOk"] = if (verified && !forcedLockFailure()) 1 else 0
            applied["lockOverridden"] = if (lockScreenKeepsOwnWallpaper()) 1 else 0
            applied.putAll(vendorLockState())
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

    /**
     * Whether the capture walk should force the failure path. Nothing else may
     * veto a lock result: the probe on the owner's Vivo (Android 9, SDK 28)
     * showed FLAG_LOCK accepted three times in a row - LOCK id 141, then 142,
     * 143, 144 - so a make-based blocklist was rejecting phones that work.
     */
    /**
     * The name of a downloaded lock-screen style, when the phone reports one.
     * A null, an empty value, a bare id or anything without a path is treated as
     * "no style", so a phone that does not expose these keys still gets a normal
     * attempt instead of being told it has a style it cannot see.
     */
    private fun downloadedLockStyle(): String? {
        val cr = context.contentResolver
        val candidates = listOf("lock_screen_theme_id_2", "lock_screen_zip_id", "lock_screen_theme_id_3")
        for (key in candidates) {
            val value = try {
                Settings.System.getString(cr, key)
            } catch (e: Exception) {
                null
            } ?: continue
            if (!value.contains('/')) continue
            val file = value.substringAfterLast('/')
            if (file.isBlank()) continue
            val name = if (file.endsWith(".zip")) file.dropLast(4) else file
            if (name.isNotBlank()) return name
        }
        return null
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
     * what every non-BBK phone reports.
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
        val theme = strKey("lock_screen_theme_id_2")
        return mapOf(
            "lockChangeEnabled" to intKey("change_lockscreen_wallpaper_enable"),
            "lockTheme" to (theme ?: ""),
            "desktopWallpaperRes" to (strKey("desktop_wallpaper_res") ?: ""),
            "lockscreenWallpaperRes" to (strKey("lockscreen_wallpaper_res") ?: ""),
        )
    }

    /**
     * Makes whose own lock screen is known to keep its own wallpaper even after
     * the framework takes a FLAG_LOCK call. This does not skip the call - the
     * call is cheap and works on many of their builds - it only decides whether
     * the app may say the lock screen changed.
     */
    private fun lockScreenKeepsOwnWallpaper(): Boolean {
        val maker = (Build.MANUFACTURER ?: "").lowercase()
        val brands = listOf("vivo", "iqoo", "xiaomi", "redmi", "poco", "huawei", "honor", "oppo", "realme")
        return brands.any { maker.contains(it) }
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
    }
}
