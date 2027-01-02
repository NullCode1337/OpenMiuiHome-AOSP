package com.android.systemui.fsgesture

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.kyant.capsule.ContinuousCapsule
import com.kyant.shapes.RoundedRectangle
import com.miui.home.R
import com.miui.home.home
import com.miui.home.ui.HomeTheme
import com.miui.home.ui.Illustration
import com.miui.home.ui.MotionIllustration
import com.miui.home.ui.drawContinuousRect
import com.miui.home.ui.launcherDensity
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Back
import top.yukonga.miuix.kmp.icon.symbol.ChevronBackward
import top.yukonga.miuix.kmp.icon.symbol.HomeScreen
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.icon.symbol.RecentTasks
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.abs
import kotlin.math.sign

class HomeDemoAct : GesturePractice()
class FsGestureBackDemoActivity : GesturePractice()
class AppQuickSwitchActivity : GesturePractice()
class DemoIntroduceAct : GesturePractice()
class DemoFinishAct : GesturePractice()

private const val COURSE = "DEMO_FULLY_SHOW"

abstract class GesturePractice : ComponentActivity() {
    private val motion = PracticeMotion()
    private val hideLine by lazy { Settings.Global.getInt(contentResolver, "hide_gesture_line", 0) == 1 }
    private val lessonInput: (MotionEvent) -> Boolean = { event ->
        val decor = window.decorView
        if (hasWindowFocus() && decor.display?.displayId == android.view.Display.DEFAULT_DISPLAY) handle(event, true) else false
    }

    private val fullCourse get() = intent.getStringExtra("DEMO_TYPE") == COURSE
    private val right get() = intent.getIntExtra("DEMO_STEP", 1) == 2
    private val lesson: Lesson? get() = when (this) {
        is AppQuickSwitchActivity -> Lesson.SWITCH
        is FsGestureBackDemoActivity -> Lesson.BACK
        is HomeDemoAct -> when {
            intent.getStringExtra("DEMO_TYPE") == "DEMO_TO_RECENTTASK" -> Lesson.RECENTS
            fullCourse && intent.getIntExtra("FULLY_SHOW_STEP", 1) == 2 -> Lesson.RECENTS
            else -> Lesson.HOME
        }
        else -> null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val current = lesson
        if (current != null) {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
        setContent {
            HomeTheme(wallpaper = false) {
                CompositionLocalProvider(LocalDensity provides launcherDensity()) {
                    if (current == null) {
                        GuideBook(this@GesturePractice is DemoFinishAct, ::finish) {
                            advance(Intent(this, HomeDemoAct::class.java)
                                .putExtra("DEMO_TYPE", COURSE).putExtra("FULLY_SHOW_STEP", 1))
                        }
                    } else Practice(current, right, hideLine, motion, ::finish) { complete(current) }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (lesson != null) home.gestureLesson = lessonInput
    }

    override fun onPause() {
        if (home.gestureLesson === lessonInput) home.gestureLesson = null
        motion.cancel()
        super.onPause()
    }

    private fun handle(event: MotionEvent, monitored: Boolean): Boolean {
        val current = lesson ?: return false
        val decor = window.decorView
        return motion.input(event, monitored, current, right, hideLine,
            decor.width.toFloat(), decor.height.toFloat(), resources.displayMetrics.density)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean =
        handle(event, false) || super.dispatchTouchEvent(event)

    private fun complete(current: Lesson) {
        val next = when {
            current == Lesson.BACK && !right -> Intent(this, FsGestureBackDemoActivity::class.java)
                .putExtra("DEMO_STEP", 2)
            !fullCourse -> null
            current == Lesson.HOME -> Intent(this, HomeDemoAct::class.java).putExtra("FULLY_SHOW_STEP", 2)
            current == Lesson.RECENTS -> Intent(this, FsGestureBackDemoActivity::class.java).putExtra("DEMO_STEP", 1)
            else -> Intent(this, DemoFinishAct::class.java)
        }
        if (next == null) finish()
        else advance(next.putExtra("DEMO_TYPE", intent.getStringExtra("DEMO_TYPE")))
    }

    private fun advance(target: Intent) {
        if (isFinishing) return
        startActivity(target.putExtra("IS_FROM_PROVISION", intent.getBooleanExtra("IS_FROM_PROVISION", false)))
        finish()
    }
}

@Composable
private fun GuideBook(finished: Boolean, close: () -> Unit, start: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val tint = if (isSystemInDarkTheme()) Color(0xFF162339) else Color(0xFFE0EDFF)
    Column(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(tint, colors.surface))).systemBarsPadding()) {
        GlassIconButton(onClick = close, modifier = Modifier.padding(start = 12.dp, top = 6.dp)) {
            Icon(MiuixIcons.Symbol.ChevronBackward.toImageVector(), stringResource(R.string.back),
                Modifier.size(27.dp), tint = colors.onSurface)
        }
        Column(Modifier.widthIn(max = 610.dp).fillMaxWidth().weight(1f).align(Alignment.CenterHorizontally)
            .verticalScroll(rememberScrollState()).padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = if (finished) Arrangement.Center else Arrangement.Top) {
            if (finished) {
                val image = Modifier.size(96.dp)
                MotionIllustration("fsg_demo_finish", image) {
                    Icon(MiuixIcons.Symbol.Ok.toImageVector(), null,
                        image.background(colors.primary, ContinuousCapsule).padding(21.dp), tint = Color.White)
                }
                Spacer(Modifier.height(28.dp))
                Text(stringResource(R.string.gesture_finish), fontSize = 28.sp, fontWeight = FontWeight.Medium)
                Text(stringResource(R.string.gesture_see_more), Modifier.padding(top = 6.dp),
                    fontSize = 17.sp, lineHeight = 24.sp, textAlign = TextAlign.Center, color = colors.onSurfaceSecondary)
            } else {
                Spacer(Modifier.height(59.dp))
                Text(stringResource(R.string.gesture_introduction), fontSize = 32.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(72.dp))
                GuideEntry(MiuixIcons.Symbol.HomeScreen.toImageVector(), R.string.gesture_home_title)
                GuideEntry(MiuixIcons.Symbol.RecentTasks.toImageVector(), R.string.gesture_recent_title, Color(0xFFFF9200))
                GuideEntry(MiuixIcons.Symbol.Back.toImageVector(), R.string.gesture_back_title)
            }
        }
        Column(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 610.dp).fillMaxWidth()
            .padding(horizontal = 28.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassDialogButton(if (finished) close else start, modifier = Modifier.fillMaxWidth(),
                role = GlassDialogButtonRole.Primary) {
                Text(stringResource(if (finished) R.string.done else R.string.gesture_go_on))
            }
            if (finished) GlassDialogButton(start, Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.gesture_replay))
            }
        }
    }
}

@Composable
private fun GuideEntry(illustration: ImageVector, title: Int, tint: Color = MiuixTheme.colorScheme.primary) {
    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp)
        .background(MiuixTheme.colorScheme.background.copy(.67f), RoundedRectangle(18.dp))
        .padding(horizontal = 15.dp, vertical = 24.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(illustration, null, Modifier.size(28.dp).background(tint, RoundedRectangle(7.dp)).padding(4.dp),
            tint = Color.White)
        Text(stringResource(title), Modifier.padding(start = 17.dp), fontSize = 17.sp, fontWeight = FontWeight.Medium)
    }
}

@Stable
private class PracticeMotion {
    var delta by mutableStateOf(Offset.Zero)
    var tracking by mutableStateOf(false)
    var held by mutableStateOf(false)
    var finished by mutableStateOf(false)
    var step by mutableIntStateOf(0)
    val settle = Animatable(0f)
    val blend get() = if (tracking) 0f else settle.value
    val success get() = if (finished) blend else 0f
    val drag get() = delta * (1f - blend)
    var surfaceHeight = 0f
        private set
    private val tracker = VelocityTracker()
    private var start = Offset.Zero
    private var fromMonitor = false
    private var waitForVertical = false
    private var downTime = 0L

    fun cancel() {
        if (!tracking) return
        tracking = false
        step++
    }

    fun input(
        event: MotionEvent, monitored: Boolean, lesson: Lesson, right: Boolean, hidden: Boolean,
        width: Float, height: Float, density: Float,
    ): Boolean {
        if (finished || width <= 0f || height <= 0f) return false
        val point = Offset(event.x, event.y)
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            if (tracking && event.downTime == downTime && fromMonitor) return !monitored
            val edge = 22f * density
            val inside = when {
                lesson != Lesson.BACK -> point.y >= height - 62f * density
                point.y < 110f * density -> false
                right -> point.x >= width - edge
                else -> point.x <= edge
            }
            if (!inside) return false
            surfaceHeight = height
            tracker.resetTracking()
            tracker.addPosition(event.eventTime, point)
            start = point
            downTime = event.downTime
            fromMonitor = monitored
            waitForVertical = lesson == Lesson.SWITCH && hidden
            delta = Offset.Zero
            held = false
            tracking = true
            return true
        }
        if (!tracking || downTime != event.downTime || monitored != fromMonitor) return false
        if (event.pointerCount != 1 || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            cancel()
            return true
        }
        val movement = point - start
        tracker.addPosition(event.eventTime, point)
        if (waitForVertical && movement.getDistance() > 4f * density) {
            if (-movement.y <= abs(movement.x) * 2f) {
                cancel()
                return true
            }
            waitForVertical = false
        }
        delta = movement
        if (event.actionMasked == MotionEvent.ACTION_UP) {
            val speed = tracker.calculateVelocity()
            val distance = if (right) -delta.x else delta.x
            val duration = (event.eventTime - downTime).coerceAtLeast(1)
            finished = when (lesson) {
                Lesson.HOME -> -delta.y > 80f * density && !held &&
                    (speed.y < -350f * density || -delta.y > height * .25f && duration < 420)
                Lesson.RECENTS -> held && -delta.y > 74f * density
                Lesson.SWITCH -> !waitForVertical && (abs(delta.x) > width / 3.5f ||
                    delta.x * speed.x > 0f && abs(speed.x) > 350f * density)
                Lesson.BACK -> distance > 56f * density || distance / duration > .94f * density
            }
            tracking = false
            step++
        }
        return true
    }
}

@Composable
private fun Practice(
    lesson: Lesson, right: Boolean, hidden: Boolean, motion: PracticeMotion, close: () -> Unit, proceed: () -> Unit,
) {
    val view = LocalView.current
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val density = LocalDensity.current.density
    LaunchedEffect(motion.tracking, motion.delta) {
        if (!motion.tracking || lesson != Lesson.RECENTS && lesson != Lesson.HOME) return@LaunchedEffect
        val height = -motion.delta.y / density
        if (height < 74f) motion.held = false
        if (!motion.held && height > 100f) {
            delay(145)
            motion.held = true
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }
    LaunchedEffect(motion.step, motion.tracking) {
        if (motion.tracking || motion.step == 0) return@LaunchedEffect
        val duration = if (lesson == Lesson.BACK || lesson == Lesson.SWITCH) 200 else 300
        motion.settle.snapTo(0f)
        motion.settle.animateTo(1f, tween(duration, easing = FastOutSlowInEasing))
        if (motion.finished) {
            delay(if (lesson == Lesson.SWITCH) 300 else 1000)
            if (lifecycleOwner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
                proceed()
            }
        } else {
            motion.delta = Offset.Zero
            motion.held = false
        }
    }
    val colors = MiuixTheme.colorScheme
    val mode = if (isSystemInDarkTheme()) "night" else "day"
    val root = "setting_nav_demo/setting_nav_demo_$mode/"
    Box(Modifier.fillMaxSize().background(colors.surface)) {
        when (lesson) {
            Lesson.HOME, Lesson.RECENTS -> VerticalDemo(lesson, root, motion)
            Lesson.BACK, Lesson.SWITCH -> HorizontalDemo(lesson, root, right, motion)
        }
        if (!motion.finished && !motion.tracking && !motion.settle.isRunning) {
            key(motion.step) { Finger(lesson, right, hidden) }
        }
        val title = when (lesson) {
            Lesson.HOME -> R.string.gesture_home_title
            Lesson.RECENTS -> R.string.gesture_recent_title
            Lesson.BACK -> R.string.gesture_back_title
            Lesson.SWITCH -> R.string.gesture_switch_title
        }
        val hint = when {
            lesson == Lesson.BACK -> if (right) R.string.gesture_back_right else R.string.gesture_back_left
            lesson == Lesson.SWITCH && hidden -> R.string.gesture_switch_hidden
            else -> lesson.hint
        }
        val success = motion.finished && (lesson == Lesson.SWITCH || motion.success > .95f)
        val color = if (success) Color(0xFF00C781) else Color(0xFF3482FF)
        Box(Modifier.padding(top = 54.dp, start = 14.dp, end = 14.dp).fillMaxWidth()
            .background(color, RoundedRectangle(14.dp))) {
            if (!success) Text(stringResource(R.string.back), Modifier.clickable { close() }.padding(12.dp),
                fontSize = 12.sp, color = Color.White.copy(.56f))
            Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 16.dp).heightIn(min = 58.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                if (!success) Text(stringResource(title), fontSize = 13.sp, color = Color.White.copy(.45f))
                Text(stringResource(if (success) R.string.gesture_success else hint), fontSize = 24.sp, lineHeight = 34.sp,
                    textAlign = TextAlign.Center, color = Color.White)
            }
        }
        if (!hidden) Spacer(Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp)
            .fillMaxWidth(.33f).height(4.dp).background(colors.onSurface, ContinuousCapsule))
    }
}

@Composable
private fun Finger(lesson: Lesson, right: Boolean, hidden: Boolean) {
    val loop = rememberInfiniteTransition(label = "Gesture prompt")
    val value by loop.animateFloat(0f, 1f, infiniteRepeatable(tween(3150, easing = LinearEasing)), label = "Finger")
    Canvas(Modifier.fillMaxSize()) {
        val t = value
        val progress = FastOutSlowInEasing.transform(((t - .32f) / .36f).coerceIn(0f, 1f))
        val alpha = minOf((t - .14f) / .09f, (.93f - t) / .10f).coerceIn(0f, 1f)
        if (alpha == 0f) return@Canvas
        val w = size.width
        val h = size.height
        val location = when (lesson) {
            Lesson.HOME -> Offset(w / 2, h * (1f - .43f * progress))
            Lesson.RECENTS -> Offset(w / 2, h * (1f - .29f * progress))
            Lesson.BACK -> Offset(if (right) w * (1f - .33f * progress) else w * .33f * progress, h * .54f)
            Lesson.SWITCH -> {
                val x = if (hidden) (progress * 1.7f - .7f).coerceAtLeast(0f) else progress
                val y = if (hidden) minOf(1f, progress * 2.5f) * h * .12f else 0f
                Offset(w * (.5f + .38f * x), h - y)
            }
        }
        drawCircle(Color(0xFF078DFF).copy(alpha), 32.dp.toPx(), location)
        drawCircle(Color.White.copy(alpha), 9.dp.toPx(), location)
    }
}

@Composable
private fun SampleScreen(file: String, modifier: Modifier) {
    val colors = MiuixTheme.colorScheme
    Illustration(file, modifier) {
        Canvas(modifier.background(colors.surface)) {
            val gap = size.width * .04f
            val w = (size.width - gap * 3) * .5f
            repeat(8) {
                val position = Offset(gap + (it % 2) * (gap + w), gap + it / 2 * size.height * .27f)
                drawContinuousRect(colors.onSurface.copy(.07f), position, Size(w, size.height * .25f), gap)
                for (row in 1..3) {
                    val y = gap * row * 1.5f
                    drawLine(colors.onSurface.copy(.12f), position + Offset(gap, y),
                        position + Offset(w - row * gap, y), gap * .4f)
                }
            }
        }
    }
}

@Composable
private fun HorizontalDemo(lesson: Lesson, root: String, right: Boolean, motion: PracticeMotion) {
    val back = lesson == Lesson.BACK
    val direction = if (right) -1f else 1f
    val note = root + "app_note.webp"
    if (back) {
        SampleScreen(note, Modifier.fillMaxSize())
    } else {
        Illustration("setting_nav_demo/wallpaper.webp", Modifier.fillMaxSize()) {}
    }
    Box(Modifier.fillMaxSize().graphicsLayer {
        val drag = motion.drag
        if (back) {
            translationX = size.width * motion.success
        } else {
            translationX = drag.x + (size.width + 18.dp.toPx()) * sign(motion.delta.x) * motion.success
            translationY = drag.y * .18f
            scaleX = 1f - .7f * (-drag.y / size.height).coerceIn(0f, 1f)
            scaleY = scaleX
        }
    }) {
        val shape = RoundedRectangle(24.dp)
        SampleScreen(root + "fs_gesture_back_top.webp",
            Modifier.fillMaxSize().then(if (back) Modifier else Modifier.clip(shape)))
        if (!back) {
            SampleScreen(note, Modifier.fillMaxSize().graphicsLayer {
                translationX = -sign(motion.delta.x) * (size.width + 18.dp.toPx())
                alpha = if (motion.delta.x == 0f) 0f else 1f
            }.clip(shape))
        }
    }
    if (back && motion.tracking) {
        val align = if (right) Alignment.CenterEnd else Alignment.CenterStart
        Box(Modifier.fillMaxSize(), contentAlignment = align) {
            Box(Modifier.width(26.dp).height(140.dp).graphicsLayer {
                scaleX = direction
                alpha = (motion.drag.x * direction / 52.dp.toPx()).coerceIn(0f, 1f)
            }) {
                Illustration("setting_nav_demo/gesture_back_background.webp", Modifier.fillMaxSize()) {}
                Icon(MiuixIcons.Symbol.ChevronBackward.toImageVector(), null, Modifier.size(19.dp).align(Alignment.Center),
                    tint = Color.White)
            }
        }
    }
}

@Composable
private fun VerticalDemo(lesson: Lesson, root: String, motion: PracticeMotion) {
    val home = lesson == Lesson.HOME
    val recents by animateFloatAsState(if (motion.held || !home && motion.finished) 1f else 0f, tween(300),
        label = "Practice overview")
    Illustration("setting_nav_demo/wallpaper.webp", Modifier.fillMaxSize()) {
        Spacer(Modifier.fillMaxSize().background(Color(0xFF769DC4)))
    }
    if (home) PracticeDesktop(motion) else {
        Box(Modifier.fillMaxSize().graphicsLayer {
            alpha = recents
            scaleX = .9f + .1f * recents
            scaleY = scaleX
        }) { PracticeCards(root) }
    }
    // The drag surface scales around its lower edge. The visible crop follows
    // the same scale a second time while the image keeps its aspect ratio.
    fun pull(): Float {
        val height = motion.surfaceHeight.coerceAtLeast(1f)
        val remaining = 1f - (-motion.delta.y / height).coerceIn(0f, 1f)
        return (1f - remaining * remaining * remaining) * (1f - motion.blend)
    }
    fun crop(): Float {
        val target = if (home) 1f else .324f / .412f
        return 1f - pull() * .385f + (target - 1f) * motion.success
    }
    val clipShape = remember { RoundedRectangle(30.dp) }
    Box(Modifier.fillMaxSize().graphicsLayer {
        val progress = motion.success
        val lift = pull()
        val zoom = if (home) .13f else .412f
        scaleX = 1f - lift * .385f - (1f - zoom) * progress
        val targetHeight = if (home) zoom * size.width / size.height else zoom
        scaleY = (1f - lift * .385f - (1f - targetHeight) * progress) * crop()
        val top = (size.height * .385f - minOf(144.dp.toPx(), size.height * .19f)) * lift +
            size.height * (if (home) .55f else .276f) * progress
        translationX = motion.drag.x * .5f + size.width * (if (home) .356f else -.222f) * progress
        translationY = top - size.height * (1f - scaleY) * .5f
        shape = clipShape
        clip = true
        alpha = if (home) ((1f - progress) * 3f).coerceIn(0f, 1f) else 1f
    }) {
        SampleScreen(root + "app_note.webp", Modifier.fillMaxSize().graphicsLayer {
            transformOrigin = TransformOrigin(.5f, 0f)
            scaleY = 1f / crop()
        })
    }
}

@Composable
private fun PracticeDesktop(motion: PracticeMotion) {
    val tileColors = remember {
        listOf(Color(0xFFF8AF34), Color(0xFFE56061), Color(0xFF67CA99), Color(0xFF55BBD3),
            Color(0xFFDBDCE4), Color(0xFFA5B2C5), Color(0xFFECA980), Color(0xFFFFAF47))
    }
    Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = motion.success }) {
        val w = size.width
        val h = size.height
        val side = w * .13f
        val pitch = w * .237f
        fun tile(x: Int, y: Float, color: Color, width: Float = side) {
            drawContinuousRect(color, Offset(w * .08f + pitch * x, y), Size(width, width), width * .22f)
        }
        tile(0, h * .55f, Color.White.copy(.58f), side + pitch)
        tile(2, h * .55f, Color.White.copy(.80f))
        tile(3, h * .55f, tileColors[0])
        tile(2, h * .55f + pitch, tileColors[1])
        tile(3, h * .55f + pitch, tileColors[2])
        repeat(4) {
            tile(it, h * .55f + pitch * 2, tileColors[it + 3])
            tile(it, h * .88f, tileColors[4 - it])
        }
        repeat(2) {
            drawCircle(Color.White.copy(if (it == 0) .95f else .39f), w * .006f,
                Offset(w * (.495f + it * .022f), h * .838f))
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().graphicsLayer { alpha = motion.success }) {
        Illustration("setting_nav_demo/anim_icon.webp",
            Modifier.offset(maxWidth * .791f, maxHeight * .55f).size(maxWidth * .13f)) {}
    }
}

@Composable
private fun PracticeCards(root: String) {
    val cards = remember { listOf("first", "second", "third", "fourth") }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = maxWidth * .412f
        val height = maxHeight * .324f
        val icon = maxWidth * .094f
        for ((index, name) in cards.withIndex()) {
            val x = maxWidth * (.072f + index % 2 * .448f)
            val y = maxHeight * (.276f + index / 2 * .405f)
            val resource = "fsg_demo_recents_${name}_card"
            Illustration("setting_nav_demo/${resource}_icon.webp",
                Modifier.offset(x, y - icon - 5.dp).size(icon)) {}
            val card = Modifier.offset(x, y).size(width, height).clip(RoundedRectangle(13.dp))
            Illustration(root + resource + "_content.webp", card) {
                Spacer(card.background(Color.White.copy(.9f)))
            }
        }
        Illustration("setting_nav_demo/fs_gesture_demo_clear_button.webp",
            Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp).size(114.dp)) {}
    }
}
