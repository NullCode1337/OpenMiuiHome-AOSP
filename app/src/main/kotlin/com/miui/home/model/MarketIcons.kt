package com.miui.home.model

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.FileObserver
import android.os.Process
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.miui.home.BuildConfig
import com.miui.home.HomeApplication
import java.io.File
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

internal data class MarketIconEntry(
    val id: String,
    val packageName: String,
    val fileName: String,
    val start: Long,
    val end: Long,
    val link: String,
    val linkStart: Long,
    val linkEnd: Long,
    val minimumVersion: Long,
) {
    fun showsIcon(time: Long) = fileName.isNotBlank() && time > start && time < end

    fun acceptsLink(time: Long, version: Long) =
        link.isNotBlank() && time > linkStart && time < linkEnd && version > minimumVersion

    companion object {
        fun parse(text: String): Map<String, MarketIconEntry> = buildMap {
            val entries = JSONObject(text).optJSONObject("customizeIconData")?.optJSONArray("data") ?: return@buildMap
            for (index in 0 until entries.length()) {
                val row = entries.optJSONObject(index) ?: continue
                val operation = row.optLong("operateId", -1)
                val pkg = row.optString("packageName")
                val name = row.optString("fileName")
                if (operation == -1L || pkg.isBlank() || name.isBlank() || name != File(name).name) continue
                val stamp = row.optLong("updateTime")
                put(pkg, MarketIconEntry(
                    "$operation:$stamp", pkg, name,
                    row.optLong("iconStartTimestamp"), row.optLong("iconEndTimestamp"),
                    row.optString("delayDeepLink"), row.optLong("dpStartTimestamp"), row.optLong("dpEndTimestamp"),
                    row.optLong("appMinVersion"),
                ))
            }
        }
    }
}

/** The system theme service owns the files. Home owns the one-shot launch state. */
internal class MarketIcons(private val app: HomeApplication) {
    private val directory = File("/data/system/theme/market")
    private val config = File(directory, "icon.config")
    private val enabled by lazy { BuildConfig.FLAVOR == "system" && !app.isLauncherTablet() && !foldableDevice }
    private val preferences by lazy {
        app.createDeviceProtectedStorageContext().getSharedPreferences("launcher_sharedpreference", Context.MODE_PRIVATE)
    }
    private val consumed by lazy {
        val saved = runCatching { JSONArray(preferences.getString(CONSUMED, "[]")) }.getOrElse { JSONArray() }
        (0 until saved.length()).mapNotNullTo(mutableSetOf()) { saved.optString(it).takeIf(String::isNotEmpty) }
    }
    private val platform by lazy {
        runCatching {
            Class.forName("miui.content.res.MarketIconCustomizer").getMethod(
                "getIcon", Context::class.java, String::class.java, String::class.java, Integer.TYPE,
                ApplicationInfo::class.java, java.lang.Boolean.TYPE,
            )
        }.getOrNull()
    }
    private var active by mutableStateOf<Map<String, MarketIconEntry>>(emptyMap())
    private var entries = emptyMap<String, MarketIconEntry>()
    private var modified = -1L
    private var watch: FileObserver? = null
    private var next: Job? = null

    fun refresh() {
        app.scope.launch { reload() }
    }

    private fun reload() {
        if (!enabled) return
        if (watch == null && directory.isDirectory) {
            watch = object : FileObserver(directory, CLOSE_WRITE or MOVED_TO or MOVED_FROM or DELETE or DELETE_SELF) {
                override fun onEvent(event: Int, path: String?) {
                    app.scope.launch {
                        if (event and DELETE_SELF != 0) watch = null
                        modified = -1
                        reload()
                    }
                }
            }.also(FileObserver::startWatching)
        }
        val stamp = config.lastModified()
        if (stamp != modified) {
            val parsed = runCatching {
                if (config.length() in 1..2_097_152) MarketIconEntry.parse(config.readText()) else emptyMap()
            }.onFailure { Log.w(TAG, "Market icon configuration unavailable", it) }.getOrNull() ?: return
            entries = parsed
            modified = stamp
        }
        val now = System.currentTimeMillis()
        val current = if (entries.isEmpty() || ThemeIcons.hasCustomIcons) emptyMap()
            else entries.filterValues { it.showsIcon(now) && File(directory, it.fileName).isFile }
        if (current != active) {
            app.apps.invalidate()
            active = current
        }
        if (entries.isNotEmpty()) synchronized(this) {
            if (consumed.retainAll(entries.values.map { it.id }.toSet())) saveConsumed()
        }
        next?.cancel()
        val change = entries.values.flatMap { listOf(it.start, it.end) }.filter { it > now }.minOrNull() ?: return
        next = app.scope.launch {
            delay(change - now + 1)
            reload()
        }
    }

    fun lookup(pkg: String): MarketIconEntry? = active[pkg]

    fun bitmap(entry: MarketIconEntry, info: LauncherActivityInfo): Bitmap? = runCatching {
        if (!entry.showsIcon(System.currentTimeMillis())) return null
        val file = File(directory, entry.fileName).canonicalFile
        if (file.parentFile != directory.canonicalFile || file.length() !in 1..4_194_304) return null
        val themed = platform?.invoke(null, app, entry.packageName, info.componentName.className,
            info.activityInfo.iconResource, info.applicationInfo, false) as? Drawable
        themed?.toIconBitmap() ?: BitmapFactory.decodeFile(file.path)
    }.onFailure { Log.w(TAG, "Cannot load market icon", it) }.getOrNull()

    @Synchronized
    fun consume(entry: AppEntry): Intent? {
        if (entry.user != Process.myUserHandle()) return null
        val rule = lookup(entry.packageName) ?: return null
        if (rule.link.isBlank() || rule.id in consumed) return null
        return runCatching {
            val installed = app.packageManager.getPackageInfo(entry.packageName, 0).longVersionCode
            val now = System.currentTimeMillis()
            if (!rule.showsIcon(now) || !rule.acceptsLink(now, installed)) return null
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(rule.link)).setPackage(entry.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            intent.takeIf { app.packageManager.resolveActivity(it, 0) != null }
        }.getOrNull()
    }

    @Synchronized
    fun markConsumed(entry: AppEntry) {
        val rule = lookup(entry.packageName) ?: return
        if (consumed.add(rule.id)) saveConsumed()
    }

    private fun saveConsumed() {
        preferences.edit().putString(CONSUMED, JSONArray(consumed).toString()).apply()
    }

    private companion object {
        const val CONSUMED = "market_customize_consumed_deeplink_ids"
        const val TAG = "HomeMarketIcons"
    }
}
