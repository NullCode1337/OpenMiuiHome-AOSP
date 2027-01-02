package com.miui.home.ui

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kyant.capsule.ContinuousCapsule
import com.kyant.shapes.RoundedRectangle
import com.miui.home.R
import com.miui.home.home
import com.miui.home.launcher.RelayDevice
import com.miui.home.launcher.RelayTask
import com.miui.home.launcher.MirrorDesktop
import com.miui.home.launcher.PhonePin
import com.miui.home.launcher.phonePin
import com.miui.home.model.Catalog
import com.miui.home.model.HomeState
import com.miui.home.model.Item
import com.miui.home.model.Preference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.Computer
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.ScreenMirroring
import top.yukonga.miuix.kmp.icon.symbol.PadDevice
import top.yukonga.miuix.kmp.icon.symbol.PhoneIcon
import top.yukonga.miuix.kmp.symbol.Symbol
import top.yukonga.miuix.kmp.symbol.toImageVector
import kotlin.math.roundToInt

@Composable
internal fun visibleRelayTasks(state: HomeState, catalog: Catalog): List<RelayTask> {
    val tasks by LocalContext.current.home.relay.tasks.collectAsStateWithLifecycle()
    return remember(tasks, catalog, state.hidden) {
        val hidden = catalog.hidden(state)
        tasks.filterNot { task -> catalog.first(task.packageName)?.key?.key in hidden }
    }
}

@Composable
internal fun RelayDock(ui: Interactions, catalog: Catalog, metrics: Geometry, count: Int) {
    val side = metrics.dockIcon(count)
    val y = metrics.dockY
    metrics.mirror?.let { desktop ->
        val index = if (desktop.seat == 0) -1 else count + metrics.relayItems.size + metrics.recentDock.size
        val x = metrics.dockX(index, count)
        val rect = Rect(x - side / 2, y - side / 2, x + side / 2, y + side / 2)
        MirrorDockIcon(ui, desktop, Modifier.at(rect, metrics))
    }
    if (count > 0 && metrics.divider) {
        val center = (metrics.dockX(count, count) + metrics.dockX(count - 1, count)) / 2f
        val half = side * .29f
        val line = Rect(center, y - half, center + metrics.unit, y + half)
        Box(Modifier.at(line, metrics).background(LocalHomeInk.current.copy(.24f), ContinuousCapsule))
    }
    metrics.relayItems.forEachIndexed { index, task ->
        key(task.packageName, task.deviceId) {
            val x = metrics.dockX(count + index, count)
            val rect = Rect(x - side / 2, y - side / 2, x + side / 2, y + side / 2)
            val name = task.title + " " + stringResource(R.string.relay_from, task.deviceName)
            var menu by remember { mutableStateOf(false) }
            val canPin = task.supportsPin
            val modifier = Modifier.at(rect, metrics).semantics { contentDescription = name }
                .combinedClickable(onLongClick = if (canPin) ({ ui.haptic(); menu = true }) else null,
                    onClick = { ui.home.relay.transfer(task) })
            Box(modifier) {
                RelayIcon(task, catalog, (side / metrics.density).dp)
                if (menu && canPin) RelayMenu({ menu = false }) {
                    MenuRow(R.string.add_to_home, MiuixIcons.Symbol.Add.toImageVector(), LocalHomeInk.current) {
                        menu = false
                        ui.home.mirror.pin(task, ui.activePage)
                    }
                }
            }
        }
    }
}

@Composable
internal fun RelayBanner(state: HomeState, catalog: Catalog, grid: LazyGridState?, modifier: Modifier) {
    val active = visibleRelayTasks(state, catalog).firstOrNull()
    var previous by remember { mutableStateOf<RelayTask?>(null) }
    LaunchedEffect(active) { if (active != null) previous = active }
    val duration = (180 * state.durationScale).roundToInt().coerceAtLeast(0)
    val fade = tween<Float>(duration, easing = CubicBezierEasing(.39f, .575f, .565f, 1f))
    AnimatedVisibility(active != null, modifier, enter = fadeIn(fade), exit = fadeOut(fade)) {
        val task = active ?: previous ?: return@AnimatedVisibility
        key(task.deviceId, task.packageName) {
            BannerContent(task, catalog, grid, state.enabled(Preference.MEMORY), active != null)
        }
    }
}

@Composable
private fun BannerContent(task: RelayTask, catalog: Catalog, grid: LazyGridState?, memory: Boolean, active: Boolean) {
    val home = LocalContext.current.home
    val glass = LocalWorkspaceMaterial.current.glass
    val radius = 15.dp
    val start = if (memory) 59.dp else 0.dp
    val height = with(LocalDensity.current) { 70.dp.toPx() }
    val scrolledOut by remember(grid, height) {
        derivedStateOf { grid != null && (grid.firstVisibleItemIndex > 0 || grid.firstVisibleItemScrollOffset >= height) }
    }
    if (scrolledOut) return
    val banner = Modifier.windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility)
        .widthIn(max = 420.dp).fillMaxWidth().padding(top = start)
        .graphicsLayer {
            val scroll = (grid?.firstVisibleItemScrollOffset ?: 0).toFloat().coerceAtMost(height)
            alpha = 1f - scroll / height
            translationY = -scroll
        }
        .padding(horizontal = 17.dp, vertical = 10.dp).height(50.dp)
        .pressScale { if (active) home.relay.transfer(task) }
    val content: @Composable () -> Unit = {
        Row(Modifier.fillMaxSize().padding(horizontal = 8.5.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.5.dp)) {
            RelayIcon(task, catalog, 33.dp)
            Column(Modifier.weight(1f)) {
                Text(task.title, fontSize = 13.sp, lineHeight = 17.sp, color = Color.White, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(stringResource(R.string.relay_from, task.deviceName), fontSize = 11.sp, lineHeight = 15.sp,
                    color = Color.White.copy(.5f), fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    if (glass) WorkspaceGlass(banner, radius, token = recentsGlass) { content() }
    else Box(banner.background(Color(0x26FFFFFF), RoundedRectangle(radius))) { content() }
}

@Composable
private fun RelayIcon(task: RelayTask, catalog: Catalog, size: Dp, modifier: Modifier = Modifier) {
    val entry = catalog.first(task.packageName)
    val radius = size * (8f / 33f)
    Box(modifier.size(size)) {
        if (entry != null) AppIcon(entry, size, Modifier.clip(RoundedRectangle(radius))) else {
            val bitmap = task.icon ?: remoteIcon(task.iconUri)
            val image = Modifier.fillMaxSize().clip(RoundedRectangle(radius))
            if (bitmap == null) Box(image.background(Color.White.copy(.2f))) else {
                Image(bitmap.asImageBitmap(), null, image, contentScale = ContentScale.Crop)
            }
        }
        task.device.badge?.let { name ->
            val side = size * (17f / 33f)
            val overhang = size * (4.5f / 33f)
            val badge = Modifier.align(Alignment.BottomEnd).offset(overhang, overhang).size(side)
            Illustration("ic_relay_badge_$name.svg", badge, (side.value * 4).roundToInt()) {
                val symbol = when (task.device) {
                    RelayDevice.Computer -> MiuixIcons.Symbol.Computer
                    RelayDevice.Tablet -> MiuixIcons.Symbol.PadDevice
                    else -> MiuixIcons.Symbol.PhoneIcon
                }
                Symbol(symbol, null, badge.background(Color.White, ContinuousCapsule).padding(side * .17f),
                    tint = Color(0xFF232323))
            }
        }
    }
}

@Composable
private fun remoteIcon(address: String?): Bitmap? {
    if (address.isNullOrBlank()) return null
    val home = LocalContext.current.home
    return key(address) {
        produceState<Bitmap?>(null) {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    val uri = Uri.parse(address)
                    if (uri.scheme != "content") return@runCatching null
                    val authority = uri.authority ?: return@runCatching null
                    val owner = home.packageManager.resolveContentProvider(authority, 0) ?: return@runCatching null
                    if (owner.packageName != "com.milink.service" && owner.packageName != "com.xiaomi.mirror") return@runCatching null
                    if (owner.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM == 0) return@runCatching null
                    ImageDecoder.decodeBitmap(ImageDecoder.createSource(home.contentResolver, uri)) { decoder, info, _ ->
                        if (maxOf(info.size.width, info.size.height) > 256) decoder.setTargetSize(256, 256)
                    }
                }.getOrNull()
            }
        }.value
    }
}

private val disabledIcon = ColorFilter.colorMatrix(ColorMatrix().apply {
    setToSaturation(0f)
    for (row in 0..2) {
        for (col in 0..2) this[row, col] *= .5f
        this[row, 4] = 127.5f
    }
})

@Composable
internal fun PhonePinIcon(item: Item, size: Dp, modifier: Modifier) {
    val home = LocalContext.current.home
    val pin = remember(item.intent) { item.phonePin() }
    val desktop by home.mirror.desktop.collectAsStateWithLifecycle()
    val disabled = pin == null || !desktop.canLaunch(pin.deviceId)
    val icon = remoteIcon(pin?.iconUri)
    val catalog by home.catalog.collectAsStateWithLifecycle()
    Box(modifier.size(size).graphicsLayer { colorFilter = if (disabled) disabledIcon else null }) {
        if (icon == null) AppIcon(pin?.let { catalog.first(it.pkg) }, size)
        else Image(icon.asImageBitmap(), null, Modifier.fillMaxSize().clip(RoundedRectangle(size * .23f)))
        val badgeSize = size / 2.67f
        val badge = Modifier.align(Alignment.BottomStart).size(badgeSize)
        Illustration("pin_badge.svg", badge, (badgeSize.value * 4).roundToInt().coerceAtLeast(1)) {
            Symbol(MiuixIcons.Symbol.PhoneIcon, null,
                badge.background(Color.White, ContinuousCapsule).padding(badgeSize * .14f), tint = Color.Black)
        }
    }
}

@Composable
internal fun PhonePinTile(ui: Interactions, pin: PhonePin, ink: Color) {
    val item = remember(pin) { pin.item() }
    val metrics = ui.geometry
    var menu by remember { mutableStateOf(false) }
    val label = ui.launcherState.get(Preference.NO_WORD) != "all"
    Column(Modifier.fillMaxWidth().height((metrics.rowHeight / metrics.unit).dp)
        .combinedClickable(onLongClick = { ui.haptic(); menu = true }, onClick = { ui.home.mirror.launch(pin) }),
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally) {
        PhonePinIcon(item, (metrics.icon / metrics.unit).dp, Modifier)
        if (label) IconLabel(pin.title, metrics.text, color = ink)
        if (menu) RelayMenu({ menu = false }) {
            MenuRow(R.string.add_to_home, MiuixIcons.Symbol.Add.toImageVector(), LocalHomeInk.current) {
                menu = false
                if (ui.launcherState.workspace.items.any { it.phonePin()?.key == pin.key }) {
                    ui.home.toast(R.string.phone_pin_exists)
                } else ui.home.layout { it.add(item, ui.activePage) }
            }
            MenuRow(R.string.remove, MiuixIcons.Symbol.Delete.toImageVector(), LocalHomeInk.current) {
                menu = false
                ui.home.mirror.remove(listOf(pin))
            }
        }
    }
}

@Composable
private fun MirrorDockIcon(ui: Interactions, desktop: MirrorDesktop, modifier: Modifier) {
    var menu by remember { mutableStateOf(false) }
    val title = stringResource(R.string.phone_mirror)
    val icon = if (LocalHomeInk.current == Color.White) "dark" else "light"
    val disabled = desktop.blocked || desktop.devices.all { it.inCar }
    Box(modifier.semantics { contentDescription = title }.combinedClickable(
        onLongClick = { ui.haptic(); menu = true }, onClick = { ui.home.mirror.select(null) },
    )) {
        val image = Modifier.fillMaxSize().graphicsLayer { colorFilter = if (disabled) disabledIcon else null }
        Illustration("ic_dock_phone_${icon}_blur.svg", image) {
            Symbol(MiuixIcons.Symbol.ScreenMirroring, null, image, tint = LocalHomeInk.current)
        }
        if (menu) RelayMenu({ menu = false }) {
            val ink = LocalHomeInk.current
            for (device in desktop.devices) {
                Row(Modifier.fillMaxWidth().height(50.dp).pressScale {
                    menu = false
                    ui.home.mirror.select(device)
                }.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Illustration("ic_dock_mirror_shortcut_device.svg", Modifier.size(22.dp), 96) {
                        Symbol(MiuixIcons.Symbol.PhoneIcon, null, Modifier.size(22.dp), tint = ink)
                    }
                    val name = device.name.ifBlank { stringResource(R.string.unknown_device) }
                    Text(name, color = if (device.inCar) ink.copy(.5f) else ink, fontSize = 16.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (desktop.open) MenuRow(R.string.phone_mirror_exit, MiuixIcons.Symbol.Close1.toImageVector(), ink) {
                menu = false
                ui.home.mirror.exit()
            }
        }
    }
}

@Composable
private fun RelayMenu(dismiss: () -> Unit, content: @Composable () -> Unit) {
    val margin = with(LocalDensity.current) { 12.dp.roundToPx() }
    val position = remember(margin) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize,
            ): IntOffset {
                val left = anchorBounds.center.x - popupContentSize.width / 2
                val top = anchorBounds.top - popupContentSize.height - margin
                val y = if (top >= margin) top else anchorBounds.bottom + margin
                return IntOffset(left.coerceIn(margin, maxOf(margin, windowSize.width - popupContentSize.width - margin)),
                    y.coerceIn(margin, maxOf(margin, windowSize.height - popupContentSize.height - margin)))
            }
        }
    }
    Popup(position, dismiss, PopupProperties(focusable = true)) {
        Glass(Modifier.width(225.dp), opacity = .8f) {
            Column(Modifier.padding(vertical = 6.dp)) { content() }
        }
    }
}
