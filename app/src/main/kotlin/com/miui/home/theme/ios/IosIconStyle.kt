package com.miui.home.theme.ios

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import com.miui.home.model.HomeState
import com.miui.home.model.Preference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

internal enum class IosIconStyleMode(val key: String) {
    Default("default"),
    Dark("dark"),
    Clear("clear"),
    Tinted("tinted");

    companion object {
        fun fromKey(key: String): IosIconStyleMode = entries.firstOrNull { it.key == key } ?: Default
    }
}

internal enum class IosIconStyleVariant(val key: String) {
    Auto("auto"),
    Always("always"),
    Light("light"),
    Dark("dark");

    companion object {
        fun fromKey(key: String, fallback: IosIconStyleVariant): IosIconStyleVariant =
            entries.firstOrNull { it.key == key } ?: fallback
    }
}

@Immutable
internal data class IosIconStyleState(
    val mode: IosIconStyleMode = IosIconStyleMode.Default,
    val darkVariant: IosIconStyleVariant = IosIconStyleVariant.Always,
    val clearVariant: IosIconStyleVariant = IosIconStyleVariant.Auto,
    val tintedVariant: IosIconStyleVariant = IosIconStyleVariant.Auto,
    val tintHue: Float = 210f,
    val tintLuma: Float = 0.65f,
    val wallpaperDim: Boolean = false,
    val largeIcons: Boolean = false,
) {
    fun effectiveDark(systemDark: Boolean): Boolean = when (mode) {
        IosIconStyleMode.Default -> false
        IosIconStyleMode.Dark -> darkVariant == IosIconStyleVariant.Always || systemDark
        IosIconStyleMode.Clear -> when (clearVariant) {
            IosIconStyleVariant.Dark -> true
            IosIconStyleVariant.Light -> false
            else -> systemDark
        }
        IosIconStyleMode.Tinted -> when (tintedVariant) {
            IosIconStyleVariant.Dark -> true
            IosIconStyleVariant.Light -> false
            else -> systemDark
        }
    }

    /** True when the icon surface actually modifies icon pixels beyond default full-color icons. */
    fun isStyled(systemDark: Boolean): Boolean = when (mode) {
        IosIconStyleMode.Default -> false
        IosIconStyleMode.Dark -> effectiveDark(systemDark)
        IosIconStyleMode.Clear, IosIconStyleMode.Tinted -> true
    }

    val tintColor: Color get() = iosTintColor(tintHue, tintLuma)

    companion object {
        val Default = IosIconStyleState()
    }
}

private fun hsvToColor(hue: Float, saturation: Float, value: Float): Color {
    val h = ((hue % 360f) + 360f) % 360f
    val s = saturation.coerceIn(0f, 1f)
    val v = value.coerceIn(0f, 1f)
    val c = v * s
    val x = c * (1f - abs((h / 60f) % 2f - 1f))
    val m = v - c
    val (r, g, b) = when {
        h < 60f -> Triple(c, x, 0f)
        h < 120f -> Triple(x, c, 0f)
        h < 180f -> Triple(0f, c, x)
        h < 240f -> Triple(0f, x, c)
        h < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return Color((r + m).coerceIn(0f, 1f), (g + m).coerceIn(0f, 1f), (b + m).coerceIn(0f, 1f), 1f)
}

internal fun iosTintColor(hue: Float, luma: Float): Color {
    val intensity = luma.coerceIn(0f, 1f)
    return hsvToColor(hue, 0.14f + 0.86f * intensity, 0.98f - 0.10f * intensity)
}

internal fun iosHueColor(hue: Float): Color = hsvToColor(hue, 0.92f, 0.98f)

internal fun HomeState.iosIconStyle(): IosIconStyleState = IosIconStyleState(
    mode = IosIconStyleMode.fromKey(get(Preference.IOS_ICON_STYLE)),
    darkVariant = IosIconStyleVariant.fromKey(get(Preference.IOS_ICON_VARIANT_DARK), IosIconStyleVariant.Always),
    clearVariant = IosIconStyleVariant.fromKey(get(Preference.IOS_ICON_VARIANT_CLEAR), IosIconStyleVariant.Auto),
    tintedVariant = IosIconStyleVariant.fromKey(get(Preference.IOS_ICON_VARIANT_TINTED), IosIconStyleVariant.Auto),
    tintHue = get(Preference.IOS_TINT_HUE).toFloatOrNull()?.coerceIn(0f, 360f) ?: 210f,
    tintLuma = get(Preference.IOS_TINT_LUMA).toFloatOrNull()?.coerceIn(0f, 1f) ?: 0.65f,
    wallpaperDim = enabled(Preference.IOS_WALLPAPER_DIM),
    largeIcons = enabled(Preference.IOS_LARGE_ICONS),
)

/**
 * Matches SBHIconManager's wallpaper-dim auto-sync rule when switching Home Screen style presets.
 */
internal fun iosAutoWallpaperDim(
    previous: IosIconStyleState,
    next: IosIconStyleState,
    systemDark: Boolean,
): Boolean {
    if (previous.mode == next.mode &&
        previous.darkVariant == next.darkVariant &&
        previous.clearVariant == next.clearVariant &&
        previous.tintedVariant == next.tintedVariant
    ) {
        return next.wallpaperDim
    }
    return when (next.mode) {
        IosIconStyleMode.Default -> false
        IosIconStyleMode.Dark -> next.effectiveDark(systemDark)
        IosIconStyleMode.Clear, IosIconStyleMode.Tinted -> {
            if (next.effectiveDark(systemDark) && !previous.effectiveDark(systemDark)) true
            else if (!next.effectiveDark(systemDark) && previous.effectiveDark(systemDark)) false
            else next.wallpaperDim
        }
    }
}

internal val LocalIosIconStyle = compositionLocalOf { IosIconStyleState.Default }

internal enum class IosBitmapStyleTarget {
    Dark,
    ClearLight,
    ClearDark,
    TintedLightTemplate,
    TintedDarkTemplate,
}

private enum class IconPlateKind { LightCard, ColorPlate, DarkOrComplex }

private data class StyleCacheKey(val bitmapId: Int, val width: Int, val height: Int, val target: IosBitmapStyleTarget)

private object IosStyledIconCache {
    private val cache = LruCache<StyleCacheKey, Bitmap>(160)

    fun key(bitmap: Bitmap, target: IosBitmapStyleTarget) =
        StyleCacheKey(System.identityHashCode(bitmap), bitmap.width, bitmap.height, target)

    fun get(bitmap: Bitmap, target: IosBitmapStyleTarget): Bitmap? = cache.get(key(bitmap, target))

    fun getOrRender(bitmap: Bitmap, target: IosBitmapStyleTarget): Bitmap {
        val k = key(bitmap, target)
        cache.get(k)?.let { if (!it.isRecycled) return it }
        val rendered = renderStyledIconBitmap(bitmap, target)
        cache.put(k, rendered)
        return rendered
    }
}

/** Refractive Liquid Glass plate configuration for Clear & Tinted icons and widgets. */
@Immutable
internal data class IosGlassPlateSpec(
    val dark: Boolean,
    val tintWash: Color = Color.Transparent,
)

/** Resolved display bitmap + optional 120Hz GPU tint ColorFilter + Liquid Glass plate for [AppIcon]. */
internal data class ResolvedIosIcon(
    val bitmap: Bitmap,
    val colorFilter: ColorFilter?,
    val glassPlate: IosGlassPlateSpec? = null,
)

/** Styling specification for iOS Home Screen widgets (`Dark` / `Clear` / `Tinted`). */
@Immutable
internal data class IosWidgetStyleSpec(
    val glassPlate: IosGlassPlateSpec?,
    val matrix: ColorMatrix?,
    val contentAlpha: Float,
) {
    val colorFilter: ColorFilter? get() = matrix?.let(ColorFilter::colorMatrix)
}

internal fun iosWidgetStyleSpec(style: IosIconStyleState, systemDark: Boolean): IosWidgetStyleSpec? {
    if (!style.isStyled(systemDark)) return null
    val effectiveDark = style.effectiveDark(systemDark)
    return when (style.mode) {
        IosIconStyleMode.Default -> null
        IosIconStyleMode.Dark -> IosWidgetStyleSpec(
            glassPlate = null,
            matrix = ColorMatrix().apply {
                setToSaturation(1.06f)
                timesAssign(ColorMatrix(floatArrayOf(
                    0.82f, 0f, 0f, 0f, -4f,
                    0f, 0.82f, 0f, 0f, -4f,
                    0f, 0f, 0.82f, 0f, -2f,
                    0f, 0f, 0f, 1f, 0f,
                )))
            },
            contentAlpha = 1f,
        )
        IosIconStyleMode.Clear -> if (effectiveDark) {
            IosWidgetStyleSpec(
                glassPlate = IosGlassPlateSpec(dark = true, tintWash = Color.Black.copy(alpha = 0.14f)),
                matrix = ColorMatrix(floatArrayOf(
                    0.18f, 0.60f, 0.06f, 0f, 8f,
                    0.18f, 0.60f, 0.06f, 0f, 9f,
                    0.18f, 0.60f, 0.06f, 0f, 12f,
                    0f, 0f, 0f, 1f, 0f,
                )),
                contentAlpha = 0.66f,
            )
        } else {
            IosWidgetStyleSpec(
                glassPlate = IosGlassPlateSpec(dark = false, tintWash = Color.White.copy(alpha = 0.08f)),
                matrix = ColorMatrix(floatArrayOf(
                    0.22f, 0.72f, 0.08f, 0f, 18f,
                    0.22f, 0.72f, 0.08f, 0f, 19f,
                    0.22f, 0.72f, 0.08f, 0f, 22f,
                    0f, 0f, 0f, 1f, 0f,
                )),
                contentAlpha = 0.56f,
            )
        }
        IosIconStyleMode.Tinted -> {
            val tint = style.tintColor
            val r = tint.red
            val g = tint.green
            val b = tint.blue
            if (effectiveDark) {
                IosWidgetStyleSpec(
                    glassPlate = IosGlassPlateSpec(dark = true, tintWash = tint.copy(alpha = 0.18f)),
                    matrix = ColorMatrix(floatArrayOf(
                        0.2126f * r * 1.02f, 0.7152f * r * 1.02f, 0.0722f * r * 1.02f, 0f, 10f + 10f * r,
                        0.2126f * g * 1.02f, 0.7152f * g * 1.02f, 0.0722f * g * 1.02f, 0f, 10f + 10f * g,
                        0.2126f * b * 1.02f, 0.7152f * b * 1.02f, 0.0722f * b * 1.02f, 0f, 12f + 10f * b,
                        0f, 0f, 0f, 1f, 0f,
                    )),
                    contentAlpha = 0.84f,
                )
            } else {
                val lr = 0.24f + 0.76f * r
                val lg = 0.24f + 0.76f * g
                val lb = 0.24f + 0.76f * b
                IosWidgetStyleSpec(
                    glassPlate = IosGlassPlateSpec(dark = false, tintWash = tint.copy(alpha = 0.24f)),
                    matrix = ColorMatrix(floatArrayOf(
                        0.2126f * lr, 0.7152f * lr, 0.0722f * lr, 0f, 24f * r + 10f,
                        0.2126f * lg, 0.7152f * lg, 0.0722f * lg, 0f, 24f * g + 10f,
                        0.2126f * lb, 0.7152f * lb, 0.0722f * lb, 0f, 24f * b + 10f,
                        0f, 0f, 0f, 1f, 0f,
                    )),
                    contentAlpha = 0.70f,
                )
            }
        }
    }
}

@Composable
internal fun rememberIosWidgetStyle(): IosWidgetStyleSpec? {
    if (!LocalIosAppearance.current) return null
    val style = LocalIosIconStyle.current
    val systemDark = isSystemInDarkTheme()
    return remember(style, systemDark) { iosWidgetStyleSpec(style, systemDark) }
}

@Composable
internal fun rememberIosStyledIcon(source: Bitmap): ResolvedIosIcon {
    val ios = LocalIosAppearance.current
    if (!ios) return ResolvedIosIcon(source, null)
    val style = LocalIosIconStyle.current
    val systemDark = isSystemInDarkTheme()
    if (!style.isStyled(systemDark)) return ResolvedIosIcon(source, null)

    val effectiveDark = style.effectiveDark(systemDark)
    val target = when (style.mode) {
        IosIconStyleMode.Dark -> IosBitmapStyleTarget.Dark
        IosIconStyleMode.Clear -> if (effectiveDark) IosBitmapStyleTarget.ClearDark else IosBitmapStyleTarget.ClearLight
        IosIconStyleMode.Tinted -> if (effectiveDark) IosBitmapStyleTarget.TintedDarkTemplate else IosBitmapStyleTarget.TintedLightTemplate
        IosIconStyleMode.Default -> return ResolvedIosIcon(source, null)
    }

    val cached = remember(source, target) { IosStyledIconCache.get(source, target) }
    val styledBitmap = cached ?: produceState(initialValue = source, source, target) {
        value = withContext(Dispatchers.Default) {
            runCatching { IosStyledIconCache.getOrRender(source, target) }.getOrDefault(source)
        }
    }.value

    val tint = style.tintColor
    val tintFilter = if (style.mode == IosIconStyleMode.Tinted) {
        remember(tint, effectiveDark) { iosTintColorFilter(tint, effectiveDark) }
    } else null

    val glassPlate = when (style.mode) {
        IosIconStyleMode.Clear -> IosGlassPlateSpec(
            dark = effectiveDark,
            tintWash = if (effectiveDark) Color.Black.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.08f),
        )
        IosIconStyleMode.Tinted -> IosGlassPlateSpec(
            dark = effectiveDark,
            tintWash = tint.copy(alpha = if (effectiveDark) 0.18f else 0.24f),
        )
        else -> null
    }

    return ResolvedIosIcon(styledBitmap, tintFilter, glassPlate)
}

/**
 * Pure GPU 4x5 ColorMatrix mapping a cached grayscale Tinted template bitmap to any live Hue/Luma
 * color at 120Hz without re-rendering icon bitmaps while dragging sliders.
 */
internal fun iosTintColorFilter(tint: Color, dark: Boolean): ColorFilter {
    val r = tint.red
    val g = tint.green
    val b = tint.blue
    val matrix = if (dark) {
        // Dark Tinted: plate v≈0.12 maps to deep tinted charcoal; glyph v≈0.95 glows vividly in tint.
        floatArrayOf(
            r * 1.04f, 0f, 0f, 0f, 10f + 12f * r,
            0f, g * 1.04f, 0f, 0f, 10f + 12f * g,
            0f, 0f, b * 1.04f, 0f, 12f + 12f * b,
            0f, 0f, 0f, 1f, 0f,
        )
    } else {
        // Light Tinted: translucent tinted glass plate + bright luminous tinted-white emblem.
        val lr = 0.24f + 0.76f * r
        val lg = 0.24f + 0.76f * g
        val lb = 0.24f + 0.76f * b
        floatArrayOf(
            lr, 0f, 0f, 0f, 22f * (1f - r * 0.4f),
            0f, lg, 0f, 0f, 22f * (1f - g * 0.4f),
            0f, 0f, lb, 0f, 22f * (1f - b * 0.4f),
            0f, 0f, 0f, 1f, 0f,
        )
    }
    return ColorFilter.colorMatrix(ColorMatrix(matrix))
}

private fun renderStyledIconBitmap(source: Bitmap, target: IosBitmapStyleTarget): Bitmap {
    val maxSide = 192
    val needsScale = source.width > maxSide || source.height > maxSide
    val soft = when {
        source.config == Bitmap.Config.HARDWARE -> source.copy(Bitmap.Config.ARGB_8888, false) ?: source
        else -> source
    }
    val working = if (needsScale) {
        val scale = maxSide.toFloat() / max(soft.width, soft.height).coerceAtLeast(1)
        Bitmap.createScaledBitmap(
            soft,
            (soft.width * scale).roundToInt().coerceAtLeast(1),
            (soft.height * scale).roundToInt().coerceAtLeast(1),
            true,
        )
    } else soft

    val w = working.width
    val h = working.height
    val pixels = IntArray(w * h)
    working.getPixels(pixels, 0, w, 0, 0, w, h)
    if (working !== soft) working.recycle()
    if (soft !== source) soft.recycle()

    val out = styleIosIconPixels(pixels, w, h, target)
    return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
}

/**
 * Pure ARGB pixel styling algorithm compatible with both default Android/HyperOS icons and
 * custom MIUI theme icons. Directly unit-testable on JVM without Android Graphics/GPU dependencies.
 */
internal fun styleIosIconPixels(
    pixels: IntArray,
    width: Int,
    height: Int,
    target: IosBitmapStyleTarget,
): IntArray {
    if (width <= 0 || height <= 0 || pixels.size < width * height) return pixels.copyOf()
    val count = width * height
    val out = IntArray(count)

    // 1. Sample safe inner perimeter (bottom + left + right weighted so header-bar icons like
    // Calendar/Notes still identify their main card background accurately).
    val samplesR = FloatArray(20)
    val samplesG = FloatArray(20)
    val samplesB = FloatArray(20)
    var sampleCount = 0

    fun addSample(x: Int, y: Int) {
        if (sampleCount >= samplesR.size) return
        val px = pixels[y.coerceIn(0, height - 1) * width + x.coerceIn(0, width - 1)]
        val a = (px ushr 24) and 0xFF
        if (a < 200) return
        samplesR[sampleCount] = ((px ushr 16) and 0xFF) / 255f
        samplesG[sampleCount] = ((px ushr 8) and 0xFF) / 255f
        samplesB[sampleCount] = (px and 0xFF) / 255f
        sampleCount++
    }

    val insetX = (width * 0.13f).roundToInt().coerceIn(1, (width / 3).coerceAtLeast(1))
    val insetY = (height * 0.13f).roundToInt().coerceIn(1, (height / 3).coerceAtLeast(1))
    val midX = width / 2
    val midY = height / 2
    val q1X = (width * 0.28f).roundToInt()
    val q3X = (width * 0.72f).roundToInt()
    val q1Y = (height * 0.28f).roundToInt()
    val q3Y = (height * 0.72f).roundToInt()

    // Bottom edge (weighted 2x for Calendar/Notes header resilience), left/right edges, and top corners
    addSample(insetX, height - 1 - insetY)
    addSample(q1X, height - 1 - insetY)
    addSample(midX, height - 1 - insetY)
    addSample(q3X, height - 1 - insetY)
    addSample(width - 1 - insetX, height - 1 - insetY)
    addSample(insetX, q3Y)
    addSample(insetX, midY)
    addSample(insetX, q1Y)
    addSample(width - 1 - insetX, q3Y)
    addSample(width - 1 - insetX, midY)
    addSample(width - 1 - insetX, q1Y)
    addSample(insetX, insetY)
    addSample(width - 1 - insetX, insetY)

    // Pick the medoid sample (minimizing total RGB distance to all other perimeter samples)
    var bgR = 0.5f
    var bgG = 0.5f
    var bgB = 0.5f
    var bgSpread = 0.5f
    if (sampleCount > 0) {
        var bestIdx = 0
        var bestSum = Float.MAX_VALUE
        for (i in 0 until sampleCount) {
            var sum = 0f
            for (j in 0 until sampleCount) {
                val dr = samplesR[i] - samplesR[j]
                val dg = samplesG[i] - samplesG[j]
                val db = samplesB[i] - samplesB[j]
                sum += sqrt(dr * dr + dg * dg + db * db)
            }
            if (sum < bestSum) {
                bestSum = sum
                bestIdx = i
            }
        }
        bgR = samplesR[bestIdx]
        bgG = samplesG[bestIdx]
        bgB = samplesB[bestIdx]
        bgSpread = if (sampleCount > 1) bestSum / (sampleCount - 1) else 0f
    }

    val bgLuma = 0.2126f * bgR + 0.7152f * bgG + 0.0722f * bgB
    val bgMax = max(bgR, max(bgG, bgB))
    val bgMin = min(bgR, min(bgG, bgB))
    val bgChroma = bgMax - bgMin

    val plateKind = when {
        bgSpread < 0.18f && bgLuma > 0.72f && bgChroma < 0.18f -> IconPlateKind.LightCard
        bgSpread < 0.24f && bgChroma >= 0.16f -> IconPlateKind.ColorPlate
        else -> IconPlateKind.DarkOrComplex
    }

    // Vibrant brand color for ColorPlate icons (used to illuminate white glyphs on dark charcoal plates)
    val brandR: Float
    val brandG: Float
    val brandB: Float
    run {
        val peak = bgMax.coerceAtLeast(0.01f)
        val nr = (bgR / peak).coerceIn(0f, 1f)
        val ng = (bgG / peak).coerceIn(0f, 1f)
        val nb = (bgB / peak).coerceIn(0f, 1f)
        val nl = 0.2126f * nr + 0.7152f * ng + 0.0722f * nb
        brandR = (nl + (nr - nl) * 1.18f).coerceIn(0.08f, 1f)
        brandG = (nl + (ng - nl) * 1.18f).coerceIn(0.08f, 1f)
        brandB = (nl + (nb - nl) * 1.18f).coerceIn(0.08f, 1f)
    }

    // 2. Measure luminance range & raw foreground coverage in central area so subtle or richly
    // illustrated theme icons never collapse into uniform plates.
    var minLuma = 1f
    var maxLuma = 0f
    var fgCoverageSum = 0f
    var centerSamples = 0
    val stepY = max(1, height / 24)
    val stepX = max(1, width / 24)
    val cy0 = (height * 0.18f).roundToInt()
    val cy1 = (height * 0.82f).roundToInt()
    val cx0 = (width * 0.18f).roundToInt()
    val cx1 = (width * 0.82f).roundToInt()
    var yProbe = cy0
    while (yProbe < cy1) {
        var xProbe = cx0
        while (xProbe < cx1) {
            val px = pixels[yProbe * width + xProbe]
            if (((px ushr 24) and 0xFF) >= 128) {
                val r = ((px ushr 16) and 0xFF) / 255f
                val g = ((px ushr 8) and 0xFF) / 255f
                val b = (px and 0xFF) / 255f
                val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
                if (luma < minLuma) minLuma = luma
                if (luma > maxLuma) maxLuma = luma
                val dr = r - bgR
                val dg = g - bgG
                val db = b - bgB
                val dist = sqrt(dr * dr + dg * dg + db * db)
                fgCoverageSum += smoothstep(0.09f, 0.30f, dist)
                centerSamples++
            }
            xProbe += stepX
        }
        yProbe += stepY
    }
    val lumaSpan = (maxLuma - minLuma).coerceAtLeast(0.15f)
    val avgFgCoverage = if (centerSamples > 0) fgCoverageSum / centerSamples else 0.5f
    // When bgSpread is high or nearly the whole center differs from perimeter (rich theme artwork),
    // blend normalized luminance relief into the foreground mask to keep every detail crisp.
    val complexThemeWeight = when {
        plateKind == IconPlateKind.DarkOrComplex -> 0.55f
        avgFgCoverage > 0.78f -> 0.45f
        avgFgCoverage < 0.06f -> 0.65f
        else -> 0.15f
    }

    val invH = 1f / max(1, height - 1)

    for (y in 0 until height) {
        val gradT = y * invH
        // Subtle vertical iOS dark charcoal gradient (#2A2B30 -> #141418)
        val darkPlateR = lerp(0.165f, 0.082f, gradT)
        val darkPlateG = lerp(0.168f, 0.085f, gradT)
        val darkPlateB = lerp(0.188f, 0.100f, gradT)
        val rowOffset = y * width

        for (x in 0 until width) {
            val px = pixels[rowOffset + x]
            val aInt = (px ushr 24) and 0xFF
            if (aInt <= 1) {
                out[rowOffset + x] = 0
                continue
            }
            val alpha = aInt / 255f
            val r = ((px ushr 16) and 0xFF) / 255f
            val g = ((px ushr 8) and 0xFF) / 255f
            val b = (px and 0xFF) / 255f

            val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
            val mx = max(r, max(g, b))
            val mn = min(r, min(g, b))
            val chroma = mx - mn

            val dr = r - bgR
            val dg = g - bgG
            val db = b - bgB
            val distFromBg = sqrt(dr * dr + dg * dg + db * db)
            val lumaDiff = abs(luma - bgLuma)
            val chromaDiff = abs(chroma - bgChroma)

            val rawFg = smoothstep(
                0.08f,
                0.30f,
                max(distFromBg * 0.88f, max(lumaDiff * 1.15f, chromaDiff * 0.95f)),
            )
            val normLuma = ((luma - minLuma) / lumaSpan).coerceIn(0f, 1f)
            // For dark backgrounds, brighter pixels are foreground; for light backgrounds, darker/more chromatic pixels are foreground.
            val lumaReliefFg = if (bgLuma > 0.55f) max(1f - normLuma, chroma * 1.15f).coerceIn(0f, 1f) else normLuma
            val fg = lerp(rawFg, max(rawFg * 0.75f, lumaReliefFg), complexThemeWeight).coerceIn(0f, 1f)

            var outR: Float
            var outG: Float
            var outB: Float
            var outA = alpha

            when (target) {
                IosBitmapStyleTarget.Dark -> when (plateKind) {
                    IconPlateKind.LightCard -> {
                        val invMono = (1f - luma).coerceIn(0f, 1f)
                        val monoR = lerp(darkPlateR, 0.94f, invMono)
                        val monoG = lerp(darkPlateG, 0.95f, invMono)
                        val monoB = lerp(darkPlateB, 0.97f, invMono)
                        val satBoost = 1.14f
                        val vivR = (luma + (r - luma) * satBoost).coerceIn(0f, 1f)
                        val vivG = (luma + (g - luma) * satBoost).coerceIn(0f, 1f)
                        val vivB = (luma + (b - luma) * satBoost).coerceIn(0f, 1f)
                        val colorWeight = smoothstep(0.10f, 0.26f, chroma)
                        val fgR = lerp(monoR, vivR, colorWeight)
                        val fgG = lerp(monoG, vivG, colorWeight)
                        val fgB = lerp(monoB, vivB, colorWeight)
                        outR = lerp(darkPlateR, fgR, fg)
                        outG = lerp(darkPlateG, fgG, fg)
                        outB = lerp(darkPlateB, fgB, fg)
                    }
                    IconPlateKind.ColorPlate -> {
                        // iOS Dark Mode style: dark charcoal plate + luminous brand-colored glyph!
                        val pR = lerp(darkPlateR, brandR * 0.26f, 0.14f)
                        val pG = lerp(darkPlateG, brandG * 0.26f, 0.14f)
                        val pB = lerp(darkPlateB, brandB * 0.26f, 0.14f)
                        val isNeutralLightGlyph = smoothstep(0.55f, 0.85f, luma) * (1f - smoothstep(0.08f, 0.25f, chroma))
                        val brandGlow = 0.78f + 0.22f * luma
                        val fgR = lerp((luma + (r - luma) * 1.10f).coerceIn(0f, 1f), (brandR * brandGlow).coerceIn(0f, 1f), isNeutralLightGlyph)
                        val fgG = lerp((luma + (g - luma) * 1.10f).coerceIn(0f, 1f), (brandG * brandGlow).coerceIn(0f, 1f), isNeutralLightGlyph)
                        val fgB = lerp((luma + (b - luma) * 1.10f).coerceIn(0f, 1f), (brandB * brandGlow).coerceIn(0f, 1f), isNeutralLightGlyph)
                        outR = lerp(pR, fgR, fg)
                        outG = lerp(pG, fgG, fg)
                        outB = lerp(pB, fgB, fg)
                    }
                    IconPlateKind.DarkOrComplex -> {
                        // Preserve rich theme artwork with dark-mode tone mapping (gamma + contrast).
                        val gain = lerp(0.74f, 0.90f, fg)
                        outR = (r.pow(1.18f) * gain).coerceIn(0f, 1f)
                        outG = (g.pow(1.18f) * gain).coerceIn(0f, 1f)
                        outB = (b.pow(1.18f) * gain).coerceIn(0f, 1f)
                    }
                }

                IosBitmapStyleTarget.ClearLight -> {
                    // Transparent plate so real refractive IosDesktopGlass shows behind the crisp frosted emblem.
                    val relief = 0.84f + 0.16f * normLuma
                    outR = relief
                    outG = (relief * 1.005f).coerceIn(0f, 1f)
                    outB = (relief * 1.02f).coerceIn(0f, 1f)
                    outA = (fg * 0.94f) * alpha
                }

                IosBitmapStyleTarget.ClearDark -> {
                    // Transparent plate over smoked dark refractive IosDesktopGlass + bright silver-white emblem.
                    val relief = 0.80f + 0.20f * normLuma
                    outR = relief
                    outG = (relief * 1.005f).coerceIn(0f, 1f)
                    outB = (relief * 1.02f).coerceIn(0f, 1f)
                    outA = (fg * 0.95f) * alpha
                }

                IosBitmapStyleTarget.TintedDarkTemplate -> {
                    // Transparent plate over smoked dark tinted IosDesktopGlass + vivid glowing tinted emblem.
                    val glyphV = 0.72f + 0.28f * normLuma
                    outR = glyphV
                    outG = glyphV
                    outB = glyphV
                    outA = lerp(0.06f, 0.97f, fg) * alpha
                }

                IosBitmapStyleTarget.TintedLightTemplate -> {
                    // Transparent plate over bright tinted IosDesktopGlass + luminous frosted tinted emblem.
                    val glyphV = 0.88f + 0.12f * normLuma
                    outR = glyphV
                    outG = glyphV
                    outB = glyphV
                    outA = (fg * 0.95f) * alpha
                }
            }

            val aOut = (outA * 255f).roundToInt().coerceIn(0, 255)
            val rOut = (outR * 255f).roundToInt().coerceIn(0, 255)
            val gOut = (outG * 255f).roundToInt().coerceIn(0, 255)
            val bOut = (outB * 255f).roundToInt().coerceIn(0, 255)
            out[rowOffset + x] = (aOut shl 24) or (rOut shl 16) or (gOut shl 8) or bOut
        }
    }
    return out
}

private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}
