package com.miui.home.theme.ios

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.kyant.capsule.ContinuousCapsule
import com.miui.home.HomeHaptics
import com.miui.home.R
import com.miui.home.ui.Interactions
import com.miui.home.ui.Panel
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.LocalGlassAppearance
import io.github.neoruaa.glasmio.glass.GlassSurface
import io.github.neoruaa.glasmio.glass.LocalGlassBackdrop
import io.github.neoruaa.glasmio.glass.NavigationGlassMaterial
import io.github.neoruaa.glasmio.glass.glasmioMenuAnchor
import io.github.neoruaa.glasmio.glass.rememberGlasmioMenuAnchorState
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.GlasmioMenu
import io.github.neoruaa.glasmio.ui.GlasmioMenuItem

/**
 * iOS 27.2 Home Screen edit-mode top-left paintbrush button and morphing Liquid Glass dropdown menu
 * (`SBHEditButton` / `-[SBRootFolderView editMenu]`, `subvariant = "customizeSheet"`).
 *
 * Uses Glasmio's native [GlasmioMenu] + [GlassSurface] continuous liquid morph in forced dark
 * translucent glass (`isDark = true`) with white SF Symbols & labels, matching SpringBoardHome:
 * 1. Add Widget (`widget.small.badge.plus`)
 * 2. Customize (`apps.iphone.duo.badge.paintbrush`)
 * 3. Edit Wallpaper (`photo.on.rectangle.angled`)
 * 4. Edit Pages (`apps.ipad.on.rectangle.portrait.dashed` / `rectangle.on.rectangle`)
 */
@Composable
internal fun IosEditMenuButton(
    ui: Interactions,
    ink: Color,
    unit: Float,
    targetModifier: Modifier,
    buttonModifier: Modifier,
    enabled: Boolean,
    visibility: () -> Float,
) {
    val metrics = ui.geometry
    val backdrop = LocalGlassBackdrop.current
    val appearance = LocalGlassAppearance.current
    val anchor = rememberGlasmioMenuAnchorState()
    val landscape = metrics.size.width > metrics.size.height
    val editPagesSymbol = if (metrics.tablet && landscape) {
        "rectangle.on.rectangle"
    } else {
        "apps.ipad.on.rectangle.portrait.dashed"
    }
    val rowHeight = 42.dp

    // SBHEditButton presents its menu with dark translucent Home Screen legibility (`customizeSheet`).
    GlasmioTheme(isDark = true, appearance = appearance) {
        GlasmioMenu(
            expanded = enabled && ui.editMenuOpen,
            onExpandedChange = { open ->
                if (!open || enabled) ui.editMenuOpen = open
            },
            itemCount = 4,
            heightOverride = rowHeight * 4 + 20.dp,
            backdrop = backdrop,
            forceBelowAnchor = true,
            alignToAnchorStart = true,
            expandFromAnchor = Alignment.Start,
            menuWidth = (212f * unit.coerceIn(0.92f, 1.10f)).dp,
            menuAnchorState = anchor,
            anchorEnabled = enabled,
            anchor = { openMenu ->
                Box(
                    modifier = targetModifier
                        .graphicsLayer {
                            val v = visibility().coerceIn(0f, 1f)
                            alpha = v
                            val s = 0.75f + 0.25f * v
                            scaleX = s
                            scaleY = s
                        }
                        .then(
                            if (enabled) Modifier.clickable(interactionSource = null, indication = null) {
                                ui.home.haptics.play(HomeHaptics.Effect.SELECT)
                                openMenu()
                            } else Modifier,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = buttonModifier.glasmioMenuAnchor(
                            state = anchor,
                            onOpenMenu = if (enabled) ({
                                if (!ui.editMenuOpen) {
                                    ui.home.haptics.play(HomeHaptics.Effect.SELECT)
                                    ui.editMenuOpen = true
                                }
                            }) else null,
                        ),
                    ) {
                        GlassSurface(
                            modifier = Modifier.fillMaxSize(),
                            backdrop = backdrop,
                            shape = ContinuousCapsule,
                            material = NavigationGlassMaterial.Clear,
                            enabled = enabled,
                            onClick = {
                                ui.home.haptics.play(HomeHaptics.Effect.SELECT)
                                openMenu()
                            },
                        ) {
                            SfIcon(
                                systemName = "paintbrush.fill",
                                contentDescription = stringResource(R.string.ios_customize),
                                size = (14.5f * unit).dp,
                                tint = ink,
                            )
                        }
                    }
                }
            },
        ) { menuBackdrop, close ->
            GlasmioMenuItem(
                title = stringResource(R.string.ios_add_widget),
                systemName = "widget.small.badge.plus",
                rowHeight = rowHeight,
                backdrop = menuBackdrop,
                onClick = {
                    ui.home.haptics.play(HomeHaptics.Effect.SELECT)
                    close()
                    ui.openWidgetPicker()
                },
            )
            GlasmioMenuItem(
                title = stringResource(R.string.ios_customize),
                systemName = "apps.iphone.duo.badge.paintbrush",
                rowHeight = rowHeight,
                backdrop = menuBackdrop,
                onClick = {
                    ui.home.haptics.play(HomeHaptics.Effect.SELECT)
                    anchor.closeToOriginalCenter()
                    close()
                    ui.editing = false
                    ui.panel = Panel.CUSTOMIZE
                },
            )
            GlasmioMenuItem(
                title = stringResource(R.string.ios_edit_wallpaper),
                systemName = "photo.on.rectangle.angled",
                rowHeight = rowHeight,
                backdrop = menuBackdrop,
                onClick = {
                    ui.home.haptics.play(HomeHaptics.Effect.SELECT)
                    anchor.closeToOriginalCenter()
                    close()
                    ui.homePressed()
                    ui.activity.wallpaper(effects = false)
                },
            )
            GlasmioMenuItem(
                title = stringResource(R.string.ios_edit_pages),
                systemName = editPagesSymbol,
                rowHeight = rowHeight,
                backdrop = menuBackdrop,
                onClick = {
                    ui.home.haptics.play(HomeHaptics.Effect.SELECT)
                    anchor.closeToOriginalCenter()
                    close()
                    ui.panel = Panel.PAGES
                },
            )
        }
    }
}
