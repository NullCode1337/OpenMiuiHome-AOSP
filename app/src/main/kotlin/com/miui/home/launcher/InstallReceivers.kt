package com.miui.home.launcher

import android.app.AppOpsManager
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Process
import android.util.Log
import androidx.core.content.getSystemService
import com.miui.home.BuildConfig
import com.miui.home.HomeApplication
import com.miui.home.home
import com.miui.home.model.Cell
import com.miui.home.model.Item
import com.miui.home.model.ItemType
import com.miui.home.model.parsedIntent
import com.miui.home.widget.bindingOptions
import com.miui.home.widget.homeSpan
import com.miui.home.widget.launcherFlags
import kotlinx.coroutines.launch

abstract class InstallReceiver : BroadcastReceiver() {
    final override fun onReceive(context: Context, intent: Intent) {
        val sender = sentFromPackage
        val uid = sentFromUid
        val result = goAsync()
        context.home.scope.launch {
            try {
                val system = uid == Process.SYSTEM_UID || uid == Process.myUid() ||
                    (uid >= 0 && context.packageManager.checkSignatures(uid, Process.SYSTEM_UID) == PackageManager.SIGNATURE_MATCH)
                val from = sender ?: if (uid >= 0) context.packageManager.getPackagesForUid(uid)?.singleOrNull()
                    else platformSender(context, intent)
                if (BuildConfig.DEBUG) Log.d("HomeInstall", "Delivery ${intent.action} shared=${sender != null} uid=${uid >= 0} verified=${from != null}")
                if (system || from != null) receive(context.home, intent, if (system) null else from)
            } catch (exception: Exception) {
                Log.w("OpenHome", "Cannot apply launcher request", exception)
            } finally {
                result.finish()
            }
        }
    }

    // A PendingIntent does not necessarily opt into Android's shared sender identity.
    // HyperOS records its sender in the framework Intent, independently of the extras.
    private fun platformSender(context: Context, request: Intent): String? {
        if (BuildConfig.FLAVOR != "system") return null
        val sender = runCatching { Intent::class.java.getMethod("getSender").invoke(request) as? String }
            .getOrNull()?.takeIf(String::isNotBlank) ?: return null
        val app = context.packageManager.getApplicationInfo(sender, 0)
        val ops = context.getSystemService<AppOpsManager>() ?: return null
        val allowed = ops.noteOpNoThrow("MIUI:10017", app.uid, sender, null, null)
        return sender.takeIf { allowed == AppOpsManager.MODE_ALLOWED }
    }

    abstract fun receive(app: HomeApplication, request: Intent, sender: String?)
}

@Suppress("DEPRECATION")
class InstallShortcutReceiver : InstallReceiver() {
    override fun receive(app: HomeApplication, request: Intent, sender: String?) {
        if (request.action != "com.android.launcher.action.INSTALL_SHORTCUT") return
        val target = request.getParcelableExtra(Intent.EXTRA_SHORTCUT_INTENT, Intent::class.java) ?: return
        val component = target.resolveActivity(app.packageManager) ?: return
        if (sender != null && component.packageName != sender) return
        if (!app.packageManager.getActivityInfo(component, 0).exported) return
        target.component = component
        target.selector = null
        target.clipData = null
        target.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
        val name = request.getStringExtra(Intent.EXTRA_SHORTCUT_NAME)?.take(80) ?: return
        val icon = request.getParcelableExtra(Intent.EXTRA_SHORTCUT_ICON, Bitmap::class.java)
        val item = Item(0, name, target.toUri(0), ItemType.SHORTCUT, icon = icon?.compressed())
        app.change { state ->
            val duplicate = state.workspace.items.any { it.type == item.type && it.intent == item.intent }
            if (duplicate) return@change state
            val page = app.activeScreen.value.takeIf { it in state.workspace.screens } ?: state.workspace.defaultScreen
            var layout = state.workspace.add(item, page)
            val folder = when (request.getStringExtra("folder_position")) {
                "sysapp_tool" -> "default_folder_title_tools"
                "sysapp_recommend" -> "recommend"
                else -> null
            }
            val id = folder?.let { suffix -> layout.items.find { it.isFolder && it.title.contains(suffix) }?.id }
            if (id != null) layout = layout.move(state.workspace.nextId, Cell(-1, Int.MAX_VALUE, 0, id))
            state.copy(workspace = layout)
        }
    }
}

@Suppress("DEPRECATION")
class UninstallShortcutReceiver : InstallReceiver() {
    override fun receive(app: HomeApplication, request: Intent, sender: String?) {
        if (request.action !in setOf("${app.packageName}.launcher.action.UNINSTALL_SHORTCUT",
                "com.android.launcher.action.UNINSTALL_SHORTCUT")) return
        val target = request.getParcelableExtra(Intent.EXTRA_SHORTCUT_INTENT, Intent::class.java) ?: return
        val owner = target.resolveActivity(app.packageManager) ?: return
        target.component = owner
        if (sender != null && sender != owner.packageName) return
        val title = request.getStringExtra(Intent.EXTRA_SHORTCUT_NAME)
        app.change { state ->
            val removed = state.workspace.items.filter { item ->
                item.type == ItemType.SHORTCUT && (title == null || title == item.title) &&
                    item.parsedIntent()?.filterEquals(target) == true
            }.mapTo(mutableSetOf()) { it.id }
            if (removed.isEmpty()) state else state.copy(workspace = state.workspace.remove(removed, false))
        }
    }
}

private const val PROVIDER = "miui.intent.extra.provider_component_name"

class InstallWidgetReceiver : InstallReceiver() {
    override fun receive(app: HomeApplication, request: Intent, sender: String?) {
        if (request.action != "${app.packageName}.launcher.action.INSTALL_WIDGET") return
        val component = request.getParcelableExtra(PROVIDER, ComponentName::class.java) ?: return
        if (sender != null && sender != component.packageName && sender != "com.miui.personalassistant") return
        val manager = app.getSystemService<AppWidgetManager>() ?: return
        val info = manager.installedProviders.firstOrNull { it.provider == component } ?: return
        if (app.load().simple || app.load().workspace.items.any {
                it.provider?.let(ComponentName::unflattenFromString) == component
            }) return
        val id = app.widgetHost.allocateAppWidgetId()
        try {
            if (!manager.bindAppWidgetIdIfAllowed(id, info.profile, component, info.bindingOptions(app))) return
            val saved = app.change { state ->
                val space = state.workspace
                if (state.simple || space.items.any { it.provider?.let(ComponentName::unflattenFromString) == component }) {
                    return@change state
                }
                val (columns, rows) = info.homeSpan(space.grid, app)
                val screen = request.getLongExtra("screenId", -1L).takeIf { it in space.screens } ?: space.defaultScreen
                val item = Item(space.nextId, info.loadLabel(app.packageManager),
                    Intent().putExtra("status", 1).toUri(Intent.URI_INTENT_SCHEME), ItemType.WIDGET,
                    cell = Cell(screen, request.getIntExtra("cellX", -1), request.getIntExtra("cellY", -1)),
                    spanX = columns, spanY = rows,
                    widgetId = id, provider = component.flattenToString(), profile = app.apps.serial(info.profile),
                    flags = info.launcherFlags(app),
                    attributes = mapOf("originWidgetId" to id.toString(), "widgetConfigSpanX" to columns.toString(),
                        "widgetConfigSpanY" to rows.toString()))
                val next = if (request.hasExtra("screenId") || request.hasExtra("cellX") || request.hasExtra("cellY")) {
                    space.copy(items = space.items + item).arrange()
                } else space.appendItem(item)
                state.copy(workspace = next)
            }
            if (!saved.ownsWidget(id)) return
            val result = request.getParcelableExtra("miui.intent.extra.result_receiver_component_name",
                ComponentName::class.java) ?: return
            if (sender != null && result.packageName != sender) return
            app.sendBroadcast(Intent("miui.intent.action.BIND_WIDGET_COMPLETED").setComponent(result)
                .putExtra("miui.intent.extra.bind_widget_result", longArrayOf(request.getLongExtra(Intent.EXTRA_UID, -1L), id.toLong())))
        } finally {
            app.releaseUnusedWidget(id)
        }
    }
}

class UninstallWidgetReceiver : InstallReceiver() {
    override fun receive(app: HomeApplication, request: Intent, sender: String?) {
        if (request.action != "${app.packageName}.launcher.action.UNINSTALL_WIDGET") return
        val component = request.getParcelableExtra(PROVIDER, ComponentName::class.java) ?: return
        if (sender != null && component.packageName != sender) return
        app.removeWidgets(component, app.apps.serial(android.os.Process.myUserHandle()))
    }
}
