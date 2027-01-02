package androidx.appfunctions.service

import android.app.KeyguardManager
import android.app.appfunctions.AppFunctionException
import android.app.appfunctions.AppFunctionService
import android.app.appfunctions.ExecuteAppFunctionRequest
import android.app.appfunctions.ExecuteAppFunctionResponse
import android.app.appsearch.GenericDocument
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.SigningInfo
import android.os.CancellationSignal
import android.os.OutcomeReceiver
import android.provider.Settings
import androidx.annotation.RequiresApi
import com.miui.home.home
import com.miui.home.model.HomeState
import com.miui.home.model.Preference
import com.miui.home.model.foldableDevice
import com.miui.home.model.internationalBuild
import com.miui.home.model.layoutLockAvailable
import com.miui.home.settings.currentIconStyle
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import org.json.JSONObject

@RequiresApi(36)
class PlatformAppFunctionService : AppFunctionService() {
    private class Document(type: String) : GenericDocument.Builder<Document>(
        "device_state", "", "com.google.android.appfunctions.schema.devicestate.v1.$type"
    )

    private val schema by lazy {
        assets.open("launcher_device_state.json").bufferedReader().use { JSONObject(it.readText()) }
    }
    private val definitions get() = schema.getJSONObject("items")
    private val writable = mapOf(
        "fill_cells_of_uninstalled_apps" to Preference.FILL,
        "place_new_apps_on_the_home_screen" to Preference.ADD_TO_HOME,
        "swipe_down_on_the_home_screen" to Preference.DOWN,
    )

    private val reducedFeatures by lazy {
        val lite = runCatching {
            Class.forName("miui.os.Build").getField("IS_MIUI_LITE_VERSION").getBoolean(null)
        }.getOrDefault(false)
        lite || runCatching {
            val level = Class.forName("com.miui.performance.DeviceLevelUtils")
            val policy = level.getConstructor(Context::class.java).newInstance(applicationContext)
            (level.getMethod("getMiuiMiddleVersion").invoke(policy) as Int) > 0
        }.getOrDefault(false)
    }

    override fun onExecuteFunction(
        request: ExecuteAppFunctionRequest, callingPackage: String, callingPackageSigningInfo: SigningInfo,
        cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<ExecuteAppFunctionResponse, AppFunctionException>
    ) {
        home.scope.launch {
            try {
                if (cancellationSignal.isCanceled) throw AppFunctionException(AppFunctionException.ERROR_CANCELLED, "Cancelled")
                if (getSystemService(KeyguardManager::class.java).isDeviceLocked) {
                    throw AppFunctionException(AppFunctionException.ERROR_DENIED, "Device locked")
                }
                val response = when (request.functionIdentifier.substringAfterLast('#')) {
                    "getDeviceStateMetadata" -> read(home.load(), metadata = true)
                    "getUncategorizedDeviceState" -> read(home.load(), metadata = false)
                    "setDeviceStateItem" -> write(
                        request.parameters.getPropertyDocument("setDeviceStateItemParams") ?: request.parameters
                    )
                    else -> throw AppFunctionException(AppFunctionException.ERROR_FUNCTION_NOT_FOUND, "Unknown function")
                }
                val result = GenericDocument.Builder<GenericDocument.Builder<*>>("", "", "")
                    .setPropertyDocument(ExecuteAppFunctionResponse.PROPERTY_RETURN_VALUE, response).build()
                callback.onResult(ExecuteAppFunctionResponse(result))
            } catch (error: AppFunctionException) {
                callback.onError(error)
            } catch (_: Exception) {
                callback.onError(AppFunctionException(AppFunctionException.ERROR_INVALID_ARGUMENT, "Invalid setting"))
            }
        }
    }

    private fun read(state: HomeState, metadata: Boolean): GenericDocument {
        val gestures = Settings.Global.getInt(contentResolver, "force_fsg_nav_bar", 0) != 0
        val pages = schema.getJSONObject("screens")
        val screenData = buildList {
            for (id in pages.keys()) {
                if ((id == "categories" || id == "background") && !state.drawer) continue
                if (id == "buttons" && gestures) continue
                val page = pages.getJSONObject(id)
                val keys = page.getJSONArray("keys")
                val items = buildList {
                    for (i in 0 until keys.length()) {
                        val key = keys.getString(i)
                        if (metadata && key !in writable) continue
                        val value = currentValue(key, state, gestures) ?: continue
                        add(describe(key, value, metadata))
                    }
                }
                val description = if (state.drawer && page.has("drawerDescription")) "drawerDescription" else "description"
                val screen = Document(if (metadata) "PerScreenMetadata" else "PerScreenDeviceStates")
                    .setPropertyString("description", page.getString(description))
                    .setPropertyString("intentUri", page.getString("intentUri").replace("com.miui.home", packageName))
                    .setPropertyDocument(if (metadata) "deviceStateItemsMetadata" else "deviceStateItems", *items.toTypedArray())
                if (metadata) screen.setPropertyDocument("itemizationTypes")
                add(screen.build())
            }
        }
        val response = Document(if (metadata) "DeviceStateMetadataResponse" else "DeviceStateResponse")
            .setPropertyString("deviceLocale", Locale.getDefault().toLanguageTag())
        if (metadata) response.setPropertyDocument("itemizationTypes")
        return response.setPropertyDocument(if (metadata) "perScreenMetadata" else "perScreenDeviceStates",
            *screenData.toTypedArray()).build()
    }

    private fun describe(key: String, value: String, metadata: Boolean): GenericDocument {
        val spec = definitions.getJSONObject(key)
        val name = spec.getString("name")
        val label = Document("LocalizedString")
            .setPropertyString("english", name)
            .setPropertyString("localized", name)
            .build()
        val item = Document(if (metadata) "DeviceStateItemMetadata" else "DeviceStateItem")
            .setPropertyString("key", key)
            .setPropertyString("purpose", spec.getString("purpose"))
            .setPropertyDocument("name", label)
            .setPropertyString("hintText", if (metadata) spec.getString("hint") else "")
        if (metadata) {
            val possible = if (writable[key] == Preference.DOWN) {
                """{"predeterminedFinite":{"valueType":"STRING","values":["App finder","Notification shade and Control center"]}}"""
            } else """{"toggle":{"valueType":"BOOLEAN"}}"""
            item.setPropertyBoolean("writable", true)
                .setPropertyString("possibleValues", possible)
                .setPropertyString("sensitivity", "MUST_PROVIDE_UNDO")
        } else {
            // These are scalar strings on the wire, including boolean and numeric values.
            item.setPropertyString("jsonValue", value)
        }
        return item.build()
    }

    private fun currentValue(key: String, state: HomeState, gestures: Boolean): String? = when (key) {
        "home_screen_mode" -> when {
            state.simple -> "Lite mode"
            state.drawer -> "With App drawer"
            else -> "Classic"
        }
        "app_suggestions" -> state.get(Preference.SHOW_SUGGESTIONS).takeIf { state.drawer }
        "place_new_apps_on_the_home_screen" -> state.get(Preference.ADD_TO_HOME).takeIf { state.drawer }
        "group_icons_by_color" -> state.get(Preference.COLOR_FILTER).takeIf { state.drawer }
        "categorize_app" -> state.get(Preference.DRAWER_CATEGORIES).takeIf { state.drawer }
        "app_drawer_backgrounds" -> when (state.get(Preference.DRAWER_COLOR)) {
            "light" -> "Light"
            "dark" -> "Dark"
            else -> "Auto"
        }.takeIf { state.drawer }
        "app_drawer_background_transparency" -> {
            val alpha = if (state.get(Preference.DRAWER_COLOR) == "system") 0
                else ((state.get(Preference.DRAWER_ALPHA).toFloatOrNull() ?: 1f) * 255).roundToInt()
            "${(255 - alpha) * 100 / 255}%".takeIf { state.drawer }
        }
        "swipe_down_on_the_home_screen" -> when {
            !supportsFinder() -> null
            state.get(Preference.DOWN) == "pull_down_global_search" -> "App finder"
            else -> "Notification shade and Control center"
        }
        "fill_cells_of_uninstalled_apps" -> state.get(Preference.FILL)
        "lock_home_screen_layout" -> state.get(Preference.LOCK).takeIf { layoutLockAvailable }
        "don't_show_text" -> when (state.get(Preference.NO_WORD)) {
            "all" -> "Anywhere"
            "widget_only" -> "On Widgets"
            else -> "Off"
        }.takeUnless { reducedFeatures }
        "home_screen_layout" -> state.get(Preference.GRID).takeUnless { foldableDevice }
        "icons" -> currentIconStyle()
        "icon_size" -> {
            val zoom = Settings.System.getInt(contentResolver, "key_screen_zoom_level", 1)
            (state.iconProgress * 100).roundToInt().toString().takeUnless {
                reducedFeatures || state.simple || zoom == 0 || zoom == 2
            }
        }
        "icon_background_color" -> if (internationalBuild) monochromeColor() else null
        "hide_full_screen_indicator" -> if (gestures) {
            (Settings.Global.getInt(contentResolver, "hide_gesture_line", 0) == 1).toString()
        } else null
        else -> null
    }

    private fun monochromeColor(): String = when (Settings.System.getInt(contentResolver, "key_monochrome_color", 0)) {
        -2563588 -> "Blue"
        -4853048 -> "Green"
        -1777924 -> "Purple"
        -401733 -> "Brown"
        else -> "Default"
    }

    private fun supportsFinder(): Boolean {
        if (!internationalBuild) return false
        val settings = createDeviceProtectedStorageContext().getSharedPreferences("SearchConfig", MODE_PRIVATE)
        if (!settings.getBoolean("key_pull_down_setting_state", true)) return false
        return listOf("com.mi.appfinder", "com.mi.globalminusscreen").any { pkg ->
            runCatching {
                packageManager.getApplicationInfo(pkg, PackageManager.GET_META_DATA)
                    .metaData?.getBoolean("support_global_search") == true
            }.getOrDefault(false)
        }
    }

    private fun write(params: GenericDocument): GenericDocument {
        val key = params.getPropertyString("key").orEmpty()
        val requested = params.getPropertyString("value").orEmpty()
        if (!definitions.has(key)) return result("", "UNAVAILABLE")
        val gestures = Settings.Global.getInt(contentResolver, "force_fsg_nav_bar", 0) != 0
        val previous = currentValue(key, home.load(), gestures) ?: return result("", "device state item is not enabled")
        val preference = writable[key] ?: return result("", "device state item is not writable")
        val next = if (preference == Preference.DOWN) {
            when (requested) {
                "App finder" -> "pull_down_global_search"
                "Notification shade and Control center" -> "notification_bar"
                else -> return result(previous, "parameter not legal")
            }
        } else {
            requested.toBooleanStrictOrNull()?.toString() ?: return result(previous, "parameter not legal")
        }
        if (requested == previous) return result(previous, "already in requested state")
        val updated = home.change { state ->
            if (preference == Preference.ADD_TO_HOME && !state.drawer) state else state.setting(preference, next) ?: state
        }
        val value = currentValue(key, updated, gestures) ?: return result("", "device state item is not enabled")
        return if (value == requested) result(value) else result(value, "parameter not legal")
    }

    private fun result(value: String, reason: String = "") = Document("SetDeviceStateItemResponse")
        .setPropertyBoolean("isSuccessful", reason.isEmpty())
        .setPropertyString("currentValue", value)
        .setPropertyString("failureReason", reason)
        .build()
}
