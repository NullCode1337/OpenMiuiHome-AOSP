package com.miui.home.launcher

import android.appwidget.AppWidgetManager
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.getSystemService
import com.miui.home.R
import com.miui.home.home
import com.miui.home.model.Item
import com.miui.home.model.ItemType
import com.miui.home.ui.HomeTheme
import com.miui.home.ui.Sheet
import com.miui.home.widget.WidgetController
import com.miui.home.widget.homeSpan
import com.miui.home.widget.launcherFlags
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.TextButton

class AddItemActivity : ComponentActivity() {
    private var accepting by mutableStateOf(false)
    private lateinit var request: LauncherApps.PinItemRequest
    private val widgets = WidgetController(this) { id ->
        if (id == null) finish() else accept(id)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        widgets.restore(savedInstanceState)
        accepting = widgets.binding
        val pin = getSystemService<LauncherApps>()?.getPinItemRequest(intent)
        if (pin == null || !pin.isValid) {
            finish()
            return
        }
        request = pin
        val title = when (request.requestType) {
            LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT -> request.shortcutInfo?.shortLabel?.toString()
            LauncherApps.PinItemRequest.REQUEST_TYPE_APPWIDGET -> request.getAppWidgetProviderInfo(this)?.loadLabel(packageManager)
            else -> null
        }
        if (title == null) {
            finish()
            return
        }
        setContent {
            HomeTheme {
                Sheet(title, { if (!accepting) finish() }) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TextButton(stringResource(R.string.cancel), ::finish, Modifier.weight(1f), enabled = !accepting)
                        TextButton(stringResource(R.string.pin_title), {
                            accepting = true
                            val widget = request.getAppWidgetProviderInfo(this@AddItemActivity)
                            if (widget == null) accept(-1) else widgets.bind(widget, home.activeScreen.value)
                        }, Modifier.weight(1f), enabled = !accepting)
                    }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        widgets.save(outState)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        if (isFinishing) widgets.cancel()
        super.onDestroy()
    }

    private fun accept(id: Int) {
        home.scope.launch {
            val accepted = try {
                runCatching { saveItem(id) }.getOrDefault(false)
            } finally {
                home.releaseUnusedWidget(id)
            }
            withContext(Dispatchers.Main) {
                if (accepted) setResult(RESULT_OK) else home.toast(R.string.not_available)
                finish()
            }
        }
    }

    private fun saveItem(allocated: Int): Boolean {
        if (!request.isValid) return false
        val shortcut = if (request.requestType == LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT) request.shortcutInfo else null
        val widget = if (shortcut == null) request.getAppWidgetProviderInfo(this) else null
        if (widget != null && allocated <= 0) return false
        var saved = false
        val span = widget?.homeSpan(home.load().workspace.grid, this)
        val item = when {
            shortcut != null -> home.pinnedShortcuts.item(shortcut)
            widget != null && span != null -> Item(
                0, widget.loadLabel(packageManager), type = ItemType.WIDGET, widgetId = allocated,
                provider = widget.provider.flattenToString(), profile = home.apps.serial(widget.profile),
                spanX = span.first, spanY = span.second, flags = widget.launcherFlags(this)
            )
            else -> return false
        }
        val params = if (allocated >= 0) Bundle().apply {
            putInt(AppWidgetManager.EXTRA_APPWIDGET_ID, allocated)
        } else null
        home.change { state ->
            if (!request.isValid || !request.accept(params)) state else {
                saved = true
                if (shortcut != null && home.pinnedShortcuts.contains(state, item)) state
                else state.copy(workspace = state.workspace.add(item, home.activeScreen.value))
            }
        }
        return saved
    }
}

fun Bitmap.compressed(): ByteArray = ByteArrayOutputStream().use { output ->
    compress(Bitmap.CompressFormat.PNG, 100, output)
    output.toByteArray()
}
