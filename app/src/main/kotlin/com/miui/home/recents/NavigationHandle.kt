package com.miui.home.recents

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.app.Service
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Insets
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Binder
import android.util.Log
import android.view.CompositionSamplingListener
import android.view.Display
import android.view.Gravity
import android.view.SurfaceControl
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import kotlin.math.roundToInt

private const val KEYGUARD_SHOWING = 1L shl 6
private const val BOUNCER_SHOWING = 1L shl 3

internal fun navigationHandleVisible(flags: Long): Boolean =
    flags and KEYGUARD_SHOWING == 0L || flags and BOUNCER_SHOWING != 0L

/** The gap between both thresholds keeps mid-tone content from flipping the color on every sample. */
internal fun navigationHandleDark(luma: Float, dark: Boolean): Boolean =
    if (dark) luma > 0.4f else luma > 0.6f

/**
 * AOSP hands the navigation bar to the recents component when taskbar is enabled on phones.
 * SystemUI then creates no window of its own, so the handle and its insets have to come from here.
 */
internal class NavigationHandle(private val service: Service, private val window: WindowManager) {
    private val owner = Binder()
    private var view: HandleView? = null
    private var providers: Any? = null
    private var insetHeight = -1
    private var gestureHeight = -1

    fun attach(lineHidden: Boolean, flags: Long) {
        // HyperOS keeps the handle in SystemUI.
        if (GestureDelayRegion.supported) return
        if (service.checkSelfPermission("android.permission.STATUS_BAR_SERVICE") != PackageManager.PERMISSION_GRANTED) return
        val navigation = if (lineHidden) 0 else dimension("navigation_bar_height", 24f)
        val gestures = dimension("navigation_bar_gesture_height", 32f)
        val current = view
        if (current != null && current.isAttachedToWindow && navigation == insetHeight && gestures == gestureHeight) {
            update(lineHidden, flags)
            return
        }
        runCatching {
            val attributes = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, maxOf(navigation, gestures), NAVIGATION_BAR,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.BOTTOM
                title = "HomeNavigationHandle"
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                fitInsetsTypes = 0
            }
            provideInsets(attributes, navigation, gestures)
            if (current != null && current.parent != null) window.updateViewLayout(current, attributes)
            else view = HandleView(service).also { window.addView(it, attributes) }
            insetHeight = navigation
            gestureHeight = gestures
        }.onFailure {
            Log.w(TAG, "Cannot attach the navigation handle", it)
            if (current == null) view = null
        }
        update(lineHidden, flags)
    }

    fun update(lineHidden: Boolean, flags: Long) {
        view?.shown = !lineHidden && navigationHandleVisible(flags)
    }

    fun detach() {
        view?.let { if (it.parent != null) window.removeViewImmediate(it) }
        view = null
        insetHeight = -1
        gestureHeight = -1
    }

    // WM rejects a change in the number or types of the provided insets, so hiding
    // the line reports an empty navigation bar instead of dropping its provider.
    private fun provideInsets(attributes: WindowManager.LayoutParams, navigation: Int, gestures: Int) {
        val type = Class.forName("android.view.InsetsFrameProvider")
        val create = type.getConstructor(Any::class.java, Integer.TYPE, Integer.TYPE)
        val size = type.getMethod("setInsetsSize", Insets::class.java)
        val bar = create.newInstance(owner, 0, WindowInsets.Type.navigationBars())
        size.invoke(bar, Insets.of(0, 0, 0, navigation))
        type.getMethod("setFlags", Integer.TYPE).invoke(bar, FLAG_SUPPRESS_SCRIM)
        val mandatory = create.newInstance(owner, 0, WindowInsets.Type.mandatorySystemGestures())
        size.invoke(mandatory, Insets.of(0, 0, 0, gestures))
        val array = java.lang.reflect.Array.newInstance(type, 2)
        java.lang.reflect.Array.set(array, 0, bar)
        java.lang.reflect.Array.set(array, 1, mandatory)
        WindowManager.LayoutParams::class.java.getField("providedInsets").set(attributes, array)
    }

    private fun dimension(name: String, fallback: Float): Int {
        val id = service.resources.getIdentifier(name, "dimen", "android")
        return if (id > 0) service.resources.getDimensionPixelSize(id)
        else (fallback * service.resources.displayMetrics.density).roundToInt()
    }

    private class HandleView(private val service: Service) : View(service) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = LIGHT }
        private val colors = ArgbEvaluator()
        private val bounds = Rect()
        private val sampled = Rect()
        private val location = IntArray(2)
        private var sampler: LumaSampler? = null
        private var fade: ValueAnimator? = null
        private var dark = false

        var shown = true
            set(value) {
                if (field == value) return
                field = value
                animate().alpha(if (value) 1f else 0f).setDuration(FADE_MS).start()
                sample()
            }

        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            viewTreeObserver.addOnPreDrawListener {
                sample()
                true
            }
        }

        override fun onDraw(canvas: Canvas) {
            handleBounds()
            val radius = bounds.height() / 2f
            canvas.drawRoundRect(bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(),
                bounds.bottom.toFloat(), radius, radius, paint)
        }

        override fun onDetachedFromWindow() {
            super.onDetachedFromWindow()
            stopSampling()
            fade?.cancel()
        }

        private fun handleBounds() {
            val density = resources.displayMetrics.density
            val length = (108 * density).roundToInt()
            val bottom = height - (10 * density).roundToInt()
            val left = (width - length) / 2
            bounds.set(left, bottom - (4 * density).roundToInt(), left + length, bottom)
        }

        private fun sample() {
            if (!shown || !isAttachedToWindow || width == 0) {
                stopSampling()
                return
            }
            handleBounds()
            getLocationOnScreen(location)
            bounds.offset(location[0], location[1])
            if (sampler != null && bounds == sampled) return
            stopSampling()
            runCatching {
                // Sample only what lies below this window, or the handle would read its own color.
                val root = requireNotNull(View::class.java.getMethod("getViewRootImpl").invoke(this))
                val surface = root.javaClass.getMethod("getSurfaceControl").invoke(root) as SurfaceControl
                if (!surface.isValid) return
                val listener = LumaSampler(service, ::onLuma)
                sampler = listener
                sampled.set(bounds)
                CompositionSamplingListener.register(listener, Display.DEFAULT_DISPLAY, surface, sampled)
            }.onFailure { Log.w(TAG, "Cannot sample the navigation handle background", it) }
        }

        private fun stopSampling() {
            sampler?.let { listener -> runCatching { listener.destroy() } }
            sampler = null
            sampled.setEmpty()
        }

        private fun onLuma(luma: Float) {
            val next = navigationHandleDark(luma, dark)
            if (next == dark || !isAttachedToWindow) return
            dark = next
            fade?.cancel()
            val from = paint.color
            val to = if (next) DARK else LIGHT
            fade = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = FADE_MS
                addUpdateListener {
                    paint.color = colors.evaluate(it.animatedFraction, from, to) as Int
                    invalidate()
                }
                start()
            }
        }
    }

    private class LumaSampler(service: Service, private val receive: (Float) -> Unit) :
        CompositionSamplingListener(service.mainExecutor) {
        override fun onSampleCollected(medianLuma: Float) = receive(medianLuma)
    }

    private companion object {
        const val TAG = "HomeNavigationHandle"
        const val NAVIGATION_BAR = 2019
        const val FLAG_SUPPRESS_SCRIM = 1
        const val FADE_MS = 120L
        const val LIGHT = 0xEBFFFFFF.toInt()
        const val DARK = 0x99000000.toInt()
    }
}
