package com.miui.home.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.miui.home.R
import com.miui.home.launcher.compressed
import com.miui.home.model.Item
import com.miui.home.model.ItemType
import com.miui.home.model.Workspace
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.symbol.Symbol

@Suppress("DEPRECATION")
@Composable
internal fun QuickCallActions(ui: Interactions, space: Workspace, metrics: Geometry) {
    val ink = LocalHomeInk.current
    val unit = metrics.unit / metrics.density
    val top = metrics.top + metrics.rowHeight
    Box(Modifier.fillMaxWidth().offset { IntOffset(0, (top - metrics.unit * 39f).roundToInt()) },
        contentAlignment = Alignment.Center) {
        Text(stringResource(R.string.quick_call), color = ink, fontSize = 18.sp, lineHeight = 24.sp)
    }
    val home = ui.home
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val data = result.data ?: return@rememberLauncherForActivityResult
        val target = data.getParcelableExtra(Intent.EXTRA_SHORTCUT_INTENT, Intent::class.java)
            ?: return@rememberLauncherForActivityResult
        val name = data.getStringExtra(Intent.EXTRA_SHORTCUT_NAME)?.take(80)
            ?: return@rememberLauncherForActivityResult
        val image = data.getParcelableExtra(Intent.EXTRA_SHORTCUT_ICON, Bitmap::class.java)
        home.edit { state ->
            val layout = state.workspace
            val cell = layout.quickCallSlot() ?: return@edit state
            if (!state.simple) return@edit state
            val intent = target.toUri(0)
            if (layout.items.any { it.onDesktop && it.cell.screen == cell.screen && it.intent == intent }) return@edit state
            val item = Item(layout.nextId, name, intent, ItemType.SHORTCUT, cell, icon = image?.compressed())
            state.copy(workspace = layout.copy(items = layout.items + item))
        }
    }
    val cell = space.quickCallSlot() ?: return
    if (ui.draggingId != null) return
    val rect = metrics.desktopBounds(Item(0, "", cell = cell), label = true)
    val size = (metrics.icon / metrics.density).dp
    Column(Modifier.offset {
        IntOffset((rect.center.x - metrics.cellWidth * .5f).roundToInt(), rect.top.roundToInt())
    }.width((metrics.cellWidth / metrics.density).dp).pressScale {
        val request = Intent(Intent.ACTION_CREATE_SHORTCUT)
            .setClassName("com.android.contacts", "com.android.contacts.ContactShortcut")
        runCatching { picker.launch(request) }.onFailure { home.toast(R.string.not_available) }
    }, horizontalAlignment = Alignment.CenterHorizontally) {
        Illustration("add_contacts_icon.svg", Modifier.size(size), metrics.icon.roundToInt()) {
            Glass(Modifier.size(size), size * .255f) {
                Symbol(MiuixIcons.Symbol.Add, null, Modifier.align(Alignment.Center).size(size * .5f), tint = ink)
            }
        }
        IconLabel(stringResource(R.string.quick_call_add), metrics.text, Modifier.padding(top = (3 * unit).dp))
    }
}
