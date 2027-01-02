package com.miui.home.theme.ios

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.capsule.ContinuousCapsule
import com.kyant.capsule.ContinuousRoundedRectangle
import com.miui.home.HomeHaptics
import com.miui.home.R
import com.miui.home.model.HomeState
import com.miui.home.model.Preference
import com.miui.home.ui.Geometry
import com.miui.home.ui.Interactions
import com.miui.home.ui.Panel
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.IosTypography
import io.github.neoruaa.glasmio.core.LocalGlassAppearance
import io.github.neoruaa.glasmio.glass.GlasmioBackdropProvider
import io.github.neoruaa.glasmio.glass.LocalGlassBackdrop
import io.github.neoruaa.glasmio.glass.rememberSheetBackdropRenderer
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.GlasmioSegmentedControl
import kotlin.math.roundToInt

// Matches UIView.animateWithSpringDuration(0.3, bounce: 0.0) in PUIStylePickerHomeScreenComponentViewController.
private val CustomizeHeightSpring = spring<androidx.compose.ui.unit.IntSize>(
    dampingRatio = 1.0f,
    stiffness = 438.64908f,
)
private val CustomizeExpandSpring = spring<androidx.compose.ui.unit.IntSize>(
    dampingRatio = 1.0f,
    stiffness = 438.64908f,
)

/**
 * iOS 27.2 Home Screen Customize sheet (`SBHIconManager._presentStylePickerViewController` +
 * `PUIStylePickerHomeScreenComponentViewController`).
 *
 * Uses Glasmio's [rememberSheetBackdropRenderer] (28 dp Gaussian blur) paired with Clear Liquid Glass
 * SDF edge lens & specular rim (`IosGlass.CustomizeSheet`) so underlying Dock icons glow brightly
 * and saturate through the lower edge while the upper header holds crisp smoky translucency.
 * All icons strictly use Glasmio's [SfIcon] SF Symbol system.
 */
@Composable
internal fun IosCustomizeSheet(
    ui: Interactions,
    state: HomeState,
    metrics: Geometry,
) {
    val visible = ui.panel == Panel.CUSTOMIZE
    val systemDark = isSystemInDarkTheme()
    val slide = remember { Animatable(0f) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }

    val persisted = remember(state.preferences) { state.iosIconStyle() }
    val current = ui.iosStylePreview ?: persisted

    fun commitStyle(next: IosIconStyleState) {
        ui.iosStylePreview = next
        ui.home.edit { home ->
            var updated = home
            updated = updated.setting(Preference.IOS_ICON_STYLE, next.mode.key) ?: updated
            updated = updated.setting(Preference.IOS_ICON_VARIANT_DARK, next.darkVariant.key) ?: updated
            updated = updated.setting(Preference.IOS_ICON_VARIANT_CLEAR, next.clearVariant.key) ?: updated
            updated = updated.setting(Preference.IOS_ICON_VARIANT_TINTED, next.tintedVariant.key) ?: updated
            updated = updated.setting(Preference.IOS_TINT_HUE, next.tintHue.toString()) ?: updated
            updated = updated.setting(Preference.IOS_TINT_LUMA, next.tintLuma.toString()) ?: updated
            updated = updated.setting(Preference.IOS_WALLPAPER_DIM, next.wallpaperDim.toString()) ?: updated
            updated = updated.setting(Preference.IOS_LARGE_ICONS, next.largeIcons.toString()) ?: updated
            updated
        }
    }

    LaunchedEffect(visible) {
        if (visible) {
            dragOffsetY = 0f
            slide.animateTo(1f, spring(dampingRatio = 0.88f, stiffness = 360f, visibilityThreshold = 0.002f))
        } else {
            val pending = ui.iosStylePreview
            if (pending != null && pending != persisted) commitStyle(pending)
            slide.animateTo(0f, spring(dampingRatio = 0.92f, stiffness = 420f, visibilityThreshold = 0.002f))
            ui.iosStylePreview = null
        }
    }

    val mounted by remember(visible) { derivedStateOf { visible || slide.value > 0.01f } }
    if (!mounted) return

    fun dismiss() {
        val pending = ui.iosStylePreview
        if (pending != null && pending != persisted) commitStyle(pending)
        ui.panel = Panel.NONE
    }

    DisposableEffect(ui) {
        onDispose {
            val pending = ui.iosStylePreview
            if (pending != null && pending != persisted) {
                ui.home.edit { home ->
                    var updated = home
                    updated = updated.setting(Preference.IOS_TINT_HUE, pending.tintHue.toString()) ?: updated
                    updated = updated.setting(Preference.IOS_TINT_LUMA, pending.tintLuma.toString()) ?: updated
                    updated
                }
            }
            ui.iosStylePreview = null
        }
    }

    val unit = metrics.unit / metrics.density
    val bottomMargin = if (metrics.tablet) maxOf(metrics.navigation / metrics.density, 14f).dp else 8.dp
    val sideMargin = 8.dp
    // Concentric with iOS display bezel corners (`prefersSymmetricCorners = true`).
    val cornerRadius = (40f * unit.coerceIn(0.88f, 1.12f)).dp
    val sheetShape = remember(cornerRadius) { ContinuousRoundedRectangle(cornerRadius) }
    val appearance = LocalGlassAppearance.current
    val dismissThresholdPx = with(LocalDensity.current) { 64.dp.toPx() }
    val rawBackdrop = LocalGlassBackdrop.current
    // Dedicated single-consumer blurred backdrop owned solely by the sheet container so child
    // controls (such as GlasmioSegmentedControl's lifted lens) never overwrite its GraphicsLayer.
    val blurredBackdrop = rememberSheetBackdropRenderer(rawBackdrop, blurRadius = 28.dp)
    val smokeOverlay = remember {
        Brush.verticalGradient(
            0f to Color(0x421C1C22),
            0.55f to Color(0x2B19191F),
            1f to Color(0x14141418),
        )
    }

    Box(Modifier.fillMaxSize()) {
        // Live Home Screen stays crisp and unobstructed behind the sheet; tapping outside dismisses.
        if (visible) {
            Spacer(
                Modifier
                    .fillMaxSize()
                    .clickable(interactionSource = null, indication = null, onClick = ::dismiss),
            )
        }

        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .then(
                    if (metrics.tablet) Modifier.widthIn(max = 500.dp).fillMaxWidth()
                    else Modifier.fillMaxWidth().padding(horizontal = sideMargin),
                )
                .padding(bottom = bottomMargin)
                .graphicsLayer {
                    val p = slide.value.coerceIn(0f, 1.05f)
                    translationY = (1f - p) * (size.height + 48.dp.toPx()) + dragOffsetY
                    alpha = (p / 0.30f).coerceIn(0f, 1f)
                }
                .pointerInput(visible) {
                    if (!visible) return@pointerInput
                    detectVerticalDragGestures(
                        onDragCancel = { dragOffsetY = 0f },
                        onDragEnd = {
                            if (dragOffsetY > dismissThresholdPx) dismiss()
                            else dragOffsetY = 0f
                        },
                    ) { _, dragAmount ->
                        val next = dragOffsetY + dragAmount
                        dragOffsetY = if (next < 0f) next * 0.18f else next
                    }
                }
                .dropShadow(sheetShape) {
                    radius = 28.dp.toPx()
                    offset = Offset(0f, 10.dp.toPx())
                    color = Color.Black
                    alpha = 0.28f * slide.value.coerceIn(0f, 1f)
                },
        ) {
            GlasmioBackdropProvider(blurredBackdrop) {
                IosDesktopGlass(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateContentSize(animationSpec = CustomizeHeightSpring)
                        .clickable(interactionSource = null, indication = null) {},
                    shape = sheetShape,
                    kind = IosGlass.CustomizeSheet,
                    preblurred = true,
                    contentAlignment = Alignment.TopCenter,
                ) {
                    GlasmioBackdropProvider(rawBackdrop) {
                    GlasmioTheme(isDark = true, appearance = appearance) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .drawBehind { drawRect(smokeOverlay) }
                                .padding(top = 14.dp, bottom = 18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            CustomizeHeaderBar(
                                dimmed = current.wallpaperDim,
                                largeIcons = current.largeIcons,
                                onToggleDim = {
                                    ui.home.haptics.play(HomeHaptics.Effect.SELECT)
                                    commitStyle(current.copy(wallpaperDim = !current.wallpaperDim))
                                },
                                onToggleSize = {
                                    ui.home.haptics.play(HomeHaptics.Effect.SELECT)
                                    commitStyle(current.copy(largeIcons = !current.largeIcons))
                                },
                            )

                            Spacer(Modifier.height(22.dp))

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                StyleCard(
                                    label = stringResource(R.string.ios_style_default),
                                    mode = IosIconStyleMode.Default,
                                    style = current,
                                    systemDark = systemDark,
                                    selected = current.mode == IosIconStyleMode.Default,
                                    modifier = Modifier.weight(1f),
                                    onSelect = {
                                        ui.home.haptics.play(HomeHaptics.Effect.SELECT)
                                        val candidate = current.copy(mode = IosIconStyleMode.Default)
                                        val dim = iosAutoWallpaperDim(current, candidate, systemDark)
                                        commitStyle(candidate.copy(wallpaperDim = dim))
                                    },
                                )
                                StyleCard(
                                    label = stringResource(R.string.ios_style_dark),
                                    mode = IosIconStyleMode.Dark,
                                    style = current,
                                    systemDark = systemDark,
                                    selected = current.mode == IosIconStyleMode.Dark,
                                    modifier = Modifier.weight(1f),
                                    onSelect = {
                                        ui.home.haptics.play(HomeHaptics.Effect.SELECT)
                                        val candidate = current.copy(mode = IosIconStyleMode.Dark)
                                        val dim = iosAutoWallpaperDim(current, candidate, systemDark)
                                        commitStyle(candidate.copy(wallpaperDim = dim))
                                    },
                                )
                                StyleCard(
                                    label = stringResource(R.string.ios_style_clear),
                                    mode = IosIconStyleMode.Clear,
                                    style = current,
                                    systemDark = systemDark,
                                    selected = current.mode == IosIconStyleMode.Clear,
                                    modifier = Modifier.weight(1f),
                                    onSelect = {
                                        ui.home.haptics.play(HomeHaptics.Effect.SELECT)
                                        val candidate = current.copy(mode = IosIconStyleMode.Clear)
                                        val dim = iosAutoWallpaperDim(current, candidate, systemDark)
                                        commitStyle(candidate.copy(wallpaperDim = dim))
                                    },
                                )
                                StyleCard(
                                    label = stringResource(R.string.ios_style_tinted),
                                    mode = IosIconStyleMode.Tinted,
                                    style = current,
                                    systemDark = systemDark,
                                    selected = current.mode == IosIconStyleMode.Tinted,
                                    modifier = Modifier.weight(1f),
                                    onSelect = {
                                        ui.home.haptics.play(HomeHaptics.Effect.SELECT)
                                        val candidate = current.copy(mode = IosIconStyleMode.Tinted)
                                        val dim = iosAutoWallpaperDim(current, candidate, systemDark)
                                        commitStyle(candidate.copy(wallpaperDim = dim))
                                    },
                                )
                            }

                            AnimatedVisibility(
                                visible = current.mode != IosIconStyleMode.Default,
                                enter = fadeIn(tween(220)) + expandVertically(animationSpec = CustomizeExpandSpring),
                                exit = fadeOut(tween(160)) + shrinkVertically(animationSpec = CustomizeExpandSpring),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp),
                                ) {
                                    Spacer(Modifier.height(16.dp))
                                    when (current.mode) {
                                        IosIconStyleMode.Dark -> {
                                            GlasmioSegmentedControl(
                                                items = listOf(
                                                    IosIconStyleVariant.Always to stringResource(R.string.ios_variant_always),
                                                    IosIconStyleVariant.Auto to stringResource(R.string.ios_variant_auto),
                                                ),
                                                selected = current.darkVariant,
                                                onSelected = { variant ->
                                                    ui.home.haptics.play(HomeHaptics.Effect.SELECT)
                                                    val candidate = current.copy(darkVariant = variant)
                                                    val dim = iosAutoWallpaperDim(current, candidate, systemDark)
                                                    commitStyle(candidate.copy(wallpaperDim = dim))
                                                },
                                                modifier = Modifier.fillMaxWidth(),
                                                height = 36.dp,
                                            )
                                        }
                                        IosIconStyleMode.Clear -> {
                                            GlasmioSegmentedControl(
                                                items = listOf(
                                                    IosIconStyleVariant.Light to stringResource(R.string.ios_variant_light),
                                                    IosIconStyleVariant.Dark to stringResource(R.string.ios_variant_dark),
                                                    IosIconStyleVariant.Auto to stringResource(R.string.ios_variant_auto),
                                                ),
                                                selected = current.clearVariant,
                                                onSelected = { variant ->
                                                    ui.home.haptics.play(HomeHaptics.Effect.SELECT)
                                                    val candidate = current.copy(clearVariant = variant)
                                                    val dim = iosAutoWallpaperDim(current, candidate, systemDark)
                                                    commitStyle(candidate.copy(wallpaperDim = dim))
                                                },
                                                modifier = Modifier.fillMaxWidth(),
                                                height = 36.dp,
                                            )
                                        }
                                        IosIconStyleMode.Tinted -> {
                                            GlasmioSegmentedControl(
                                                items = listOf(
                                                    IosIconStyleVariant.Light to stringResource(R.string.ios_variant_light),
                                                    IosIconStyleVariant.Dark to stringResource(R.string.ios_variant_dark),
                                                    IosIconStyleVariant.Auto to stringResource(R.string.ios_variant_auto),
                                                ),
                                                selected = current.tintedVariant,
                                                onSelected = { variant ->
                                                    ui.home.haptics.play(HomeHaptics.Effect.SELECT)
                                                    val candidate = current.copy(tintedVariant = variant)
                                                    val dim = iosAutoWallpaperDim(current, candidate, systemDark)
                                                    commitStyle(candidate.copy(wallpaperDim = dim))
                                                },
                                                modifier = Modifier.fillMaxWidth(),
                                                height = 36.dp,
                                            )
                                            // PUIStylePickerHomeScreenComponentViewController customSpacing = 18.0 pt
                                            Spacer(Modifier.height(18.dp))
                                            IosGradientSlider(
                                                value = (current.tintHue / 360f).coerceIn(0f, 1f),
                                                colors = HueSpectrumColors,
                                                thumbColor = iosHueColor(current.tintHue),
                                                onValueChange = { fraction ->
                                                    ui.iosStylePreview = current.copy(tintHue = fraction * 360f)
                                                },
                                                onValueChangeFinished = {
                                                    val live = ui.iosStylePreview ?: current
                                                    commitStyle(live)
                                                },
                                                description = stringResource(R.string.ios_style_tinted),
                                            )
                                            Spacer(Modifier.height(14.dp))
                                            val lumaColors = remember(current.tintHue) {
                                                listOf(
                                                    iosTintColor(current.tintHue, 0f),
                                                    iosTintColor(current.tintHue, 0.5f),
                                                    iosTintColor(current.tintHue, 1f),
                                                )
                                            }
                                            IosGradientSlider(
                                                value = current.tintLuma.coerceIn(0f, 1f),
                                                colors = lumaColors,
                                                thumbColor = current.tintColor,
                                                onValueChange = { fraction ->
                                                    ui.iosStylePreview = current.copy(tintLuma = fraction)
                                                },
                                                onValueChangeFinished = {
                                                    val live = ui.iosStylePreview ?: current
                                                    commitStyle(live)
                                                },
                                                description = stringResource(R.string.ios_style_tinted),
                                            )
                                        }
                                        IosIconStyleMode.Default -> Unit
                                    }
                                }
                            }
                        }
                    }
                    }
                }
            }
        }
    }
}

private val HueSpectrumColors = listOf(
    Color(0xFFFF3B30),
    Color(0xFFFF9500),
    Color(0xFFFFCC00),
    Color(0xFF34C759),
    Color(0xFF00C7BE),
    Color(0xFF007AFF),
    Color(0xFF5856D6),
    Color(0xFFAF52DE),
    Color(0xFFFF2D55),
    Color(0xFFFF3B30),
)

@Composable
private fun CustomizeHeaderBar(
    dimmed: Boolean,
    largeIcons: Boolean,
    onToggleDim: () -> Unit,
    onToggleSize: () -> Unit,
) {
    val dimDescription = stringResource(R.string.ios_dim_wallpaper)
    val sizeDescription = stringResource(
        if (largeIcons) R.string.ios_icon_size_large else R.string.ios_icon_size_small,
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(38.dp)
            .padding(horizontal = 18.dp),
    ) {
        // Leading: Wallpaper Dim sun toggle using SF Symbols (`sun.max` / `sun.min.fill`)
        val dimBg by animateColorAsState(
            targetValue = if (dimmed) Color.White.copy(alpha = 0.16f) else Color.Transparent,
            animationSpec = tween(220),
            label = "Dim button fill",
        )
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .size(36.dp)
                .clip(CircleShape)
                .background(dimBg)
                .semantics {
                    contentDescription = dimDescription
                    role = Role.Switch
                    selected = dimmed
                    toggleableState = if (dimmed) ToggleableState.On else ToggleableState.Off
                }
                .clickable(interactionSource = null, indication = null, onClick = onToggleDim),
            contentAlignment = Alignment.Center,
        ) {
            SfIcon(
                systemName = if (dimmed) "sun.min.fill" else "sun.max",
                contentDescription = null,
                size = 22.dp,
                tint = Color.White.copy(alpha = if (dimmed) 0.72f else 0.96f),
            )
        }

        // Center: Customize title
        Text(
            text = stringResource(R.string.ios_customize),
            modifier = Modifier.align(Alignment.Center),
            style = IosTypography.headline.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
            color = Color.White,
            maxLines = 1,
        )

        // Trailing: Small / Large icon size toggle composed from SF Symbols (`app` / `app.fill`)
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .size(width = 44.dp, height = 36.dp)
                .clip(ContinuousCapsule)
                .semantics {
                    contentDescription = sizeDescription
                    role = Role.Switch
                    selected = largeIcons
                    toggleableState = if (largeIcons) ToggleableState.On else ToggleableState.Off
                }
                .clickable(interactionSource = null, indication = null, onClick = onToggleSize),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                SfIcon(
                    systemName = if (largeIcons) "app" else "app.fill",
                    contentDescription = null,
                    size = 11.dp,
                    weight = FontWeight.Medium,
                    tint = Color.White,
                )
                SfIcon(
                    systemName = if (largeIcons) "app.fill" else "app",
                    contentDescription = null,
                    size = 19.dp,
                    weight = FontWeight.Medium,
                    tint = Color.White,
                )
            }
        }
    }
}

@Composable
private fun StyleCard(
    label: String,
    mode: IosIconStyleMode,
    style: IosIconStyleState,
    systemDark: Boolean,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onSelect: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = 600f),
        label = "Style card press",
    )
    val pillAlpha by animateFloatAsState(
        targetValue = if (selected) 0.22f else 0f,
        animationSpec = tween(260),
        label = "Style pill alpha",
    )
    Column(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .semantics(mergeDescendants = true) {
                role = Role.RadioButton
                this.selected = selected
            }
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onSelect,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        WeatherStylePreviewIcon(
            mode = mode,
            style = style,
            systemDark = systemDark,
            modifier = Modifier.size(62.dp),
        )
        // PUIStylePickerHomeScreenItemView interitemSpacing = 12.0 pt
        Spacer(Modifier.height(10.dp))
        Box(
            modifier = Modifier
                .height(26.dp)
                .clip(ContinuousCapsule)
                .background(Color.White.copy(alpha = pillAlpha))
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = IosTypography.subheadline.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Miniature iOS Weather style preview composed purely from Glasmio SF Symbols
 * (`circle.fill` + `cloud.fill`) inside continuous-corner squircle tiles with authentic glass rims.
 */
@Composable
private fun WeatherStylePreviewIcon(
    mode: IosIconStyleMode,
    style: IosIconStyleState,
    systemDark: Boolean,
    modifier: Modifier = Modifier,
) {
    val shape = remember { ContinuousRoundedRectangle(62.dp * IOS_ICON_CORNER_RATIO) }
    val clearDark = style.clearVariant == IosIconStyleVariant.Dark ||
        (style.clearVariant == IosIconStyleVariant.Auto && systemDark)
    val tintedDark = style.tintedVariant == IosIconStyleVariant.Dark ||
        (style.tintedVariant == IosIconStyleVariant.Auto && systemDark)
    val tint = style.tintColor

    val plateBrush = when (mode) {
        IosIconStyleMode.Default -> Brush.verticalGradient(
            listOf(Color(0xFF1580EB), Color(0xFF59C3FA)),
        )
        IosIconStyleMode.Dark -> Brush.verticalGradient(
            listOf(Color(0xFF2B2B30), Color(0xFF141418)),
        )
        IosIconStyleMode.Clear -> if (clearDark) {
            Brush.verticalGradient(listOf(Color(0x521E2026), Color(0x7814151A)))
        } else {
            Brush.verticalGradient(listOf(Color(0x40FFFFFF), Color(0x1EE0E4EC)))
        }
        IosIconStyleMode.Tinted -> if (tintedDark) {
            Brush.verticalGradient(
                listOf(
                    Color(
                        red = (0.14f + tint.red * 0.22f).coerceIn(0f, 1f),
                        green = (0.14f + tint.green * 0.22f).coerceIn(0f, 1f),
                        blue = (0.16f + tint.blue * 0.22f).coerceIn(0f, 1f),
                        alpha = 0.84f,
                    ),
                    Color(
                        red = (0.08f + tint.red * 0.12f).coerceIn(0f, 1f),
                        green = (0.08f + tint.green * 0.12f).coerceIn(0f, 1f),
                        blue = (0.10f + tint.blue * 0.12f).coerceIn(0f, 1f),
                        alpha = 0.90f,
                    ),
                ),
            )
        } else {
            Brush.verticalGradient(listOf(tint.copy(alpha = 0.56f), tint.copy(alpha = 0.30f)))
        }
    }

    val sunTint = when (mode) {
        IosIconStyleMode.Default, IosIconStyleMode.Dark -> Color(0xFFFFD426)
        IosIconStyleMode.Clear -> Color.White.copy(alpha = if (clearDark) 0.72f else 0.88f)
        IosIconStyleMode.Tinted -> Color(
            red = (tint.red * 0.65f + 0.35f).coerceIn(0f, 1f),
            green = (tint.green * 0.65f + 0.35f).coerceIn(0f, 1f),
            blue = (tint.blue * 0.65f + 0.35f).coerceIn(0f, 1f),
            alpha = 0.95f,
        )
    }

    val cloudTint = when (mode) {
        IosIconStyleMode.Default -> Color.White.copy(alpha = 0.96f)
        IosIconStyleMode.Dark -> Color(0xFFEBEBF0)
        IosIconStyleMode.Clear -> Color.White.copy(alpha = if (clearDark) 0.62f else 0.78f)
        IosIconStyleMode.Tinted -> Color(
            red = (tint.red * 0.40f + 0.60f).coerceIn(0f, 1f),
            green = (tint.green * 0.40f + 0.60f).coerceIn(0f, 1f),
            blue = (tint.blue * 0.40f + 0.60f).coerceIn(0f, 1f),
            alpha = 0.88f,
        )
    }

    Box(
        modifier = modifier
            .iosGlassHighlight(shape, clipContent = true)
            .background(plateBrush, shape),
        contentAlignment = Alignment.Center,
    ) {
        SfIcon(
            systemName = "circle.fill",
            contentDescription = null,
            size = 20.dp,
            tint = sunTint,
            modifier = Modifier.offset(x = 9.dp, y = (-6).dp),
        )
        SfIcon(
            systemName = "cloud.fill",
            contentDescription = null,
            size = 36.dp,
            tint = cloudTint,
            modifier = Modifier.offset(x = (-2).dp, y = 4.dp),
        )
    }
}

/**
 * Full-width pill gradient slider matching `_PUIStylePickerHomeScreenVariationSlider`
 * (Hue spectrum + Luminance/Intensity sliders in the Tinted section).
 */
@Composable
private fun IosGradientSlider(
    value: Float,
    colors: List<Color>,
    thumbColor: Color,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    description: String,
) {
    val ltr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val latestOnChange by rememberUpdatedState(onValueChange)
    val latestOnFinished by rememberUpdatedState(onValueChangeFinished)
    var dragging by remember { mutableStateOf(false) }
    val thumbScale by animateFloatAsState(
        targetValue = if (dragging) 1.15f else 1f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 520f),
        label = "Color slider thumb scale",
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(28.dp)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.CenterStart,
    ) {
        val density = LocalDensity.current
        val knobSize = 26.dp
        val knobPx = with(density) { knobSize.toPx() }
        val totalPx = constraints.maxWidth.toFloat().coerceAtLeast(knobPx)
        val travelPx = (totalPx - knobPx).coerceAtLeast(1f)
        val clamped = value.coerceIn(0f, 1f)
        val visualFraction = if (ltr) clamped else 1f - clamped

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp)
                .clip(ContinuousCapsule)
                .background(Brush.horizontalGradient(if (ltr) colors else colors.reversed()))
                .border(0.75.dp, Color.White.copy(alpha = 0.26f), ContinuousCapsule),
        )

        Box(
            modifier = Modifier
                .offset { IntOffset((visualFraction * travelPx).roundToInt(), 0) }
                .size(knobSize)
                .graphicsLayer {
                    scaleX = thumbScale
                    scaleY = thumbScale
                }
                .dropShadow(CircleShape) {
                    radius = 6.dp.toPx()
                    offset = Offset(0f, 2.dp.toPx())
                    color = Color.Black
                    alpha = 0.34f
                }
                .clip(CircleShape)
                .background(thumbColor)
                .border(3.dp, Color.White, CircleShape),
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(totalPx, knobPx, ltr) {
                    fun updateAt(x: Float) {
                        val logicalX = if (ltr) x else size.width - x
                        val next = ((logicalX - knobPx * 0.5f) / travelPx).coerceIn(0f, 1f)
                        latestOnChange(next)
                    }
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        dragging = true
                        updateAt(down.position.x)
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                change.consume()
                                updateAt(change.position.x)
                                if (!change.pressed) break
                            }
                        } finally {
                            dragging = false
                            latestOnFinished()
                        }
                    }
                },
        )
    }
}
