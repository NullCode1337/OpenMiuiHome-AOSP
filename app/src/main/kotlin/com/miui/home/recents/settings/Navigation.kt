package com.miui.home.recents.settings

import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.unit.dp
import com.android.systemui.fsgesture.AppQuickSwitchActivity
import com.android.systemui.fsgesture.DemoIntroduceAct
import com.android.systemui.fsgesture.FsGestureBackDemoActivity
import com.android.systemui.fsgesture.HomeDemoAct
import com.android.systemui.fsgesture.Lesson
import com.android.systemui.fsgesture.GestureIllustration
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.kyant.capsule.ContinuousCapsule
import com.miui.home.R
import com.miui.home.home
import com.miui.home.recents.NavigationActions
import com.miui.home.recents.NavTrigger
import com.miui.home.recents.SidebarOverlay
import com.miui.home.model.Catalog
import com.miui.home.model.HomeState
import com.miui.home.settings.SettingsScreen
import com.miui.home.ui.PreferencesGroup
import com.miui.home.ui.PreferenceRow
import androidx.compose.ui.platform.LocalConfiguration
import com.miui.home.settings.NavigationPositions
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import com.miui.home.settings.StylePreviews
import com.miui.home.settings.NAVIGATION
import com.miui.home.settings.GESTURES
import com.miui.home.settings.BUTTONS
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.glass.GlassPopupSizing
import com.miui.home.ui.LocalPanelBackdrop

class TaskStackViewLayoutStyleActivity : SettingsScreen(R.string.recents_style)
class NavigationBarTypeActivity : NavigationSettings(false)
class NavigationPositionActivity : NavigationSettings(true)

abstract class NavigationSettings(private val positionOnly: Boolean) :
    SettingsScreen(if (positionOnly) R.string.nav_position else R.string.system_navigation) {

    @Composable
    override fun AdditionalSettings(state: HomeState, catalog: Catalog) {
        var revision by remember { mutableIntStateOf(0) }
        LifecycleResumeEffect(Unit) {
            val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) { revision++ }
            }
            for (key in listOf("force_fsg_nav_bar", "nav_button_pos", "hide_gesture_line",
                "show_mistake_touch_toast", "multi_finger_slide")) {
                contentResolver.registerContentObserver(Settings.Global.getUriFor(key), false, observer)
            }
            contentResolver.registerContentObserver(Settings.Secure.getUriFor("navigation_mode"), false, observer)
            for (key in keyTriggers.map { it.first } + KEY_ORDER) {
                contentResolver.registerContentObserver(Settings.System.getUriFor(key), false, observer)
            }
            revision++
            onPauseOrDispose { contentResolver.unregisterContentObserver(observer) }
        }
        val actions = home.navigationActions
        val shortcuts by actions.options.collectAsStateWithLifecycle()
        val gestures = remember(revision) {
            val miuiGestures = Settings.Global.getInt(contentResolver, "force_fsg_nav_bar", -1)
            if (miuiGestures >= 0) miuiGestures == 1
            else Settings.Secure.getInt(contentResolver, "navigation_mode", 0) == 2
        }
        var guide by rememberSaveable { mutableStateOf<Guide?>(null) }
        val prefs = remember { createDeviceProtectedStorageContext().getSharedPreferences("launcher_sharedpreference", MODE_PRIVATE) }
        var replaceDock by remember { mutableStateOf<Pair<String, String>?>(null) }
        fun writeSetting(block: () -> Boolean): Boolean {
            if (checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED) {
                if (runCatching(block).getOrDefault(false)) return true
                home.toast(R.string.save_failed)
            } else {
                val action = if (positionOnly) "com.miui.home.action.navigation_position"
                    else "com.miui.home.action.navigation_bar_type_settings"
                val target = Intent(action).setPackage("com.miui.home")
                if (packageName != "com.miui.home" && target.resolveActivity(packageManager) != null) {
                    launchSettings(target)
                } else launchSettings(Intent(Settings.ACTION_SETTINGS))
            }
            return false
        }
        fun apply(key: String, enabled: Boolean) =
            writeSetting { Settings.Global.putInt(contentResolver, key, if (enabled) 1 else 0) }
        @Composable
        fun shortcut(trigger: NavTrigger) {
            val choices = shortcuts.actions.filter { it.trigger == trigger }
            val allowed = if (!shortcuts.hidden) choices else when (trigger) {
                NavTrigger.EDGE_HOLD -> choices
                NavTrigger.LONG_PRESS -> choices.filter { it.id == NavigationActions.CIRCLE }
                NavTrigger.DOUBLE_TAP -> emptyList()
            }
            if (allowed.isEmpty()) return
            val selected = shortcuts.selected(trigger)?.id ?: "none"
            val rows = listOf("none" to stringResource(R.string.do_nothing)) +
                allowed.sortedBy { it.id == SidebarOverlay.ID }.map { it.id to it.label }
            GlassDropdownPreference(
                backdrop = LocalPanelBackdrop.current,
                title = stringResource(trigger.label),
                items = rows.map { it.second },
                selectedIndex = rows.indexOfFirst { it.first == selected }.coerceAtLeast(0),
                onSelectedIndexChange = { index ->
                    val next = rows[index]
                    if (selected == SidebarOverlay.ID && next.first != selected) replaceDock = next
                    else actions.select(trigger, next.first)
                },
            )
        }
        if (positionOnly) {
            val position = remember(revision) { Settings.Global.getInt(contentResolver, "nav_button_pos", 0) }
            val backOnRight = remember(revision) { rightHandOrder() }
            NavigationPositions(positionLabels, position, backOnRight) { index ->
                writeSetting { Settings.Global.putInt(contentResolver, "nav_button_pos", index) }
            }
            return
        }
        val dock = replaceDock
        GlassDialog(
            show = dock != null,
            backdrop = LocalPanelBackdrop.current,
            title = stringResource(R.string.nav_switch_title),
            onDismissRequest = { replaceDock = null },
        ) {
            val colors = MiuixTheme.colorScheme
            val link = LinkAnnotation.Clickable("sidebar", TextLinkStyles(SpanStyle(color = colors.primary))) {
                replaceDock = null
                launchSettings(Intent("com.miui.dock.ACTION_SETTINGS").setPackage("com.miui.securitycenter"))
            }
            Text(buildAnnotatedString {
                append(stringResource(R.string.nav_switch_dock, dock?.second.orEmpty()))
                append(' ')
                withLink(link) { append(stringResource(R.string.view_details)) }
            }, Modifier.padding(bottom = 18.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GlassDialogButton({ replaceDock = null }, Modifier.weight(1f)) {
                    Text(stringResource(R.string.cancel))
                }
                GlassDialogButton({
                    if (dock != null) actions.select(NavTrigger.EDGE_HOLD, dock.first)
                    replaceDock = null
                }, Modifier.weight(1f), role = GlassDialogButtonRole.Primary) {
                    Text(stringResource(R.string.confirm))
                }
            }
        }
        LearnPrompt(guide, { guide = null }) { prompt, learn, suppress ->
            prefs.edit().putBoolean(prompt.preference, !suppress).apply()
            guide = null
            when (prompt) {
                Guide.HideLine -> if (apply("hide_gesture_line", true) && learn) practice(Lesson.SWITCH)
                Guide.Gestures -> if (learn) launchSettings(Intent(this, DemoIntroduceAct::class.java))
            }
        }
        val rightHand = remember(revision) { rightHandOrder() }
        Column {
            if (!tablet) SmallTitle(stringResource(R.string.system_navigation))
            StylePreviews(NAVIGATION, listOf(GESTURES, BUTTONS), if (gestures) GESTURES else BUTTONS,
                backOnRight = rightHand, lineHidden = shortcuts.hidden, tablet = tablet) {
                if (apply("force_fsg_nav_bar", it == GESTURES) && it == GESTURES &&
                    prefs.getBoolean(Guide.Gestures.preference, true)) guide = Guide.Gestures
            }
        }
        if (gestures) {
            PreferencesGroup(Modifier.padding(horizontal = 12.dp)) {
                SwitchPreference(
                    title = stringResource(R.string.nav_hide),
                    summary = stringResource(R.string.nav_hide_summary),
                    checked = guide == Guide.HideLine || shortcuts.hidden,
                    onCheckedChange = { hide ->
                        if (hide && prefs.getBoolean(Guide.HideLine.preference, true)) guide = Guide.HideLine
                        else apply("hide_gesture_line", hide)
                    },
                )
                SwitchPreference(
                    title = stringResource(R.string.nav_mistake),
                    summary = stringResource(R.string.nav_mistake_summary),
                    checked = Settings.Global.getInt(contentResolver, "show_mistake_touch_toast", 1) == 1,
                    onCheckedChange = { apply("show_mistake_touch_toast", it) },
                )
                if (tablet) SwitchPreference(
                    title = stringResource(R.string.nav_multi_finger),
                    summary = stringResource(R.string.nav_multi_finger_summary),
                    checked = Settings.Global.getInt(contentResolver, "multi_finger_slide", 0) == 1,
                    onCheckedChange = { apply("multi_finger_slide", it) },
                )
            }
            if (shortcuts.actions.isNotEmpty()) Column {
                SmallTitle(stringResource(R.string.nav_shortcuts))
                PreferencesGroup(Modifier.padding(horizontal = 12.dp)) {
                    for (trigger in NavTrigger.entries) shortcut(trigger)
                }
            }
            Column {
                SmallTitle(stringResource(R.string.gesture_tutorial))
                PreferencesGroup(Modifier.padding(horizontal = 12.dp)) {
                    for (lesson in Lesson.entries) {
                        ArrowPreference(
                            title = stringResource(lesson.title),
                            summary = stringResource(if (lesson == Lesson.SWITCH && shortcuts.hidden)
                                R.string.gesture_switch_hidden else lesson.hint),
                            startAction = {
                                val preview = if (tablet) Modifier.padding(vertical = 1.dp).size(208.dp, 136.dp)
                                    else Modifier.size(64.dp, 138.dp)
                                GestureIllustration(lesson, shortcuts.hidden, tablet,
                                    Modifier.padding(end = 20.dp).then(preview).clipToBounds())
                            },
                            onClick = { practice(lesson) },
                        )
                    }
                }
            }
        } else {
            val wide = LocalConfiguration.current.smallestScreenWidthDp >= 600
            val block = remember {
                val name = "com.miui.miinput.disablebutton.AutoDisableScreenButtonsAppListSettingsActivity"
                listOf("com.miui.securitycore", "com.miui.miinput").map { Intent().setClassName(it, name) }
                    .firstOrNull { it.resolveActivity(packageManager) != null }
            }
            PreferencesGroup(Modifier.padding(horizontal = 12.dp)) {
                if (wide) {
                    val position = remember(revision) { Settings.Global.getInt(contentResolver, "nav_button_pos", 0) }
                    PreferenceRow(stringResource(R.string.nav_position),
                        stringResource(positionLabels.getOrElse(position) { positionLabels.first() })) {
                        launchSettings(Intent(this@NavigationSettings, NavigationPositionActivity::class.java))
                    }
                }
                SwitchPreference(
                    title = stringResource(R.string.nav_mirror), summary = stringResource(R.string.nav_mirror_summary),
                    checked = rightHand,
                    onCheckedChange = { right ->
                        writeSetting { Settings.System.putString(contentResolver, KEY_ORDER, if (right) "2 1 3 " else "3 1 2 ") }
                    },
                )
                if (block != null) ArrowPreference(
                    title = stringResource(R.string.nav_disable), summary = stringResource(R.string.nav_disable_summary),
                    onClick = { launchSettings(block) },
                )
            }
            Column {
                SmallTitle(stringResource(R.string.nav_shortcuts))
                PreferencesGroup(Modifier.padding(horizontal = 12.dp)) {
                    for ((setting, label) in keyTriggers) {
                        val rows = remember(setting) { keyChoices(setting) }
                        val selected = remember(revision, setting) {
                            Settings.System.getString(contentResolver, setting) ?: "none"
                        }
                        GlassDropdownPreference(
                            backdrop = LocalPanelBackdrop.current,
                            title = stringResource(label),
                            items = rows.map { stringResource(it.second) },
                            sizing = GlassPopupSizing(minWidth = 184.dp, maxHeight = 460.dp),
                            selectedIndex = rows.indexOfFirst { it.first == selected }.takeIf { it >= 0 } ?: rows.lastIndex,
                            onSelectedIndexChange = { index ->
                                writeSetting { Settings.System.putString(contentResolver, setting, rows[index].first) }
                            },
                        )
                    }
                    shortcut(NavTrigger.EDGE_HOLD)
                }
            }
        }
    }

    private fun practice(lesson: Lesson) {
        val target = when (lesson) {
            Lesson.HOME -> Intent(this, HomeDemoAct::class.java).putExtra("DEMO_TYPE", "DEMO_TO_HOME")
            Lesson.RECENTS -> Intent(this, HomeDemoAct::class.java).putExtra("DEMO_TYPE", "DEMO_TO_RECENTTASK")
            Lesson.BACK -> Intent(this, FsGestureBackDemoActivity::class.java)
                .putExtra("DEMO_TYPE", "FSG_BACK_GESTURE").putExtra("DEMO_STEP", 1)
            Lesson.SWITCH -> Intent(this, AppQuickSwitchActivity::class.java)
        }
        launchSettings(target)
    }

    @Composable
    private fun LearnPrompt(guide: Guide?, dismiss: () -> Unit, onChoice: (Guide, Boolean, Boolean) -> Unit) {
        var rememberChoice by rememberSaveable(guide) { mutableStateOf(false) }
        val hiding = guide == Guide.HideLine
        GlassDialog(
            show = guide != null,
            backdrop = LocalPanelBackdrop.current,
            title = stringResource(if (hiding) R.string.gesture_learn_title else R.string.gesture_guide_title),
            onDismissRequest = dismiss,
        ) {
            Text(stringResource(if (hiding) R.string.gesture_learn_hide else R.string.gesture_learn_mode),
                Modifier.fillMaxWidth().padding(horizontal = 4.dp).padding(bottom = 14.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp).padding(bottom = 16.dp)
                .toggleable(rememberChoice, role = Role.Checkbox) { rememberChoice = it },
                verticalAlignment = Alignment.CenterVertically) {
                val ring = if (rememberChoice) Modifier else Modifier.border(1.5.dp,
                    MiuixTheme.colorScheme.onSurfaceVariantActions, ContinuousCapsule)
                Checkbox(ToggleableState(rememberChoice), onClick = null, modifier = ring.size(22.dp))
                Text(stringResource(R.string.gesture_no_reminder), Modifier.padding(start = 8.dp))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GlassDialogButton(
                    onClick = { guide?.let { onChoice(it, false, rememberChoice) } },
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.gesture_skip)) }
                GlassDialogButton(
                    onClick = { guide?.let { onChoice(it, true, rememberChoice) } },
                    modifier = Modifier.weight(1f), role = GlassDialogButtonRole.Primary,
                ) { Text(stringResource(R.string.gesture_learn)) }
            }
        }
    }

    private enum class Guide(val preference: String) {
        Gestures("need_show_navigation_guide"),
        HideLine("need_show_gesture_line_guide"),
    }

    private fun rightHandOrder(): Boolean {
        val order = Settings.System.getString(contentResolver, KEY_ORDER)
        val first = order?.trim()?.substringBefore(' ')?.toIntOrNull()
        if (first == 2 || first == 3) return first == 2
        val fallback = runCatching {
            val type = Class.forName("android.provider.MiuiSettings\$System")
            val keys = type.getField("screenKeys").get(null) as List<*>
            keys.firstOrNull() as? Int
        }.getOrNull()
        return fallback != 3
    }

    private fun keyChoices(key: String) = buildList {
        if (packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) add("launch_camera" to R.string.nav_camera)
        add("screen_shot" to R.string.nav_screenshot)
        add("partial_screen_shot" to R.string.nav_partial_screenshot)
        if (packageManager.getLaunchIntentForPackage("com.miui.voiceassist") != null ||
            packageManager.resolveService(Intent(Intent.ACTION_ASSIST).setPackage("com.miui.voiceassist"), 0) != null) {
            add("launch_voice_assistant" to R.string.nav_assistant)
            if (key == "long_press_home_key") add("launch_xiaoai_screen_identification" to R.string.nav_screen_recognition)
        }
        add("close_app" to R.string.nav_stop_app)
        if (packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)) add("turn_on_torch" to R.string.nav_flashlight)
        add("show_menu" to R.string.nav_show_menu)
        add("go_to_sleep" to R.string.nav_sleep)
        add("none" to R.string.do_nothing)
    }

    private companion object {
        const val KEY_ORDER = "screen_key_order"
        val keyTriggers = listOf(
            "long_press_menu_key" to R.string.nav_hold_menu,
            "long_press_home_key" to R.string.nav_hold_home,
            "long_press_back_key" to R.string.nav_hold_back,
        )
        val positionLabels = listOf(R.string.nav_position_center, R.string.nav_position_left, R.string.nav_position_right)
    }
}

class GestureTutorialSettingActivity : com.android.systemui.fsgesture.GestureTutorial()
class GestureTutorialProvisionActivity : com.android.systemui.fsgesture.GestureTutorial()
