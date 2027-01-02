package com.miui.home.ui

import android.view.MotionEvent
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import com.miui.home.R
import com.miui.home.model.FolderStyle
import com.miui.home.model.HomeState
import com.miui.home.model.Item
import com.miui.home.model.ItemType
import com.miui.home.widget.WidgetSpans
import com.miui.home.widget.widgetSpans
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

/** The pointer remains relative to the original grip, including through direction reversals. */
@Stable
internal class CornerResize(
    val source: Item,
    private val original: HomeState,
    private val metrics: Geometry,
    private val limits: WidgetSpans? = null,
) {
    var preview by mutableStateOf(original.workspace)
        private set
    var stretch by mutableStateOf(Offset.Zero)
        private set
    private var target = source
    private val regular = source.type == ItemType.LARGE_FOLDER || source.type == ItemType.FOLDER_4X2_10

    private fun folderStyle(x: Float, y: Float): FolderStyle {
        // Four columns require two rows. The 4/10 and 9/18 previews form
        // separate families and keep their original density through a drag.
        val wide = if (target.spanX == 4) x > 2.9f else x >= 3.1f
        if (wide && metrics.grid.columns >= 4) return if (regular) FolderStyle.Ten else FolderStyle.Eighteen
        val twoColumns = if (target.spanX > 1) x > 1.4f else x >= 1.6f
        val twoRows = if (target.spanY > 1) y > 1.4f else y >= 1.6f
        return when {
            !twoColumns && !twoRows -> FolderStyle.Small
            !twoColumns -> FolderStyle.Tall
            !twoRows -> FolderStyle.Wide
            regular -> FolderStyle.Large
            else -> FolderStyle.Dense
        }
    }

    private fun span(raw: Float, current: Int, range: IntRange): Int =
        if (abs(raw - current) <= .66f || range.first == range.last) current
        else raw.roundToInt().coerceIn(range)

    fun move(delta: Offset): Boolean {
        val dx = delta.x / metrics.editScale
        val dy = delta.y / metrics.editScale
        val x = source.spanX + dx / metrics.cellWidth
        val y = source.spanY + dy / metrics.rowHeight
        val style = if (source.isFolder) folderStyle(x, y) else null
        val columns = style?.spanX ?: span(x, target.spanX, requireNotNull(limits).horizontal)
        val rows = style?.spanY ?: span(y, target.spanY, requireNotNull(limits).vertical)
        val changed = target.spanX != columns || target.spanY != rows
        if (changed) {
            preview = if (columns == source.spanX && rows == source.spanY) original.workspace
                else original.workspace.resize(source.id, columns, rows, style?.type)
            target = preview.items.first { it.id == source.id }
        }
        val bounds = metrics.desktopBounds(target, metrics.showLabel(target))
        fun pull(distance: Float, side: Float, blocked: Boolean): Float {
            val elastic = if (blocked) .07f else .20f
            return (distance * elastic / side.coerceAtLeast(1f)).coerceIn(-.28f, .30f)
        }
        stretch = Offset(
            pull(dx - (columns - source.spanX) * metrics.cellWidth, bounds.width,
                columns == metrics.grid.columns && x > columns),
            pull(dy - (rows - source.spanY) * metrics.rowHeight, bounds.height,
                source.isFolder && rows == 2 && y > rows),
        )
        return changed
    }

    fun release() {
        stretch = Offset.Zero
    }

    fun commit(current: HomeState): HomeState {
        val latest = current.workspace
        if (current.mode != original.mode || latest.grid != original.workspace.grid ||
            latest.items.none { it == source } || preview === original.workspace) return current
        val updated = if (latest === original.workspace) preview
            else latest.resize(source.id, target.spanX, target.spanY, target.type)
        return current.copy(workspace = updated)
    }
}

internal fun Interactions.cornerAt(point: Offset): CornerResize? {
    if (!editing || folderId != null || drag != null || resizing != null) return null
    val state = launcherState
    val reach = 15f * geometry.density
    for (item in state.workspace.items) {
        if (!item.onDesktop || item.cell.screen != activePage || !item.isFolder && item.type != ItemType.WIDGET) continue
        val grip = currentBounds(item.id)?.bottomRight ?: continue
        val distance = grip - point
        if (distance.x !in -reach..2f * reach || distance.y !in -reach..2f * reach) continue
        if (item.isFolder) return if (tablet) null else CornerResize(item, state, geometry)
        val provider = activity.widgets.info(item)?.takeIf { it.resizeMode != 0 } ?: continue
        return CornerResize(item, state, geometry, provider.widgetSpans(state.workspace.grid, activity))
    }
    return null
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
internal suspend fun AwaitPointerEventScope.resizeItem(
    ui: Interactions, resize: CornerResize, down: PointerInputChange, direction: Float,
) {
    down.consume()
    ui.resizing = resize
    var released = false
    try {
        while (ui.resizing === resize) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            event.changes.forEach { it.consume() }
            if (event.motionEvent?.actionMasked == MotionEvent.ACTION_CANCEL) {
                // A folder commits the last accepted footprint when the input
                // channel is taken over, the same as a release at that point.
                released = resize.source.isFolder
                break
            }
            val change = event.changes.singleOrNull { it.id == down.id } ?: break
            val delta = change.position - down.position
            if (resize.move(Offset(delta.x * direction, delta.y))) ui.haptic()
            if (!change.pressed) {
                released = true
                break
            }
        }
    } finally {
        resize.release()
        if (ui.resizing === resize) {
            if (!released || resize.preview === ui.launcherState.workspace) ui.resizing = null
            else ui.home.scope.launch {
                val saved = runCatching { ui.home.change(resize::commit) }
                withContext(Dispatchers.Main.immediate) {
                    if (ui.resizing === resize) ui.resizing = null
                    if (saved.isFailure) ui.home.toast(R.string.save_failed)
                }
            }
        }
    }
}
