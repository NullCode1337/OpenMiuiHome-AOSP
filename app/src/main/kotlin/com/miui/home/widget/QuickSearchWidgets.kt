package com.miui.home.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Process
import android.os.UserManager
import android.provider.Settings
import com.miui.home.HomeApplication
import com.miui.home.launcher.launcherPreferences
import com.miui.home.model.HomeState
import com.miui.home.model.Item
import com.miui.home.model.ItemType
import com.miui.home.model.Preference
import com.miui.home.model.Workspace
import com.miui.home.model.internationalBuild
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal const val GOOGLE_SEARCH = "com.google.android.googlequicksearchbox"
internal const val SELECTED_ENGINE = "selected_search_engine"
private val google = ComponentName(GOOGLE_SEARCH, "$GOOGLE_SEARCH.SearchWidgetProvider")
private val googleApp = ComponentName(GOOGLE_SEARCH, "com.google.android.apps.gsa.staticplugins.searchwidget.GoogleSearchWidgetProvider")
private val chrome = ComponentName("com.android.chrome", "org.chromium.chrome.browser.searchwidget.SearchWidgetProvider")
private val yandex = setOf(
    ComponentName("com.yandex.searchapp", "ru.yandex.searchplugin.Widget"),
    ComponentName("com.yandex.browser", "ru.yandex.searchlib.widget.ext.WidgetExtSearchLine"),
)

internal data class SearchBinding(val id: Int, val info: AppWidgetProviderInfo)

/** The quick search host has its own id space and survives workspace layout changes. */
internal class QuickSearchWidgets(private val app: HomeApplication) {
    val host by lazy { LauncherWidgetHost(app, 1026) }
    private val manager = AppWidgetManager.getInstance(app)
    private val user = Process.myUserHandle()
    private val profile = app.apps.serial(user)
    private val prefs = app.launcherPreferences
    private val scope = "${Process.myUid() / 100000}_home_global"
    private val providerPackage = "qsb_provider_package_$scope"
    private val providerClass = "qsb_provider_class_$scope"
    private val unavailable = "qsb_last_dse_unavailable_$scope"
    private val current = MutableStateFlow<SearchBinding?>(null)
    val binding = current.asStateFlow()
    private val russianBuild by lazy {
        runCatching {
            Class.forName("android.os.SystemProperties").getMethod("get", String::class.java)
                .invoke(null, "ro.miui.build.region")?.toString().equals("RU", true)
        }.getOrDefault(false)
    }

    private fun idKey(component: ComponentName) = "qsb_last_widget_id_${scope}_${component.packageName}"

    private fun installed(component: ComponentName): AppWidgetProviderInfo? =
        manager.getInstalledProvidersForPackage(component.packageName, user).firstOrNull { it.provider == component }

    private fun preferred(): AppWidgetProviderInfo? {
        val pkg = prefs.getString(providerPackage, null)
        val cls = prefs.getString(providerClass, null)
        if (!pkg.isNullOrBlank() && !cls.isNullOrBlank()) {
            installed(ComponentName(pkg, cls))?.let { return it }
            prefs.edit().remove(providerPackage).remove(providerClass).apply()
        }
        if (russianBuild) installed(chrome)?.let { return it }
        val providers = manager.getInstalledProvidersForPackage(GOOGLE_SEARCH, user)
        providers.firstOrNull { it.provider == google }?.let { return it }
        providers.firstOrNull { it.provider == googleApp }?.let { return it }
        return installed(chrome) ?: manager.installedProviders.firstOrNull {
            it.profile == user && it.widgetCategory and AppWidgetProviderInfo.WIDGET_CATEGORY_SEARCHBOX != 0
        }
    }

    private fun hasLostEngine(): Boolean {
        val missing = !russianBuild && runCatching {
            app.packageManager.getComponentEnabledSetting(google) == PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }.getOrDefault(false)
        val before = prefs.all[unavailable]?.toString()?.toBooleanStrictOrNull()
        if (before != missing) prefs.edit().putBoolean(unavailable, missing).apply()
        return missing && before != true
    }

    @Synchronized
    fun refresh() {
        if (app.getSystemService(UserManager::class.java)?.isUserUnlocked != true) return
        if (app.load().get(Preference.SEARCH) != "4") return
        if (hasLostEngine()) {
            app.change { state ->
                if (state.get(Preference.SEARCH) == "4") state.setting(Preference.SEARCH, "0") ?: state else state
            }
            return
        }
        val provider = preferred()
        if (provider == null || !bind(provider, rememberProvider = false)) current.value = null
    }

    @Synchronized
    fun unbindIfDisabled() {
        if (app.load().get(Preference.SEARCH) == "4") return
        val binding = current.value ?: return
        current.value = null
        val key = idKey(binding.info.provider)
        if (prefs.all[key]?.toString()?.toIntOrNull() != binding.id) return
        if (binding.id in host.appWidgetIds) host.deleteAppWidgetId(binding.id)
        prefs.edit().remove(key).apply()
    }

    private fun bind(info: AppWidgetProviderInfo, rememberProvider: Boolean): Boolean {
        val component = info.provider
        val key = idKey(component)
        val stored = prefs.all[key]?.toString()?.toIntOrNull()
        val ids = host.appWidgetIds.toSet()
        val previous = current.value
        val reusable = stored?.takeIf { id ->
            id in ids && manager.getAppWidgetInfo(id)?.let { it.provider == component && it.profile == user } == true
        }
        val id = reusable ?: host.allocateAppWidgetId()
        if (id <= 0) return false
        var committed = false
        try {
            if (reusable == null) {
                val options = Bundle().apply {
                    putInt(AppWidgetManager.OPTION_APPWIDGET_HOST_CATEGORY, AppWidgetProviderInfo.WIDGET_CATEGORY_SEARCHBOX)
                }
                if (!manager.bindAppWidgetIdIfAllowed(id, user, component, options)) return false
            }
            val confirmed = manager.getAppWidgetInfo(id) ?: return false
            if (confirmed.provider != component || confirmed.profile != user) return false
            val editor = prefs.edit().putInt(key, id)
            if (rememberProvider) {
                editor.putString(providerPackage, component.packageName).putString(providerClass, component.className)
            }
            val previousKey = previous?.let { idKey(it.info.provider) }
            if (previousKey != null && previousKey != key) editor.remove(previousKey)
            if (!editor.commit()) return false
            committed = true
            current.value = SearchBinding(id, confirmed)
            if (previous != null && previous.id != id && previous.id in ids) {
                runCatching { host.deleteAppWidgetId(previous.id) }
                    .onFailure { android.util.Log.w("HomeSearch", "Previous search widget is still bound", it) }
            }
            return true
        } finally {
            if (!committed && reusable == null) host.deleteAppWidgetId(id)
        }
    }

    private fun Workspace.widget(provider: ComponentName) = items.firstOrNull {
        it.type == ItemType.WIDGET && it.profile == profile &&
            it.provider?.let(ComponentName::unflattenFromString) == provider
    }

    @Synchronized
    fun replace(request: String?, checkOnly: Boolean): Int {
        val component = request?.let(ComponentName::unflattenFromString)
        if (!checkOnly && component !in yandex) return 2
        val state = app.load()
        val space = state.workspace
        val target = if (internationalBuild) preferred()?.provider else null
        if (target in yandex) return 90
        val existing = space.widget(chrome)
        val vacancy = space.searchWidgetSlot()
        if (target != chrome && (yandex.any { space.widget(it) != null } || existing == null && vacancy == null)) {
            return 90
        }
        if (checkOnly) return 99
        val info = installed(component ?: return 2) ?: return 90
        if (target == chrome) {
            if (state.get(Preference.SEARCH) == "4" && !state.simple) {
                return if (bind(info, rememberProvider = true)) 99 else 90
            }
            if (!prefs.edit().putString(providerPackage, component.packageName)
                    .putString(providerClass, component.className).commit()) return 90
            if (vacancy != null && yandex.none { space.widget(it) != null }) addToWorkspace(state, info, null)
            return 99
        }
        return if (addToWorkspace(state, info, existing)) 99 else 90
    }

    private fun addToWorkspace(before: HomeState, info: AppWidgetProviderInfo, existing: Item?): Boolean {
        val space = before.workspace
        val cell = existing?.cell ?: space.searchWidgetSlot() ?: return false
        val title = info.loadLabel(app.packageManager).orEmpty()
        val id = app.widgetHost.allocateAppWidgetId()
        if (id <= 0) return false
        try {
            if (!manager.bindAppWidgetIdIfAllowed(id, user, info.provider, info.bindingOptions(app))) return false
            val widget = Item(
                id = existing?.id ?: space.nextId, type = ItemType.WIDGET, title = title, label = title,
                provider = info.provider.flattenToShortString(), widgetId = id, profile = profile, cell = cell,
                spanX = existing?.spanX ?: space.grid.columns, spanY = existing?.spanY ?: 1,
                flags = info.launcherFlags(app),
            )
            val result = app.change { state ->
                if (state.mode != before.mode || state.workspace != space) return@change state
                val items = if (existing == null) space.items + widget
                    else space.items.map { if (it.id == existing.id) widget else it }
                state.copy(workspace = space.copy(items = items))
            }
            return result.ownsWidget(id)
        } finally {
            app.releaseUnusedWidget(id)
        }
    }
}
