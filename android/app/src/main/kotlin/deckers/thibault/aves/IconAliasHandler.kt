package deckers.thibault.aves

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import deckers.thibault.aves.channel.calls.Coresult.Companion.safe
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel

/**
 * Switches which launcher icon the app shows.
 *
 * Android has no API to change an app's launcher icon directly. The supported
 * way is one activity-alias per icon: every alias points at the same activity
 * and carries its own icon, and exactly one of them is enabled at a time. The
 * enabled alias is what the launcher draws, and the choice survives reboots and
 * updates because component enabled state is persisted by the system.
 *
 * What this cannot do: force a launcher that caches its drawer to redraw
 * immediately, or change icons of shortcuts the user already pinned.
 */
class IconAliasHandler(private val context: Context) : MethodChannel.MethodCallHandler {

    companion object {
        const val CHANNEL = "deckers.thibault/icon_alias"
        private const val TAG = "IconAliasHandler"
        private val ALIASES = mapOf(
            "a" to ".IconA",
            "b" to ".IconB",
            "c" to ".IconC",
            "d" to ".IconD",
        )
    }

    override fun onMethodCall(call: MethodCall, result: MethodChannel.Result) {
        safe(result) {
            when (call.method) {
                "set" -> {
                    val name = call.argument<String>("name")
                    setIcon(name)
                    result.success(true)
                }
                "current" -> result.success(currentIcon())
                else -> result.notImplemented()
            }
        }
    }

    private fun setIcon(name: String?) {
        if (name == null || !ALIASES.containsKey(name)) return
        val pm = context.packageManager
        val pkg = context.packageName
        // Enable the chosen alias before disabling the others, so the app is
        // never left with no launcher entry at all.
        ALIASES.forEach { (key, alias) ->
            val component = ComponentName(pkg, pkg + alias)
            val state = if (key == name) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            pm.setComponentEnabledSetting(component, state, PackageManager.DONT_KILL_APP)
        }
    }

    private fun currentIcon(): String {
        val pm = context.packageManager
        val pkg = context.packageName
        ALIASES.forEach { (key, alias) ->
            val state = pm.getComponentEnabledSetting(ComponentName(pkg, pkg + alias))
            if (state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) return key
        }
        return "c"
    }
}
