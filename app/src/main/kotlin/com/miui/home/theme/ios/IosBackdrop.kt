package com.miui.home.theme.ios

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.util.LruCache
import android.view.WindowManager.LayoutParams
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.kyant.capsule.ContinuousRoundedRectangle
import com.miui.home.R
import com.miui.home.launcher.AssistantOverlay
import com.miui.home.launcher.Launcher
import com.miui.home.ui.FolderMotion
import com.miui.home.ui.Geometry
import com.miui.home.ui.WallpaperBlurLayer
import com.miui.home.ui.at
import com.miui.home.ui.blurEffect
import com.miui.home.ui.drawWallpaper
import io.github.neoruaa.glasmio.core.GlassColors
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.GlassAppearance
import io.github.neoruaa.glasmio.core.LocalGlassAppearance
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.glass.GlassSurface
import io.github.neoruaa.glasmio.glass.GlasmioBackdropProvider
import io.github.neoruaa.glasmio.glass.LocalGlassBackdrop
import io.github.neoruaa.glasmio.glass.NavigationGlassMaterial
import io.github.neoruaa.glasmio.glass.nativeFusedControlGlass
import io.github.neoruaa.glasmio.glass.rememberSharedGlassBackdrop
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.glass.render.BackdropLuminance
import io.github.neoruaa.glasmio.glass.render.backdrops.conditionalLayerBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.layerBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberCanvasBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberCombinedBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberConditionalBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberStaticLayerBackdrop
import io.github.neoruaa.glasmio.glass.render.drawBackdrop
import io.github.neoruaa.glasmio.glass.render.highlight.GlassHighlightCache
import io.github.neoruaa.glasmio.glass.render.highlight.Highlight
import io.github.neoruaa.glasmio.glass.render.highlight.HighlightStyle
import io.github.neoruaa.glasmio.glass.render.highlight.createFusedArtworkHighlightShader
import io.github.neoruaa.glasmio.glass.render.highlight.drawGlassHighlight
import io.github.neoruaa.glasmio.glass.render.rememberBackdropLuminance
import io.github.neoruaa.glasmio.glass.trackBackdropPosition
import kotlin.math.min
import kotlin.math.roundToInt

/** True when the active launcher surface is rendering with the Glasmio iOS 27.2 theme. */
internal val LocalIosAppearance = staticCompositionLocalOf { false }

private val LocalAppWindow = staticCompositionLocalOf { false }

private val setBackdropEffect by lazy {
    runCatching {
        RenderNode::class.java.getMethod("setBackdropRenderEffect", RenderEffect::class.java)
    }.getOrNull()
}

// Fuse miuix blur colorControls with LinearLight (mode 100). Use the
// system widget's neutral 0xAD blend channel at 20% strength.
private const val FREEFORM_COLOR_CONTROLS = """
    uniform shader backdrop;
    half4 main(float2 position) {
        half4 sampleColor = backdrop.eval(position);
        half3 rgb = sampleColor.rgb / max(sampleColor.a, 0.001);
        rgb = sqrt(mix(rgb * rgb, half3(1.0), 0.105));
        rgb = (rgb - 0.5) * 1.24 + 0.5;
        half luma = dot(rgb, half3(0.2126, 0.7152, 0.0722));
        rgb = saturate(mix(half3(luma), rgb, 2.4));
        half3 light = saturate(rgb + (2.0 * 173.0 / 255.0 - 1.0));
        return half4(mix(rgb, light, 0.2) * sampleColor.a, sampleColor.a);
    }
"""

private val freeformColors by lazy {
    RenderEffect.createRuntimeShaderEffect(RuntimeShader(FREEFORM_COLOR_CONTROLS), "backdrop")
}

// HWUI samples earlier cards inside the existing continuous clip. Keep the
// foreground preview and its privacy treatment outside this cached node.
internal fun Modifier.iosFreeformBackdrop(): Modifier = drawWithCache {
    val node = setBackdropEffect?.let { setter ->
        runCatching {
            val radius = 24.dp.toPx()
            val blur = RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP)
            val effect = RenderEffect.createChainEffect(freeformColors, blur)
            RenderNode("FreeformBackdrop").apply {
                setPosition(0, 0, size.width.roundToInt(), size.height.roundToInt())
                setter.invoke(this, effect)
                beginRecording()
                endRecording()
            }
        }.getOrNull()
    }
    onDrawBehind {
        val canvas = drawContext.canvas.nativeCanvas
        if (node != null && canvas.isHardwareAccelerated) canvas.drawRenderNode(node)
        else drawRect(Color(0x4DA9A9A9))
    }
}

internal enum class IosGlass { Dock, Search, Folder, Library, Widget, CloseBox, CustomizeSheet, IconGlass, IconGlassDark }

/** UIView+SBH uses the medium dock variant only for the platter, and automatic size for the pill. */
internal data class IosGlassOptics(val radius: Float, val height: Float, val amount: Float)

internal fun IosGlass.optics(extent: Float, dark: Boolean): IosGlassOptics = when (this) {
    IosGlass.Dock -> IosGlassOptics(.75f, 20f, 60f)
    IosGlass.Search -> IosGlassOptics(.75f, min(20f, extent * .2f), min(60f, extent * if (dark) .44f else .4f))
    IosGlass.Widget -> IosGlassOptics(1f, 20f, 60f)
    IosGlass.CloseBox -> IosGlassOptics(.75f, 0f, 0f)
    IosGlass.CustomizeSheet -> IosGlassOptics(.75f, min(22f, extent * .18f), min(54f, extent * .36f))
    IosGlass.IconGlass, IosGlass.IconGlassDark -> IosGlassOptics(.75f, min(14f, extent * .24f), min(40f, extent * .52f))
    IosGlass.Folder, IosGlass.Library -> IosGlassOptics(.75f, min(20f, extent * .36f), min(60f, extent * .65f))
}

/** Convert the Glasmio Clear face to the measured glassBackground luminance and chroma endpoints. */
private fun IosGlass.writeFaceMatrix(out: ColorMatrix, dark: Boolean, expanded: Float, appWindow: Boolean): ColorMatrix {
    fun fillMatrix(black: Float, white: Float, saturation: Float, fill: Float = 0f): ColorMatrix {
        val gain = 1f - fill
        val luma = (white - black) / (1.08f - .125f)
        val chroma = saturation / 1.06f * gain
        val delta = luma * gain - chroma
        val r = .2126f * delta
        val g = .7152f * delta
        val b = .0722f * delta
        val bias = 255f * (black - .125f * luma) * gain
        // The foreground window only owns the optical overlay. Its live image is below it.
        val coverage = if (appWindow) black else 1f
        val v = out.values
        v[0] = r + chroma; v[1] = g; v[2] = b; v[3] = 0f; v[4] = bias
        v[5] = r; v[6] = g + chroma; v[7] = b; v[8] = 0f; v[9] = bias
        v[10] = r; v[11] = g; v[12] = b + chroma; v[13] = 0f; v[14] = bias
        v[15] = 0f; v[16] = 0f; v[17] = 0f; v[18] = coverage; v[19] = 0f
        return out
    }
    return when (this) {
        IosGlass.Dock, IosGlass.Search ->
            if (dark) fillMatrix(.075f, 1f, 1.06f, .1f) else fillMatrix(.125f, 1.03f, 1.05f)
        IosGlass.Folder -> fillMatrix(.12f + .005f * expanded, .97f + .11f * expanded, 1.06f)
        IosGlass.Library -> fillMatrix(.12f, .97f, 1.06f)
        IosGlass.Widget -> if (dark) fillMatrix(.05f, .3f, .8f) else fillMatrix(.12f, .8f, 1.2f)
        IosGlass.CloseBox -> fillMatrix(.15f, .96f, 1.06f)
        IosGlass.CustomizeSheet -> fillMatrix(.05f, .94f, 1.42f, .14f)
        IosGlass.IconGlass -> fillMatrix(.14f, 1.04f, 1.08f)
        IosGlass.IconGlassDark -> fillMatrix(.03f, .44f, 1.06f, .34f)
    }
}

internal val iosClearEdge = Highlight.Default.copy(style = HighlightStyle.Default(
    clear = true, blendMode = if (Build.VERSION.SDK_INT >= 36) BlendMode.SrcOver else BlendMode.Plus,
))

internal val LocalIosIconPrograms = staticCompositionLocalOf<IosIconPrograms?> { null }

/** A page of icons uses the same optical program. The recording canvas snapshots
 * the current shader inputs at each draw, so only the artwork varies per icon. */
internal class IosIconPrograms {
    private data class Geometry(val size: Size, val corner: Float, val density: Float)
    private val programs = LruCache<Geometry, RuntimeShader>(8)

    fun bind(bitmap: Bitmap, size: Size, corner: Float, density: Float): (() -> Shader)? {
        val key = Geometry(size, corner, density)
        val image = com.miui.home.ui.iconShader(bitmap, size)
        val program = programs[key] ?: run {
            val shader = createFusedArtworkHighlightShader(bitmap, size, corner, density, iosClearEdge)
                ?: return null
            // Keep the library's own shader if its child contract changes.
            if (shader !is RuntimeShader || runCatching { shader.setInputShader("artwork", image) }.isFailure) {
                return { shader }
            }
            programs.put(key, shader)
            shader
        }
        return {
            program.setInputShader("artwork", image)
            program
        }
    }
}

internal class IosSheetGlass(
    private val backdrop: Backdrop,
    private val appearance: GlassAppearance,
    private val colors: GlassColors,
) {
    @Composable
    fun Provide(content: @Composable () -> Unit) {
        CompositionLocalProvider(LocalGlassAppearance provides appearance, LocalGlassColors provides colors) {
            GlasmioBackdropProvider(backdrop, content)
        }
    }
}

@Composable
internal fun rememberIosSheetGlass(): IosSheetGlass {
    val backdrop = LocalGlassBackdrop.current
    val appearance = LocalGlassAppearance.current
    val colors = LocalGlassColors.current
    return remember(backdrop, appearance, colors) { IosSheetGlass(backdrop, appearance, colors) }
}

/** Shared Glasmio capture, SDF lens and coverage. The scene owns wallpaper blur and dimming. */
@Composable
internal fun IosDesktopGlass(
    modifier: Modifier,
    shape: Shape,
    kind: IosGlass,
    expanded: Float = 0f,
    luminance: BackdropLuminance? = null,
    contentAlignment: Alignment = Alignment.Center,
    clipForeground: Boolean = true,
    preblurred: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val shapeBlock = remember(shape) { { shape } }
    val expandedBlock = remember(expanded) { { expanded } }
    // Fixed shapes (especially every edit badge) can share the same renderer.
    // Keep the highlight outside the backdrop so it still draws over the contents.
    val highlights = LocalArtworkHighlights.current
    val highlight = remember(shape, highlights) {
        Modifier.drawGlassHighlight(shape, iosClearEdge, highlights)
    }
    IosDesktopGlass(
        modifier = modifier.then(highlight),
        shape = shapeBlock,
        kind = kind,
        expanded = expandedBlock,
        dynamicHighlight = false,
        luminance = luminance,
        contentAlignment = contentAlignment,
        clipForeground = clipForeground,
        preblurred = preblurred,
        onClick = onClick,
        content = content,
    )
}

/** Dynamic-geometry overload avoiding per-frame Modifier.drawBackdrop recreation during morphs. */
@Composable
internal fun IosDesktopGlass(
    modifier: Modifier,
    shape: () -> Shape,
    kind: IosGlass,
    expanded: () -> Float,
    dynamicHighlight: Boolean = true,
    luminance: BackdropLuminance? = null,
    contentAlignment: Alignment = Alignment.Center,
    clipForeground: Boolean = true,
    preblurred: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val backdrop = LocalGlassBackdrop.current
    val dark = GlasmioTheme.colors.isDark
    val appWindow = LocalAppWindow.current
    val faceBuffer = remember { ColorMatrix() }
    val layer = remember(backdrop, shape, kind, dark, expanded, dynamicHighlight, luminance, appWindow, clipForeground, preblurred) {
        Modifier.drawBackdrop(
            backdrop = backdrop,
            luminanceState = luminance,
            shape = shape,
            samplingScale = { _, _ -> if (kind == IosGlass.Widget) .25f else .5f },
            effects = {
                val darkGlass = dark || kind == IosGlass.CustomizeSheet || kind == IosGlass.IconGlassDark
                val profile = kind.optics(size.minDimension / density, darkGlass)
                val matrix = kind.writeFaceMatrix(faceBuffer, darkGlass, expanded(), appWindow)
                nativeFusedControlGlass(
                    isDark = darkGlass,
                    materialAlpha = 1f,
                    // A backdrop already blurred by >= 15 dp (~48+ px) changes by < 0.1% (< 0.01/255)
                    // under an additional 0.75 dp blur, so skip the 16-tap micro-blur when preblurred.
                    blurRadius = if (preblurred) 0f else profile.radius * density,
                    lensHeight = profile.height * density,
                    lensAmount = profile.amount * density,
                    material = NavigationGlassMaterial.Clear,
                    postColorMatrix = matrix,
                )
            },
            shadow = null,
            highlight = if (dynamicHighlight) ({ iosClearEdge }) else null,
            clipForeground = clipForeground,
        )
    }
    val action = if (onClick == null) Modifier else Modifier.clickable(
        interactionSource = null, indication = null, onClick = onClick,
    )
    Box(modifier.then(layer).then(action), contentAlignment = contentAlignment, content = content)
}

private val LocalArtworkHighlights = staticCompositionLocalOf<GlassHighlightCache?> { null }

@Composable
internal fun Modifier.iosGlassHighlight(shape: Shape, clipContent: Boolean = true): Modifier {
    val highlights = LocalArtworkHighlights.current ?: remember { GlassHighlightCache(16) }
    return then(remember(shape, clipContent, highlights) {
        val surface = Modifier.drawGlassHighlight(shape, iosClearEdge, highlights)
        if (clipContent) surface.clip(shape) else surface
    })
}

/**
 * Shared single-record static wallpaper [GraphicsLayer] owned by [IosWallpaperBackdropHost] so
 * `WallpaperSample` (Folder / App Library / Overview blur) reuses the exact same backing layer
 * without allocating or redrawing a second wallpaper backdrop.
 */
internal class IosWallpaperSource(
    val layer: GraphicsLayer,
    val backdrop: io.github.neoruaa.glasmio.glass.render.backdrops.LayerBackdrop,
) {
    var covered by mutableStateOf<State<Boolean>?>(null)
}

internal val LocalIosWallpaper = staticCompositionLocalOf<IosWallpaperSource?> { null }
internal val LocalIosPillLuminance = compositionLocalOf<BackdropLuminance?> { null }

/** Window type 2997 floats above another task. SurfaceFlinger owns the live underlay,
 * and the local platter supplies Glasmio's lens and accessory views with a common source. */
@Composable
internal fun IosAppDockHost(
    metrics: Geometry,
    dark: Boolean,
    offsetY: () -> Float,
    library: IosLibraryMotion?,
    libraryContent: @Composable (IosLibraryMotion) -> Unit,
    content: @Composable () -> Unit,
) {
    val dock = metrics.iosMetrics?.floatingDock ?: return
    val radius = (dock.radius / metrics.density).dp
    val shape = remember(radius) { ContinuousRoundedRectangle(radius) }
    val backdrop = rememberLayerBackdrop()
    val appearance = remember { GlassAppearance(liquidGlassEnabled = true, adaptiveColorScheme = false) }
    GlasmioTheme(isDark = dark, appearance = appearance) {
        CompositionLocalProvider(
            LocalIosAppearance provides true,
            LocalIosIconPrograms provides remember { IosIconPrograms() },
            LocalArtworkHighlights provides remember { GlassHighlightCache(16) },
            LocalAppWindow provides true,
        ) {
            if (library != null) {
                WallpaperBlurLayer(0.dp, Modifier.fillMaxSize()) { 30f * library.background }
                Spacer(Modifier.fillMaxSize().drawBehind {
                    drawRect(Color.Black, alpha = .25f * library.background)
                })
            }
            GlasmioBackdropProvider(backdrop) {
                Box(Modifier.fillMaxSize().graphicsLayer {
                    translationY = offsetY() + dock.hiddenTranslation * (library?.dock ?: 0f)
                }) {
                    if (!dock.empty) {
                        Box(Modifier.at(dock.rect, metrics).dropShadow(shape) {
                            this.radius = dock.shadowRadius
                            offset = Offset(0f, dock.shadowOffset)
                            color = Color.Black
                            alpha = .15f
                        }) {
                            WallpaperBlurLayer(24.dp, radius, Modifier.matchParentSize())
                            val tint = if (dark) Color(0x42373739) else Color(0x2897979D)
                            Spacer(Modifier.matchParentSize().layerBackdrop(backdrop)
                                .trackBackdropPosition(backdrop).background(tint, shape))
                        }
                    }
                    content()
                }
            }
            if (library != null) {
                // Only the highlights and Clear tint are local. The compositor supplies the live task.
                GlasmioBackdropProvider(rememberCanvasBackdrop(Color.White)) { libraryContent(library) }
            }
        }
    }
}

/**
 * Installs Glasmio's [GlasmioTheme] and a single-pass static wallpaper backdrop (`staticContent = true`,
 * `reuseContent = true`) over the live wallpaper bitmap.
 *
 * Performance & power properties:
 * - Wallpaper is drawn and recorded ONCE (`reuseContent = true`) instead of twice per frame.
 * - Because `staticContent = true`, Glasmio's `SharedStaticMipPyramid` builds ONE shared GPU
 *   Gaussian mip pyramid per wallpaper revision, allowing all Dock, Search Pill, Folder, Widget,
 *   and App Library glass surfaces to skip per-surface mip downsample passes during swipes/scrolls.
 * - Reading [wallpaperScale] directly inside [Canvas] ensures zoom transitions invalidate and
 *   update the shared pyramid automatically while resting frames keep a constant revision (0 GPU cost).
 */
@SuppressLint("RestrictedApi")
@Composable
internal fun IosWallpaperBackdropHost(
    wallpaperImage: ImageBitmap?,
    isDark: Boolean,
    wallpaperScale: () -> Float,
    pivotY: () -> Float,
    systemBackdrop: () -> Boolean,
    wallpaperDim: () -> Float = { 0f },
    wallpaperDimmed: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val appearance = remember {
        GlassAppearance(
            liquidGlassEnabled = true,
            // Clear Liquid Glass (`NavigationGlassMaterial.Clear`) uses a single invariant optical
            // recipe (`ClearFills`) and HomeScreen already adapts text ink via `WallpaperPalette`.
            // Keeping per-surface adaptive luminance off avoids 30 Hz GPU-to-CPU `toImageBitmap()`
            // readbacks across every moving Dock/Folder/Widget/Pod card during swipes and scrolls.
            adaptiveColorScheme = false,
        )
    }
    GlasmioTheme(
        isDark = isDark,
        appearance = appearance,
    ) {
        val backdrop = rememberStaticLayerBackdrop()
        val wallpaper = remember(backdrop) { IosWallpaperSource(backdrop.graphicsLayer, backdrop) }
        // The resting pill covers a fixed wallpaper region. Invalidate its sample when
        // the wallpaper, display configuration, or dim toggle changes.
        val pillLuminance = if (wallpaperImage != null) {
            key(wallpaperImage, LocalConfiguration.current, wallpaperDimmed) { rememberBackdropLuminance() }
        } else null
        GlasmioBackdropProvider(backdrop = backdrop) {
            Box(Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            // The filter already draws this opaque source. Keep it recorded for
                            // the glass and the Assistant without a second full-screen blend.
                            // The tracking spring can outlive the blur. Release the
                            // sampled layer only after the final transform matches WM.
                            alpha = if (systemBackdrop() || wallpaper.covered?.value == true) 0f else 1f
                        }
                        .layerBackdrop(backdrop, reuseContent = true)
                        .trackBackdropPosition(backdrop),
                ) {
                    if (wallpaperImage != null) {
                        Canvas(Modifier.fillMaxSize()) {
                            val s = wallpaperScale()
                            if (s != 1f) {
                                scale(s, s, Offset(center.x, size.height * pivotY())) { drawWallpaper(wallpaperImage) }
                            } else {
                                drawWallpaper(wallpaperImage)
                            }
                            val dim = wallpaperDim().coerceIn(0f, 1f)
                            if (dim > 0f) drawRect(Color.Black.copy(alpha = dim))
                        }
                    } else {
                        Box(Modifier.fillMaxSize())
                    }
                }
                CompositionLocalProvider(
                    LocalIosAppearance provides true,
                    LocalIosIconPrograms provides remember { IosIconPrograms() },
                    LocalArtworkHighlights provides remember { GlassHighlightCache(16) },
                    LocalIosWallpaper provides wallpaper.takeIf { wallpaperImage != null },
                    LocalIosPillLuminance provides pillLuminance,
                ) {
                    content()
                }
            }
        }
    }
}

internal class IosScene(
    val capture: Modifier,
    val backdrop: Backdrop,
    val directBackdrop: Backdrop = backdrop,
)

/**
 * Personal Assistant can apply its blur across the entire display, including the exposed
 * part of Home. Replay only that slice above the service while the two pages share the screen.
 * The service keeps focus and touch ownership throughout the slide.
 */
@Composable
internal fun Modifier.iosAssistantHomeSlice(launcher: Launcher, assistant: AssistantOverlay): Modifier {
    val sliding by remember(assistant) {
        derivedStateOf { assistant.progress > 0f && assistant.progress < 1f }
    }
    if (!sliding || assistant.blurMode == AssistantOverlay.Blur.NONE) return this
    val wallpaper = LocalIosWallpaper.current?.layer ?: return this
    val foreground = rememberLayerBackdrop()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    LifecycleStartEffect(launcher, wallpaper, foreground, rtl) {
        val manager = launcher.windowManager
        val page = ComposeView(launcher).apply {
            setViewTreeLifecycleOwner(launcher)
            setViewTreeSavedStateRegistryOwner(launcher)
            setContent {
                Canvas(Modifier.fillMaxSize()) {
                    val layer = foreground.graphicsLayer
                    if (layer.isReleased || wallpaper.isReleased || layer.size == IntSize.Zero) return@Canvas
                    val edge = assistant.progress * size.width
                    clipRect(left = if (rtl) 0f else edge, right = if (rtl) size.width - edge else size.width) {
                        drawLayer(wallpaper)
                        drawLayer(layer)
                    }
                }
            }
        }
        val params = LayoutParams(
            LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, LayoutParams.TYPE_APPLICATION,
            LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCHABLE or
                LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS or
                LayoutParams.FLAG_HARDWARE_ACCELERATED or LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            fitInsetsTypes = 0
            softInputMode = LayoutParams.SOFT_INPUT_ADJUST_NOTHING
            layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            windowAnimations = 0
            title = launcher.getString(R.string.app_name)
        }
        val attached = runCatching { manager.addView(page, params) }.isSuccess
        onStopOrDispose {
            page.disposeComposition()
            if (attached) try { manager.removeViewImmediate(page) } catch (_: Throwable) {}
        }
    }
    return layerBackdrop(foreground, reuseContent = true)
}

/** Apply the group opacity and color transform to the same layer that owns the blur.
 * Keep distinct fixed-size layers per downsample bucket so ramping blur never reallocates
 * VkImages across 1x/0.5x/0.25x, and optionally apply [outputScale] on playback without
 * mutating descendant LayoutCoordinates (preserving static glass caches underneath). */
internal fun Modifier.iosSceneBlur(
    radius: () -> Float,
    opacity: () -> Float = { 1f },
    filter: (() -> ColorFilter?)? = null,
    outputScale: (() -> Float)? = null,
    active: State<Boolean>? = null,
) = drawWithCache {
    if (active?.value == false) {
        return@drawWithCache onDrawWithContent { drawContent() }
    }
    var full: GraphicsLayer? = null
    var half: GraphicsLayer? = null
    var quarter: GraphicsLayer? = null
    val width = size.width
    val height = size.height
    onDrawWithContent {
        val px = radius() * density
        val alpha = opacity().coerceIn(0f, 1f)
        val color = filter?.invoke()
        val outScale = outputScale?.invoke() ?: 1f
        if (width < 1f || height < 1f || (px < 1f && alpha >= 0.996f && color == null && outScale == 1f)) {
            drawContent()
            return@onDrawWithContent
        }
        val divisor: Float
        val reduced: GraphicsLayer
        when {
            px < 4f -> {
                divisor = 1f
                reduced = full ?: obtainGraphicsLayer().also {
                    it.clip = true
                    full = it
                }
            }
            px < 12f -> {
                divisor = 2f
                reduced = half ?: obtainGraphicsLayer().also {
                    it.clip = true
                    it.compositingStrategy = androidx.compose.ui.graphics.layer.CompositingStrategy.Offscreen
                    half = it
                }
            }
            else -> {
                divisor = 4f
                reduced = quarter ?: obtainGraphicsLayer().also {
                    it.clip = true
                    it.compositingStrategy = androidx.compose.ui.graphics.layer.CompositingStrategy.Offscreen
                    quarter = it
                }
            }
        }
        val sample = IntSize((width / divisor).roundToInt().coerceAtLeast(1), (height / divisor).roundToInt().coerceAtLeast(1))
        val sx = sample.width / width
        val sy = sample.height / height
        reduced.record(size = sample) {
            scale(sx, sy, Offset.Zero) { this@onDrawWithContent.drawContent() }
        }
        reduced.renderEffect = if (px >= 1f) blurEffect(px / divisor) else null
        reduced.alpha = alpha
        reduced.colorFilter = color
        if (outScale != 1f) {
            scale(outScale, outScale, center) {
                scale(1f / sx, 1f / sy, Offset.Zero) { drawLayer(reduced) }
            }
        } else {
            scale(1f / sx, 1f / sy, Offset.Zero) { drawLayer(reduced) }
        }
    }
}

/** Modal glass samples the rendered icons as well as the wallpaper, outside its own layer. */
@SuppressLint("RestrictedApi")
@Composable
internal fun rememberIosScene(
    underlay: IosScene? = null,
    captureHeight: Dp = Dp.Unspecified,
    opaque: State<Boolean>? = null,
    static: Boolean = false,
    sharedRaster: Boolean = true,
    useDirectUnderlay: Boolean = false,
): IosScene {
    val icons = if (static) rememberStaticLayerBackdrop() else rememberLayerBackdrop()
    val base = (if (useDirectUnderlay) underlay?.directBackdrop else underlay?.backdrop)
        ?: LocalGlassBackdrop.current
    val visibleBase = if (opaque == null) base else rememberConditionalBackdrop(base, remember(opaque) { { !opaque.value } })
    val direct = rememberCombinedBackdrop(visibleBase, icons)
    val backdrop = if (sharedRaster) {
        rememberSharedGlassBackdrop(visibleBase, icons)
    } else {
        direct
    }
    return remember(icons, backdrop, direct, captureHeight) {
        val capture = Modifier.conditionalLayerBackdrop(
            icons, captureEnabled = true, maxCaptureHeight = captureHeight, reuseContent = true,
        ).trackBackdropPosition(icons)
        IosScene(capture, backdrop, direct)
    }
}

/** Downsamples a static wallpaper layer once per (revision, zoom, bucket) so blur sweeps
 * only re-run the small quarter/half-resolution blur filter without re-blitting full-res wallpaper. */
internal fun Modifier.iosWallpaperBlur(
    source: IosWallpaperSource,
    covered: State<Boolean>?,
    radius: () -> Float,
    zoom: () -> Float,
) = drawWithCache {
    if (covered?.value != true) {
        return@drawWithCache onDrawBehind {}
    }
    val width = size.width
    val height = size.height
    val fullCenter = Offset(width * 0.5f, height * 0.5f)
    var full: GraphicsLayer? = null
    var halfBase: GraphicsLayer? = null
    var halfBlur: GraphicsLayer? = null
    var quarterBase: GraphicsLayer? = null
    var quarterBlur: GraphicsLayer? = null
    var halfRev = -1L
    var halfZoom = Float.NaN
    var quarterRev = -1L
    var quarterZoom = Float.NaN
    onDrawBehind {
        if (!covered.value) return@onDrawBehind
        val layer = source.layer
        if (layer.isReleased || layer.size.width <= 0 || width < 1f || height < 1f) return@onDrawBehind
        val px = radius() * density
        val z = zoom()
        val rev = source.backdrop.recordingRevision
        if (px < 1f) {
            if (z != 1f) scale(z, z, fullCenter) { drawLayer(layer) } else drawLayer(layer)
            return@onDrawBehind
        }
        when {
            px < 4f -> {
                val target = full ?: obtainGraphicsLayer().also { it.clip = true; full = it }
                val sample = IntSize(width.roundToInt().coerceAtLeast(1), height.roundToInt().coerceAtLeast(1))
                target.record(size = sample) {
                    if (z != 1f) scale(z, z, fullCenter) { drawLayer(layer) } else drawLayer(layer)
                }
                target.renderEffect = blurEffect(px)
                drawLayer(target)
            }
            px < 12f -> {
                val sample = IntSize((width * 0.5f).roundToInt().coerceAtLeast(1), (height * 0.5f).roundToInt().coerceAtLeast(1))
                val sx = sample.width / width
                val sy = sample.height / height
                val blur = halfBlur ?: obtainGraphicsLayer().also {
                    it.clip = true
                    it.compositingStrategy = androidx.compose.ui.graphics.layer.CompositingStrategy.Offscreen
                    halfBlur = it
                }
                if (z == 1f) {
                    val base = halfBase ?: obtainGraphicsLayer().also {
                        it.clip = true
                        it.compositingStrategy = androidx.compose.ui.graphics.layer.CompositingStrategy.Offscreen
                        halfBase = it
                    }
                    if (halfRev != rev || halfZoom != 1f || base.size != sample) {
                        base.record(size = sample) {
                            scale(sx, sy, Offset.Zero) { drawLayer(layer) }
                        }
                        blur.record(size = sample) { drawLayer(base) }
                        halfRev = rev
                        halfZoom = 1f
                    }
                } else {
                    blur.record(size = sample) {
                        scale(sx, sy, Offset.Zero) { scale(z, z, fullCenter) { drawLayer(layer) } }
                    }
                    halfZoom = z
                }
                blur.renderEffect = blurEffect(px * 0.5f)
                scale(1f / sx, 1f / sy, Offset.Zero) { drawLayer(blur) }
            }
            else -> {
                val sample = IntSize((width * 0.25f).roundToInt().coerceAtLeast(1), (height * 0.25f).roundToInt().coerceAtLeast(1))
                val sx = sample.width / width
                val sy = sample.height / height
                val blur = quarterBlur ?: obtainGraphicsLayer().also {
                    it.clip = true
                    it.compositingStrategy = androidx.compose.ui.graphics.layer.CompositingStrategy.Offscreen
                    quarterBlur = it
                }
                if (z == 1f) {
                    val base = quarterBase ?: obtainGraphicsLayer().also {
                        it.clip = true
                        it.compositingStrategy = androidx.compose.ui.graphics.layer.CompositingStrategy.Offscreen
                        quarterBase = it
                    }
                    if (quarterRev != rev || quarterZoom != 1f || base.size != sample) {
                        base.record(size = sample) {
                            scale(sx, sy, Offset.Zero) { drawLayer(layer) }
                        }
                        blur.record(size = sample) { drawLayer(base) }
                        quarterRev = rev
                        quarterZoom = 1f
                    }
                } else {
                    blur.record(size = sample) {
                        scale(sx, sy, Offset.Zero) { scale(z, z, fullCenter) { drawLayer(layer) } }
                    }
                    quarterZoom = z
                }
                blur.renderEffect = blurEffect(px * 0.25f)
                scale(1f / sx, 1f / sy, Offset.Zero) { drawLayer(blur) }
            }
        }
    }
}

@Composable
internal fun WithIosScene(scene: IosScene?, content: @Composable () -> Unit) {
    if (scene == null) content() else GlasmioBackdropProvider(scene.backdrop, content)
}

/** SBFolderIconImageView samples the wallpaper. SBFolderBackgroundView sees the blurred
 * workspace as it opens. Mix those sources before a single clear lens, including reversals. */
@Composable
internal fun WithFolderScene(scene: IosScene?, motion: FolderMotion, content: @Composable () -> Unit) {
    if (scene == null) {
        content()
        return
    }
    val settledFull by remember(motion) {
        derivedStateOf { motion.expanded && motion.backdrop >= 0.999f }
    }
    val wallpaper = LocalGlassBackdrop.current
    val workspace = rememberBackdrop(scene.backdrop) { drawScene ->
        val alpha = (motion.backdrop * 255f).roundToInt()
        if (alpha == 255) {
            drawScene()
        } else if (alpha > 0) {
            val canvas = drawContext.canvas.nativeCanvas
            val checkpoint = canvas.saveLayerAlpha(null, alpha)
            drawScene()
            canvas.restoreToCount(checkpoint)
        }
    }
    val combined = rememberCombinedBackdrop(wallpaper, workspace)
    GlasmioBackdropProvider(if (settledFull) scene.backdrop else combined, content)
}

/** Shared Clear Liquid Glass surface helper for iOS 27.2 desktop chrome. */
@Composable
internal fun IosGlassChrome(
    modifier: Modifier = Modifier,
    shape: Shape = ContinuousRoundedRectangle(24.dp),
    material: NavigationGlassMaterial = NavigationGlassMaterial.Clear,
    contentAlignment: Alignment = Alignment.Center,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit = {},
) {
    GlassSurface(
        modifier = modifier,
        shape = shape,
        material = material,
        contentAlignment = contentAlignment,
        onClick = onClick,
        content = content,
    )
}

internal const val IOS_ICON_CORNER_RATIO = 0.26f
internal const val IOS_WIDGET_CORNER_RATIO = 0.17f
internal val IOS_FOLDER_EXPANDED_RADIUS: Dp = 38.dp
