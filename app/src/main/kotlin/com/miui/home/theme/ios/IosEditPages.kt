package com.miui.home.theme.ios

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.kyant.capsule.ContinuousCapsule
import com.kyant.capsule.ContinuousRoundedRectangle
import com.miui.home.HomeHaptics
import com.miui.home.R
import com.miui.home.model.Catalog
import com.miui.home.model.HomeState
import com.miui.home.ui.Geometry
import com.miui.home.ui.Interactions
import com.miui.home.ui.PageContents
import com.miui.home.ui.Panel
import io.github.neoruaa.glasmio.glass.LocalGlassBackdrop
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonLayout
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonRole
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonSpec
import io.github.neoruaa.glasmio.ui.GlasmioAlertDialog
import kotlin.math.ceil

// Exact SBHPageManagementCheckbox / SBHPageManagementCellView constants from iOS 27.2 (24B8117).
internal const val IOS_PAGE_CHECKBOX_DIAMETER_DP = 36f
internal const val IOS_PAGE_CHECKBOX_MARGIN_DP = 12f
internal const val IOS_PAGE_HIDDEN_ALPHA = 0.5f

// Matches SBHIconEditingSettings defaultSpringDampingRatio = 0.85, settling ~0.67 s.
internal val IosPageManagementSpring = spring<Float>(
    dampingRatio = 0.85f,
    stiffness = 224f,
    visibilityThreshold = 0.001f,
)

internal data class IosPageGridLayout(
    val columns: Int,
    val cardScale: Float,
    val horizontalSpacingDp: Float,
    val verticalSpacingDp: Float,
    val cornerRadiusDp: Float,
)

/**
 * Matches `SBRootFolderViewPageManagementLayoutManager` / `configureRootFolderConfiguration:forScreenType:layoutOptions:`
 * layout configurations for 1, 2, 3-4, 5-6, and 7+ pages on phones and iPads.
 */
internal fun iosPageGridLayout(pageCount: Int, widthDp: Float, tablet: Boolean): IosPageGridLayout {
    val compact = !tablet && widthDp < 380f
    val large = !tablet && widthDp >= 418f
    return when {
        pageCount <= 1 -> IosPageGridLayout(
            columns = 1,
            cardScale = if (tablet) 0.48f else 0.45f,
            horizontalSpacingDp = 0f,
            verticalSpacingDp = 24f,
            cornerRadiusDp = 28f,
        )
        pageCount == 2 -> IosPageGridLayout(
            columns = 2,
            cardScale = if (tablet) 0.35f else 0.34f,
            horizontalSpacingDp = when {
                tablet -> 44f
                large -> 42f
                compact -> 28f
                else -> 36f
            },
            verticalSpacingDp = 28f,
            cornerRadiusDp = 24f,
        )
        pageCount <= 4 -> IosPageGridLayout(
            columns = 2,
            cardScale = if (tablet) 0.35f else 0.34f,
            horizontalSpacingDp = when {
                tablet -> 42f
                large -> 36f
                compact -> 24f
                else -> 32f
            },
            verticalSpacingDp = if (large) 34f else 28f,
            cornerRadiusDp = 24f,
        )
        pageCount <= 6 -> IosPageGridLayout(
            columns = 3,
            cardScale = if (tablet) 0.24f else 0.25f,
            horizontalSpacingDp = when {
                tablet -> 32f
                large -> 24f
                compact -> 16f
                else -> 20f
            },
            verticalSpacingDp = 24f,
            cornerRadiusDp = 18f,
        )
        else -> IosPageGridLayout(
            columns = 3,
            cardScale = if (tablet) 0.24f else 0.25f,
            horizontalSpacingDp = when {
                tablet -> 28f
                large -> 20f
                compact -> 14f
                else -> 16f
            },
            verticalSpacingDp = 20f,
            cornerRadiusDp = 18f,
        )
    }
}

/**
 * Analytical page-management grid geometry so both the full-screen `HorizontalPager` and the
 * `IosEditPages` grid share exact sub-pixel card bounds on frame 0 for continuous enter/exit zoom.
 */
internal class IosPageGridGeometry(
    pageCount: Int,
    metrics: Geometry,
    val rtl: Boolean,
) {
    val density = metrics.density
    val unit = metrics.unit / density
    val widthPx = metrics.size.width.coerceAtLeast(1).toFloat()
    val heightPx = metrics.size.height.coerceAtLeast(1).toFloat()
    val widthDp = widthPx / density
    val heightDp = heightPx / density
    val layout = iosPageGridLayout(pageCount, widthDp, metrics.tablet)
    val cardAspect = (widthDp / (heightDp * 0.80f).coerceAtLeast(1f)).coerceIn(0.48f, 1.45f)
    val topBarInsetDp = metrics.status / density + 58f * unit
    val bottomInsetDp = metrics.navigation / density + 28f

    val cardWidthDp: Float
    val cardHeightDp: Float
    val gridHorizontalPaddingDp: Float
    val gridTopPaddingDp: Float
    val cellHeightDp: Float

    init {
        val maxGridWidth = (widthDp - 44f).coerceAtLeast(120f)
        val totalGaps = layout.horizontalSpacingDp * (layout.columns - 1)
        val maxPerColumn = ((maxGridWidth - totalGaps) / layout.columns).coerceAtLeast(72f)
        cardWidthDp = minOf(widthDp * layout.cardScale, maxPerColumn)
        cardHeightDp = cardWidthDp / cardAspect
        val contentWidth = cardWidthDp * layout.columns + totalGaps
        gridHorizontalPaddingDp = ((widthDp - contentWidth) * 0.5f).coerceAtLeast(20f)
        cellHeightDp = cardHeightDp + IOS_PAGE_CHECKBOX_MARGIN_DP + IOS_PAGE_CHECKBOX_DIAMETER_DP
        val rows = ceil(pageCount.coerceAtLeast(1).toFloat() / layout.columns).toInt().coerceAtLeast(1)
        val totalContentHeight = rows * cellHeightDp + (rows - 1) * layout.verticalSpacingDp
        val availableHeight = (heightDp - topBarInsetDp - bottomInsetDp).coerceAtLeast(cellHeightDp)
        gridTopPaddingDp = if (pageCount <= 6) {
            ((availableHeight - totalContentHeight) * 0.45f).coerceAtLeast(12f)
        } else 12f
    }

    val cardWidthPx get() = cardWidthDp * density
    val cardHeightPx get() = cardHeightDp * density
    val activeScale get() = (cardWidthPx / widthPx).coerceIn(0.18f, 0.9f)

    fun cardRect(index: Int): Rect {
        val clamped = index.coerceAtLeast(0)
        val rawCol = clamped % layout.columns
        val col = if (rtl) layout.columns - 1 - rawCol else rawCol
        val row = clamped / layout.columns
        val leftDp = gridHorizontalPaddingDp + col * (cardWidthDp + layout.horizontalSpacingDp)
        val topDp = topBarInsetDp + gridTopPaddingDp + row * (cellHeightDp + layout.verticalSpacingDp)
        return Rect(
            left = leftDp * density,
            top = topDp * density,
            right = (leftDp + cardWidthDp) * density,
            bottom = (topDp + cardHeightDp) * density,
        )
    }
}

/**
 * iOS 27.2 Home Screen Edit Pages overview (`SBRootFolderViewPageManagementLayoutManager`,
 * `SBHPageManagementCellView`, `SBHPageManagementCheckbox`).
 *
 * Continuously zooms from the live full-screen active page into its exact Clear Liquid Glass card
 * on enter, and reverses smoothly from whichever card the user taps (or the active card on Done)
 * back to full screen on exit.
 */
@Composable
internal fun IosEditPages(
    ui: Interactions,
    state: HomeState,
    catalog: Catalog,
    gridGeometry: IosPageGridGeometry,
    anchorScreenId: Long,
    progress: () -> Float,
    interactive: Boolean,
    onPick: (Long) -> Unit,
) {
    val space = state.workspace
    val hiddenPages = remember(space.screens, state.preferences, state.layoutKey) { state.iosHiddenPages() }
    val visibleCount = (space.screens.size - hiddenPages.size).coerceAtLeast(1)
    val gridLayout = gridGeometry.layout

    val gridState = rememberLazyGridState()
    var draggedId by remember { mutableStateOf<Long?>(null) }
    var dragDelta by remember { mutableStateOf(Offset.Zero) }
    var dragTarget by remember { mutableIntStateOf(-1) }
    var pendingDeleteId by remember { mutableStateOf<Long?>(null) }

    val displayScreens = remember(space.screens, draggedId, dragTarget) {
        val moving = draggedId
        if (moving == null || dragTarget !in space.screens.indices) space.screens
        else space.reorderScreen(moving, dragTarget).screens
    }

    val anchorIndex = displayScreens.indexOf(anchorScreenId).coerceAtLeast(0)
    val anchorRect = remember(gridGeometry, anchorIndex) { gridGeometry.cardRect(anchorIndex) }
    val cardShape = remember(gridLayout.cornerRadiusDp) {
        ContinuousRoundedRectangle(gridLayout.cornerRadiusDp.dp)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (interactive) Modifier.clickable(interactionSource = null, indication = null) {
                    ui.panel = Panel.NONE
                } else Modifier,
            ),
    ) {
        // Unified camera-zoom transform locked to the active page's card rect so every frame
        // matches the zooming HorizontalPager sub-pixel for sub-pixel on both enter and exit.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val p = progress().coerceIn(0f, 1.08f)
                    val targetScale = gridGeometry.activeScale
                    val fullToCard = (1f + (targetScale - 1f) * p).coerceAtLeast(0.08f)
                    val gridScale = fullToCard / targetScale
                    val cx = size.width * 0.5f
                    val cy = size.height * 0.5f
                    transformOrigin = TransformOrigin(
                        pivotFractionX = (anchorRect.center.x / size.width.coerceAtLeast(1f)).coerceIn(0f, 1f),
                        pivotFractionY = (anchorRect.center.y / size.height.coerceAtLeast(1f)).coerceIn(0f, 1f),
                    )
                    scaleX = gridScale
                    scaleY = gridScale
                    translationX = (cx - anchorRect.center.x) * (1f - p)
                    translationY = (cy - anchorRect.center.y) * (1f - p)
                    alpha = ((p - 0.08f) / 0.34f).coerceIn(0f, 1f)
                }
                .padding(top = gridGeometry.topBarInsetDp.dp, bottom = gridGeometry.bottomInsetDp.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(gridLayout.columns),
                state = gridState,
                modifier = Modifier.fillMaxSize(),
                userScrollEnabled = interactive && space.screens.size > 6,
                contentPadding = PaddingValues(
                    start = gridGeometry.gridHorizontalPaddingDp.dp,
                    end = gridGeometry.gridHorizontalPaddingDp.dp,
                    top = gridGeometry.gridTopPaddingDp.dp,
                    bottom = 24.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(gridLayout.horizontalSpacingDp.dp),
                verticalArrangement = Arrangement.spacedBy(gridLayout.verticalSpacingDp.dp),
            ) {
                itemsIndexed(displayScreens, key = { _, id -> id }) { index, screenId ->
                    val isHidden = screenId in hiddenPages
                    val dragging = draggedId == screenId
                    val canHide = !isHidden && visibleCount > 1 && !state.locked
                    val canShow = isHidden && !state.locked
                    val cardAlpha by animateFloatAsState(
                        targetValue = if (isHidden) IOS_PAGE_HIDDEN_ALPHA else 1f,
                        animationSpec = tween(300),
                        label = "Page card hidden alpha",
                    )
                    val dragScale by animateFloatAsState(
                        targetValue = if (dragging) 1.05f else 1f,
                        animationSpec = spring(dampingRatio = 0.82f, stiffness = 480f),
                        label = "Page card drag scale",
                    )
                    val closeProgress by animateFloatAsState(
                        targetValue = if (isHidden && !state.locked && space.screens.size > 1) 1f else 0f,
                        animationSpec = tween(200),
                        label = "Hidden page close badge",
                    )
                    val itemPosition = if (dragging) Modifier else Modifier.animateItem()
                    val pageLabel = stringResource(R.string.edit_page, index + 1)

                    Column(
                        modifier = itemPosition
                            .zIndex(if (dragging) 2f else 0f)
                            .graphicsLayer {
                                if (dragging) {
                                    translationX = dragDelta.x
                                    translationY = dragDelta.y
                                }
                                scaleX = dragScale
                                scaleY = dragScale
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(gridGeometry.cardWidthDp.dp)
                                .aspectRatio(gridGeometry.cardAspect)
                                .semantics {
                                    contentDescription = pageLabel
                                    selected = !isHidden
                                }
                                .pointerInput(screenId, space.screens, state.locked, interactive) {
                                    if (!interactive || state.locked) return@pointerInput
                                    var start = Offset.Zero
                                    var movement = Offset.Zero
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = {
                                            ui.haptic()
                                            draggedId = screenId
                                            dragTarget = space.screens.indexOf(screenId)
                                            val cell = gridState.layoutInfo.visibleItemsInfo
                                                .firstOrNull { it.key == screenId }
                                            start = if (cell == null) Offset.Zero
                                            else Offset(cell.offset.x.toFloat(), cell.offset.y.toFloat())
                                            movement = Offset.Zero
                                            dragDelta = Offset.Zero
                                        },
                                        onDragCancel = {
                                            draggedId = null
                                            dragTarget = -1
                                            dragDelta = Offset.Zero
                                        },
                                        onDragEnd = {
                                            val destinationIndex = dragTarget
                                            draggedId = null
                                            dragTarget = -1
                                            dragDelta = Offset.Zero
                                            if (destinationIndex >= 0 && destinationIndex != space.screens.indexOf(screenId)) {
                                                ui.home.layout { it.reorderScreen(screenId, destinationIndex) }
                                            }
                                        },
                                    ) { change, distance ->
                                        change.consume()
                                        movement += distance
                                        val cell = gridState.layoutInfo.visibleItemsInfo
                                            .firstOrNull { it.key == screenId }
                                        val point = start + movement
                                        val center = point + Offset(size.width * 0.5f, size.height * 0.5f)
                                        val hit = gridState.layoutInfo.visibleItemsInfo.firstOrNull {
                                            center.x in it.offset.x.toFloat()..(it.offset.x + it.size.width).toFloat() &&
                                                center.y in it.offset.y.toFloat()..(it.offset.y + it.size.height).toFloat()
                                        }
                                        if (hit != null) dragTarget = hit.index
                                        dragDelta = if (cell == null) movement
                                        else point - Offset(cell.offset.x.toFloat(), cell.offset.y.toFloat())
                                    }
                                },
                        ) {
                            IosDesktopGlass(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer { alpha = cardAlpha },
                                shape = cardShape,
                                kind = IosGlass.Folder,
                                contentAlignment = Alignment.TopStart,
                                onClick = if (interactive) ({
                                    if (!isHidden) onPick(screenId)
                                }) else null,
                            ) {
                                PageContents(
                                    ui = ui,
                                    state = state,
                                    catalog = catalog,
                                    page = screenId,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 8.dp, vertical = 10.dp),
                                ) {
                                    if (interactive && !isHidden) onPick(screenId)
                                }
                            }

                            if (closeProgress > 0.01f) {
                                IosEditRemoveBadge(
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .offset(x = (-8).dp, y = (-8).dp)
                                        .zIndex(3f)
                                        .graphicsLayer {
                                            val accessoryFade = ((progress() - 0.45f) / 0.45f).coerceIn(0f, 1f)
                                            scaleX = 0.5f + 0.5f * closeProgress
                                            scaleY = scaleX
                                            alpha = closeProgress * accessoryFade
                                        },
                                    label = stringResource(R.string.ios_remove_page_button),
                                    onRemove = {
                                        if (interactive) {
                                            ui.home.haptics.play(HomeHaptics.Effect.SELECT)
                                            pendingDeleteId = screenId
                                        }
                                    },
                                )
                            }
                        }

                        Spacer(Modifier.height(IOS_PAGE_CHECKBOX_MARGIN_DP.dp))

                        IosPageCheckbox(
                            checked = !isHidden,
                            enabled = interactive && (canHide || canShow),
                            description = pageLabel,
                            visibility = { ((progress() - 0.45f) / 0.45f).coerceIn(0f, 1f) },
                            onToggle = {
                                if (interactive && (canHide || canShow)) {
                                    ui.home.haptics.play(HomeHaptics.Effect.SELECT)
                                    ui.home.edit { it.setIosPageHidden(screenId, !isHidden) }
                                }
                            },
                        )
                    }
                }
            }
        }

        // Remove Page confirmation alert (`REMOVE_PAGE_TITLE` + `REMOVE_PAGE_BODY`)
        val deleteTarget = pendingDeleteId
        val retainedDelete = remember { mutableStateOf<Long?>(null) }
        LaunchedEffect(deleteTarget) {
            if (deleteTarget != null) {
                retainedDelete.value = deleteTarget
            } else if (retainedDelete.value != null) {
                kotlinx.coroutines.delay(350L)
                retainedDelete.value = null
            }
        }
        val activeDelete = deleteTarget ?: retainedDelete.value
        if (activeDelete != null) {
            GlasmioAlertDialog(
                visible = deleteTarget != null,
                onDismissRequest = { pendingDeleteId = null },
                title = stringResource(R.string.ios_remove_page_title),
                message = stringResource(R.string.ios_remove_page_body),
                backdrop = LocalGlassBackdrop.current,
                buttonLayout = GlasmioAlertButtonLayout.Stacked,
                buttons = listOf(
                    GlasmioAlertButtonSpec(
                        label = stringResource(R.string.ios_remove_page_button),
                        onClick = {
                            pendingDeleteId = null
                            if (!state.locked) ui.home.edit { it.deleteIosPage(activeDelete) }
                        },
                        role = GlasmioAlertButtonRole.Destructive,
                    ),
                    GlasmioAlertButtonSpec(
                        label = stringResource(R.string.cancel),
                        onClick = { pendingDeleteId = null },
                        role = GlasmioAlertButtonRole.Cancel,
                    ),
                ),
            )
        }
    }
}

/**
 * Exact 36 pt circular Clear Liquid Glass checkbox (`SBHPageManagementCheckbox`)
 * with 200 ms white Semibold SF Symbol `checkmark` fade.
 */
@Composable
private fun IosPageCheckbox(
    checked: Boolean,
    enabled: Boolean,
    description: String,
    visibility: () -> Float,
    onToggle: () -> Unit,
) {
    val checkAlpha by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = tween(200),
        label = "Page checkbox mark",
    )
    IosDesktopGlass(
        modifier = Modifier
            .size(IOS_PAGE_CHECKBOX_DIAMETER_DP.dp)
            .graphicsLayer {
                val v = visibility().coerceIn(0f, 1f)
                alpha = v * if (enabled || checked) 1f else 0.55f
                val s = 0.72f + 0.28f * v
                scaleX = s
                scaleY = s
            }
            .semantics {
                contentDescription = description
                role = Role.Checkbox
                selected = checked
            },
        shape = ContinuousCapsule,
        kind = IosGlass.Search,
        clipForeground = false,
        onClick = if (enabled) onToggle else null,
    ) {
        if (checkAlpha > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.White.copy(alpha = 0.18f * checkAlpha), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                SfIcon(
                    systemName = "checkmark",
                    contentDescription = null,
                    size = 16.dp,
                    weight = FontWeight.SemiBold,
                    tint = Color.White.copy(alpha = checkAlpha),
                )
            }
        }
    }
}
