package com.miui.home.ui

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import com.miui.home.widget.launcherFlags
import android.view.View
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.core.graphics.drawable.toBitmap
import com.miui.home.BuildConfig
import com.miui.home.model.AppEntry
import com.miui.home.widget.homeSpan
import top.yukonga.miuix.kmp.basic.TextButton
import kotlin.math.roundToInt
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.shapes.RoundedRectangle
import com.miui.home.R
import com.miui.home.model.Gadget
import com.miui.home.model.HomeState
import com.miui.home.model.Item
import com.miui.home.model.ItemType
import com.miui.home.model.toIconBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun WidgetPicker(ui: Interactions, state: HomeState) {
    val filter = remember { ui.widgetFilter }
    DisposableEffect(ui) { onDispose { ui.widgetFilter = null } }
    if (filter != null) {
        WidgetDetails(ui, filter, state)
        return
    }
    val search = rememberTextFieldState()
    val query = search.text.toString()
    val pm = ui.activity.packageManager
    val providers by produceState<List<Pair<AppWidgetProviderInfo, String>>>(emptyList()) {
        value = withContext(Dispatchers.IO) {
            ui.activity.widgets.providers().filter {
                it.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_HIDE_FROM_PICKER == 0
            }.map { it to it.loadLabel(pm) }
        }
    }
    val displayed = providers.filter { (_, label) -> label.contains(query.trim(), ignoreCase = true) }
    val colors = MiuixTheme.colorScheme
    val page = ui.activePage
    val clock = stringResource(R.string.clock)
    val clear = stringResource(R.string.gadget_clear)
    val weather = stringResource(R.string.weather)
    fun addBuiltIn(item: Item) {
        ui.panel = Panel.NONE
        ui.home.scope.launch {
            runCatching {
                var id = -1L
                val saved = ui.home.change { current ->
                    if (current.mode != state.mode) return@change current
                    id = current.workspace.nextId
                    current.copy(workspace = current.workspace.add(item, page))
                }
                val added = saved.workspace.items.firstOrNull { it.id == id && it.onDesktop }
                if (added != null) ui.home.openPage.value = added.cell.screen
                else ui.home.toast(R.string.save_failed)
            }.onFailure { ui.home.toast(R.string.save_failed) }
        }
    }
    Sheet(stringResource(R.string.show_widgets), ui::back) {
        BasicTextField(search, lineLimits = TextFieldLineLimits.SingleLine, textStyle = TextStyle(color = colors.onSurface,
            fontSize = 16.sp), modifier = Modifier.fillMaxWidth().background(colors.surface, RoundedRectangle(24.dp))
            .padding(horizontal = 18.dp, vertical = 13.dp), decorator = { field ->
            Box {
                if (query.isBlank()) Text(stringResource(R.string.filter_widgets), color = colors.onSurfaceSecondary)
                field()
            }
        })
        Spacer(Modifier.height(12.dp))
        LazyColumn(Modifier.fillMaxWidth().fillMaxHeight(.7f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (clear.contains(query)) item {
                PreferencesGroup {
                    PreferenceRow(clear, "1 × 1") {
                        addBuiltIn(Item(0, clear, type = ItemType.GADGET, widgetId = Gadget.Clear.id))
                    }
                }
            }
            if (clock.contains(query)) item {
                PreferencesGroup {
                    for (gadget in listOf(Gadget.Clock, Gadget.TallClock)) {
                        val width = minOf(state.workspace.grid.columns, gadget.spanX)
                        PreferenceRow(clock, "$width × ${gadget.spanY}") {
                            addBuiltIn(Item(0, clock, type = ItemType.GADGET, widgetId = gadget.id,
                                spanX = width, spanY = gadget.spanY))
                        }
                    }
                }
            }
            if (weather.contains(query)) item {
                PreferencesGroup {
                    PreferenceRow(weather, "2 × 2") {
                        addBuiltIn(Item(0, weather, type = ItemType.WEATHER, spanX = 2, spanY = 2))
                    }
                }
            }
            items(displayed, key = { it.first.provider.flattenToString() + it.first.profile.toString() }) { (info, label) ->
                PreferencesGroup {
                    BasicComponent(title = label, startAction = { WidgetProviderIcon(info) },
                        summary = info.homeSpan(state.workspace.grid, ui.activity).let { "${it.first} × ${it.second}" },
                        onClick = {
                            ui.panel = Panel.NONE
                            ui.activity.widgets.bind(info, page)
                        })
                }
            }
        }
    }
}

@Composable
private fun WidgetProviderIcon(info: AppWidgetProviderInfo) {
    val context = LocalContext.current
    val density = androidx.compose.ui.platform.LocalConfiguration.current.densityDpi
    val image by produceState<Bitmap?>(null, info.provider, density) {
        value = withContext(Dispatchers.IO) {
            runCatching { info.loadIcon(context, density)?.toIconBitmap() }.getOrNull()
        }
    }
    Box(Modifier.size(48.dp), contentAlignment = Alignment.CenterStart) {
        image?.let { Image(it.asImageBitmap(), null, Modifier.size(36.dp)) }
    }
}

@Composable
private fun WidgetDetails(ui: Interactions, entry: AppEntry, state: HomeState) {
    val context = ui.activity
    val providers by produceState<List<AppWidgetProviderInfo>?>(null, entry, context.widgets.revision) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                AppWidgetManager.getInstance(context).getInstalledProvidersForPackage(entry.packageName, entry.user)
                    .filter { it.widgetCategory and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN != 0 }
                    .filter { it.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_HIDE_FROM_PICKER == 0 }
            }.getOrDefault(emptyList())
        }
    }
    fun openCatalog() {
        ui.panel = Panel.NONE
        if (!context.assistantWidgets.openPicker(entry.packageName, entry.title)) ui.home.toast(R.string.not_available)
    }
    val entries = providers ?: return
    if (entries.isEmpty()) {
        LaunchedEffect(entry) { openCatalog() }
        return
    }
    val pager = rememberPagerState { entries.size }
    val current = entries[pager.currentPage.coerceIn(entries.indices)]
    val colors = MiuixTheme.colorScheme
    val grid = state.workspace.grid
    val display = ui.geometry
    Sheet(entry.title, ui::back) {
        HorizontalPager(pager, key = { entries[it].provider }, modifier = Modifier.fillMaxWidth()) { page ->
            val info = entries[page]
            val (columns, rows) = info.homeSpan(grid, context)
            val sample = remember(info, columns, rows) {
                Item(0, "", type = ItemType.WIDGET, spanX = columns, spanY = rows, flags = info.launcherFlags(context))
            }
            val area = display.desktopBounds(sample, display.showLabel(sample))
            val width = area.width.roundToInt()
            val height = area.height.roundToInt()
            val label = remember(info) { info.loadLabel(context.packageManager) }
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().heightIn(max = 340.dp).height((display.size.height / display.density * .35f).dp),
                    contentAlignment = Alignment.Center) {
                    val preview by produceState<Bitmap?>(null, info, width, height) {
                        value = loadWidgetPreview(context, info, width, height)
                    }
                    val image = preview
                    if (image == null) WidgetProviderIcon(info)
                    else Image(image.asImageBitmap(), label, Modifier
                        .size((width / display.density).dp, (height / display.density).dp)
                        .clip(RoundedRectangle(22.dp)))
                }
                Text(stringResource(R.string.widget_dimensions, label, columns, rows), Modifier.padding(top = 12.dp),
                    fontSize = 15.sp, color = colors.onSurface)
            }
        }
        Row(Modifier.align(Alignment.CenterHorizontally).padding(vertical = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (entries.size > 1) repeat(entries.size) { page ->
                Spacer(Modifier.size(6.dp).graphicsLayer { alpha = if (page == pager.currentPage) .84f else .22f }
                    .background(colors.onSurface, com.kyant.capsule.ContinuousCapsule))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (BuildConfig.FLAVOR == "system") {
                TextButton(stringResource(R.string.more_widgets), ::openCatalog, Modifier.weight(1f))
            }
            TextButton(stringResource(R.string.add_to_home), {
                ui.panel = Panel.NONE
                context.widgets.bind(current, ui.activePage)
            }, Modifier.weight(1f))
        }
    }
}

private suspend fun loadWidgetPreview(
    context: android.content.Context,
    info: AppWidgetProviderInfo,
    width: Int,
    height: Int,
): Bitmap? {
    val category = AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN
    val remote = withContext(Dispatchers.IO) {
        runCatching {
            if (info.generatedPreviewCategories and category == 0) null
            else AppWidgetManager.getInstance(context).getWidgetPreview(info.provider, info.profile, category)
        }.getOrNull()
    } ?: run {
        val layout = when {
            info.previewLayout != 0 -> info.previewLayout
            info.previewImage != 0 -> 0
            else -> info.initialLayout
        }
        layout.takeIf { it != 0 }?.let { RemoteViews(info.provider.packageName, it) }
    }
    if (remote != null) {
        // Render the RemoteViews without allocating a host ID or forwarding its clicks.
        val bitmap = runCatching {
            val view = remote.apply(context, FrameLayout(context))
            view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, width, height)
            val scale = minOf(1f, 1024f / maxOf(width, height))
            val target = Bitmap.createBitmap((width * scale).roundToInt(), (height * scale).roundToInt(), Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(target)
            canvas.scale(scale, scale)
            view.draw(canvas)
            target
        }.getOrNull()
        if (bitmap != null) return bitmap
    }
    return withContext(Dispatchers.IO) {
        val density = context.resources.displayMetrics.densityDpi
        runCatching {
            val image = info.loadPreviewImage(context, density) ?: return@runCatching null
            val scale = minOf(1f, 1024f / maxOf(image.intrinsicWidth, image.intrinsicHeight))
            image.toBitmap((image.intrinsicWidth * scale).roundToInt(), (image.intrinsicHeight * scale).roundToInt())
        }.getOrNull()
    }
}
