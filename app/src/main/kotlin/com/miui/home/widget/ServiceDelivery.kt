package com.miui.home.widget

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.os.UserManager
import android.util.Log
import com.miui.home.BuildConfig
import com.miui.home.HomeApplication
import com.miui.home.model.Item
import com.miui.home.model.ItemType
import com.miui.home.model.MIUI_WIDGET_FLAG
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

private const val WEATHER_TEMPLATE = "b8006e83-c497-4642-9815-f674b82842b0"
private const val WEATHER_ARCHIVE = "file:///system/media/theme/default/maml/maml_weather_2x2_new.mtz"
internal val Item.isAppRecommendation get() = when (attributes["product_id"]) {
    "74c08421-37c7-46b1-84fe-f0c685769524", "e8e47a39-2a06-412e-b104-1ab62e3b5d12" -> true
    else -> false
}

internal data class Suggestion(val packageName: String, val actionUrl: String? = null)

internal data class DeliveryData(
    val apps: List<Suggestion> = emptyList(),
    val placements: Map<Int, List<Suggestion>> = emptyMap(),
    val cards: List<Item> = emptyList(),
) {
    // Medium slots are one-based. Small cards consume ordered placements
    // starting with the first position in their second row.
    fun recommendations(medium: Boolean, available: Set<String>, excluded: Set<String>): List<Suggestion> {
        val count = if (!medium) 4 else if (cards.isEmpty()) 10 else 9
        val selected = arrayOfNulls<Suggestion>(count)
        val seen = hashSetOf<String>()
        fun eligible(app: Suggestion): Boolean {
            val pkg = app.packageName
            return pkg in available && pkg !in seen && pkg !in excluded && pkg != "com.miui.voiceassist"
        }
        var nextSlot = 2
        for ((slot, entries) in placements.toSortedMap()) {
            val index = if (medium) slot - 1 else nextSlot
            if (index !in selected.indices) continue
            val match = entries.firstOrNull(::eligible) ?: continue
            selected[index] = match
            seen += match.packageName
            if (!medium) nextSlot++
        }
        val ranked = apps.iterator()
        val fallback = defaultPackages.iterator()
        for (i in selected.indices) {
            if (selected[i] != null) continue
            while (ranked.hasNext()) {
                val app = ranked.next()
                if (!eligible(app)) continue
                seen += app.packageName
                selected[i] = app
                break
            }
            if (selected[i] != null) continue
            while (fallback.hasNext()) {
                val pkg = fallback.next()
                if (pkg in available && seen.add(pkg)) {
                    selected[i] = Suggestion(pkg)
                    break
                }
            }
        }
        return selected.filterNotNull()
    }

    private companion object {
        val defaultPackages = listOf(
            "com.android.browser", "com.android.camera", "com.android.mms", "com.android.settings",
            "com.xiaomi.market", "com.android.fileexplorer", "com.android.contacts", "com.miui.miservice",
            "com.miui.weather2", "com.android.calendar", "com.miui.calculator", "com.miui.notes",
            "com.android.deskclock", "com.miui.video", "com.miui.player", "com.duokan.reader", "com.xiaomi.shop",
        )
    }
}

/** Personal Assistant delivers both the ranked app list and the rotating service cards. */
internal class ServiceDelivery(private val app: HomeApplication) {
    private val provider = Uri.parse("content://com.miui.personalassistant.servicedeliver.system.provider")
    private val retries = longArrayOf(5000, 10000, 20000, 40000, 60000)
    private class Cache {
        val lock = Mutex()
        var fetched = 0L
        var data: DeliveryData? = null
    }
    private val bySize = mutableMapOf<Pair<Int, Int>, Cache>()
    // These temporary hosts must never be reconciled as desktop bindings.
    val host by lazy { LauncherWidgetHost(app, 0x803) }
    private val leases by lazy { app.getSharedPreferences("suggestion_widgets", Context.MODE_PRIVATE) }
    private val inUse = mutableSetOf<Int>()

    @Synchronized
    fun bind(item: Item): Item? {
        val component = item.provider?.let(ComponentName::unflattenFromString) ?: return null
        val manager = AppWidgetManager.getInstance(app)
        val info = manager.getInstalledProvidersForPackage(component.packageName, Process.myUserHandle())
            .firstOrNull { it.provider == component && !it.requiresSetup(app) } ?: return null
        val saved = leases.all
        val retained = host.appWidgetIds.firstOrNull { id ->
            id !in inUse && saved[id.toString()] == item.provider && manager.getAppWidgetInfo(id)?.provider == component
        }
        if (retained != null) {
            inUse += retained
            return item.copy(widgetId = retained)
        }
        val id = host.allocateAppWidgetId()
        var bound = false
        try {
            leases.edit().putString(id.toString(), item.provider).commit()
            bound = manager.bindAppWidgetIdIfAllowed(id, info.profile, component, info.bindingOptions(app))
            if (bound) inUse += id
            return if (bound) item.copy(widgetId = id) else null
        } finally {
            if (!bound) release(id)
        }
    }

    @Synchronized
    fun release(id: Int) {
        inUse -= id
        if (id in host.appWidgetIds) host.deleteAppWidgetId(id)
        leases.edit().remove(id.toString()).apply()
    }

    private val changes = callbackFlow {
        val filter = IntentFilter().apply {
            addAction("com.miui.servicedelivery.updateDataSet")
            addAction("com.miui.servicedelivery.dislikeFeedback")
            addAction("com.miui.servicedelivery.completeService")
        }
        val listener = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (sentFromUid != Process.SYSTEM_UID && sentFromPackage != "com.miui.personalassistant") return
                // A broadcast invalidates the cache. Only the provider supplies executable content.
                trySend(SystemClock.elapsedRealtime())
            }
        }
        app.registerReceiver(listener, filter, Context.RECEIVER_EXPORTED)
        awaitClose { app.unregisterReceiver(listener) }
    }.shareIn(app.scope, SharingStarted.WhileSubscribed(), replay = 1)

    fun observe(width: Int, height: Int): Flow<DeliveryData> = channelFlow {
        val cache = synchronized(bySize) { bySize.getOrPut(width to height) { Cache() } }
        changes.onStart { emit(0L) }.collectLatest { invalidated ->
            for (attempt in 0..retries.size) {
                val result = cache.lock.withLock {
                    val now = SystemClock.elapsedRealtime()
                    if (cache.data != null && cache.fetched >= invalidated && now - cache.fetched < 20_000L) {
                        return@withLock cache.data
                    }
                    val fresh = runCatching { fetch(width, height) }.onFailure {
                        Log.w("HomeDelivery", "Service card query failed: ${it.javaClass.simpleName}")
                    }.getOrNull()
                    if (fresh != null) {
                        cache.fetched = now
                        cache.data = fresh
                    }
                    fresh
                }
                if (result != null) {
                    send(result)
                    break
                }
                if (attempt == 0) cache.data?.let { send(it) }
                if (attempt == retries.size) break
                delay(retries[attempt])
            }
        }
    }.flowOn(Dispatchers.IO)

    private fun fetch(width: Int, height: Int): DeliveryData? {
        if (!app.getSystemService(UserManager::class.java).isUserUnlocked) return null
        val args = Bundle().apply {
            putString("requestSign", "")
            putInt("spanX", width)
            putInt("spanY", height)
        }
        val raw = app.contentResolver.call(provider, "get_service_card", null, args)
            ?.getString("service_card") ?: return null
        val result = JSONObject(raw)
        val entity = result.optJSONObject("serviceDelivery") ?: return null
        val suggest = entity.optJSONObject("appSuggest")
        val ranked = suggestions(suggest?.optJSONArray("appList"))
        val slots = buildMap {
            val map = suggest?.optJSONObject("adMap") ?: return@buildMap
            for (key in map.keys()) {
                val position = key.toIntOrNull() ?: continue
                put(position, suggestions(map.optJSONArray(key)))
            }
        }
        val cards = buildList {
            val items = entity.optJSONArray("intentServiceInfoList") ?: return@buildList
            for (index in 0 until items.length()) {
                val entry = items.optJSONObject(index) ?: continue
                val target = entry.optJSONArray("target")?.optJSONObject(0) ?: continue
                card(target, entry.optString("instanceId"))?.let(::add)
            }
        }
        if (BuildConfig.DEBUG) Log.d("HomeDelivery", "Grid ${width}x$height: ${ranked.size} apps, ${cards.size} cards")
        if (ranked.isEmpty() && cards.isEmpty()) return null
        return DeliveryData(ranked, slots, cards)
    }

    private fun suggestions(array: JSONArray?): List<Suggestion> = buildList {
        if (array == null) return@buildList
        for (i in 0 until array.length()) {
            val entry = array.optJSONObject(i) ?: continue
            val pkg = entry.optString("packageName").takeIf { it.isNotEmpty() } ?: continue
            val action = if (entry.optString("actionType") == "native") null else {
                val url = entry.optString("actionUrl").takeIf { it.isNotEmpty() } ?: continue
                val intent = runCatching { Intent.parseUri(url, Intent.URI_INTENT_SCHEME) }.getOrNull() ?: continue
                if (intent.component?.packageName?.let { it != pkg } == true || intent.selector != null) continue
                if (app.packageManager.resolveActivity(intent.setPackage(pkg), 0) == null) continue
                url
            }
            add(Suggestion(pkg, action))
        }
    }

    private fun card(target: JSONObject, instanceId: String): Item? {
        val link = Intent().putExtra("instanceId", instanceId)
            .putExtra("implUniqueCode", target.optString("implUniqueCode"))
        return when (target.optInt("implType")) {
            1 -> {
                val widget = target.optJSONObject("widgetImplInfo") ?: return null
                val pkg = widget.optString("appPackage")
                val name = widget.optString("widgetProviderName")
                if (pkg.isBlank() || name.isBlank()) return null
                val component = ComponentName.createRelative(pkg, name)
                val info = AppWidgetManager.getInstance(app).getInstalledProvidersForPackage(pkg, Process.myUserHandle())
                    .firstOrNull { it.provider == component && !it.requiresSetup(app) } ?: return null
                link.putExtra("appPackage", pkg)
                Item(0, info.loadLabel(app.packageManager).toString(), type = ItemType.WIDGET, flags = MIUI_WIDGET_FLAG,
                    spanX = 2, spanY = 2, provider = component.flattenToString(), profile = app.apps.serial(info.profile),
                    intent = link.toUri(0))
            }
            2 -> {
                val maml = target.optJSONObject("mamlImplInfo") ?: return null
                val product = maml.optString("productId").takeIf { it.isNotBlank() } ?: return null
                val title = maml.optString("mamlTitle")
                val url = marketThemeUrl(maml.optString("mamlDownloadUrl"))?.toString()
                link.putExtra("mamlVer", maml.optInt("mamlVersion")).putExtra("mamlConfigSpanX", 2)
                    .putExtra("mamlConfigSpanY", 2).putExtra("mamlType", maml.optString("mamlSize"))
                    .putExtra("mamlUri", if (product == WEATHER_TEMPLATE) WEATHER_ARCHIVE else url)
                    .putExtra("open_home.fetchTheme", product != WEATHER_TEMPLATE && url != null)
                if (product == WEATHER_TEMPLATE) link.putExtra("appPackage", "com.miui.weather2")
                val item = Item(0, title, type = ItemType.MAML, spanX = 2, spanY = 2, intent = link.toUri(0),
                    flags = 160, attributes = mapOf("product_id" to product))
                item.takeIf { url != null || it.installedTheme(app, link) != null }
            }
            else -> null
        }
    }
}
