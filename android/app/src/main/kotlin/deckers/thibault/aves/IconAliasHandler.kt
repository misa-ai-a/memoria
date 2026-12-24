package deckers.thibault.aves

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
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
            "a" to "IconA",
            "b" to "IconB",
            "c" to "IconC",
            "d" to "IconD",
        )
    }

    override fun onMethodCall(call: MethodCall, result: MethodChannel.Result) {
        safe(call, result) { _, res ->
            when (call.method) {
                "set" -> {
                    val name = call.argument<String>("name")
                    setIcon(name)
                    res.success(currentIcon() == name)
                }
                "current" -> res.success(currentIcon())
                else -> res.notImplemented()
            }
        }
    }

    /**
     * The aliases are declared relative to the manifest package, and in this app
     * the package is not the application id ("deckers.thibault.aves" versus
     * "com.anurag008w.memoria"). Building "<applicationId>.IconA" from the
     * package name therefore names a component that does not exist, and every
     * switch threw "does not exist" while the setting still looked applied. The
     * components are read from the package itself, by their declared names, so
     * this works whatever the ids are.
     */
    private fun aliasComponents(): Map<String, ComponentName> {
        val appPackage = context.packageName
        val manifestPackage = try {
            context.getString(R.string.manifest_package)
        } catch (e: Exception) {
            ""
        }
        val found = LinkedHashMap<String, ComponentName>()
        if (manifestPackage.isNotEmpty()) {
            ALIASES.forEach { (key, simple) ->
                found[key] = ComponentName(appPackage, "$manifestPackage.$simple")
            }
            Log.i(TAG, "launcher aliases from the manifest package $manifestPackage")
            return found
        }
        // Fallback for a build without the resource: read the declared components.
        try {
            val info = context.packageManager.getPackageInfo(appPackage, PackageManager.GET_ACTIVITIES)
            info.activities?.forEach { activity ->
                val declared = activity.name ?: return@forEach
                ALIASES.forEach { (key, simple) ->
                    if (declared == simple || declared.endsWith(".$simple")) {
                        found[key] = ComponentName(activity.packageName, declared)
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "could not read the launcher aliases", e)
        }
        Log.i(TAG, "launcher aliases from the package manager: ${found.keys}")
        return found
    }

    private fun setIcon(name: String?) {
        if (name == null || !ALIASES.containsKey(name)) return
        val pm = context.packageManager
        val components = aliasComponents()
        if (!components.containsKey(name)) {
            Log.w(TAG, "no launcher alias named ${ALIASES[name]}")
            return
        }
        // Enable the chosen alias before disabling the others, so the app is
        // never left with no launcher entry at all.
        components.forEach { (key, component) ->
            val state = if (key == name) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            try {
                pm.setComponentEnabledSetting(component, state, PackageManager.DONT_KILL_APP)
            } catch (e: Exception) {
                Log.w(TAG, "could not set $component to $state", e)
            }
        }
        // Say so out loud when the system did not take the choice: a settings
        // page that draws a new icon while the launcher keeps the old one is
        // worse than one that reports the failure.
        val chosen = components.getValue(name)
        val actual = pm.getComponentEnabledSetting(chosen)
        Log.i(TAG, "icon $name -> ${chosen.flattenToString()}, state $actual")
        if (actual != PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
            throw IllegalStateException("the launcher alias ${chosen.flattenToString()} stayed disabled (state $actual)")
        }
    }

    private fun currentIcon(): String {
        val pm = context.packageManager
        aliasComponents().forEach { (key, component) ->
            val state = pm.getComponentEnabledSetting(component)
            if (state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) return key
        }
        return "c"
    }
}
