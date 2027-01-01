package com.miui.home.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.os.IBinder
import android.os.Process
import android.os.RemoteException
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.android.libraries.launcherclient.ILauncherOverlay as IGoogleLauncherOverlay
import com.google.android.libraries.launcherclient.ILauncherOverlayCallback as IGoogleLauncherOverlayCallback
import com.miui.home.home
import com.miui.home.settings.PA_GOOGLE
import com.miui.home.settings.SWITCH_PA_KEY

private const val GOOGLE_SEARCH_PACKAGE = "com.google.android.googlequicksearchbox"
private const val GOOGLE_OVERLAY_ACTION = "com.android.launcher3.WINDOW_OVERLAY"

internal fun Context.hasGoogleDiscover(): Boolean = runCatching {
    val uri = Uri.Builder().scheme("app").encodedAuthority("$packageName:${Process.myUid()}").build()
    val intent = Intent(GOOGLE_OVERLAY_ACTION, uri).setPackage(GOOGLE_SEARCH_PACKAGE)
    packageManager.resolveService(intent, 0) != null
}.getOrDefault(false)

internal class AssistantOverlay(launcher: Launcher) :
    LauncherOverlayConnection(launcher, "com.miui.personalassistant") {
    // Ordinals are the protocol values sent by Personal Assistant.
    enum class Blur { VIEW, WINDOW, BLACK, NONE }

    var blurMode by mutableStateOf(Blur.NONE)
        private set
    var progress by mutableFloatStateOf(0f)
        private set
    var active by mutableStateOf(false)
        private set
    private val hasHinge by lazy {
        launcher.packageManager.hasSystemFeature(PackageManager.FEATURE_SENSOR_HINGE_ANGLE)
    }
    val overlap: Boolean
        get() = launcher.resources.configuration.smallestScreenWidthDp >= 600 && !launcher.isInMultiWindowMode && hasHinge
    private var scrolling = false
    private var pendingSettle = false
    private var scrollBlur = true
    private var usingGoogle = false
    private var lastActivityState = 0
    private val google = GoogleDiscoverClient(launcher) { progress, finished ->
        if (usingGoogle) onProgress(progress, finished)
    }

    override fun onCall(method: String?, extras: Bundle?) = launcher.assistantWidgets.call(method, extras)
    override fun onInvoke(method: String?, extras: Bundle?) = launcher.assistantWidgets.invoke(method, extras)

    override fun onReady() {
        send { invoke("pa_scroll_blur", null, Bundle().apply { putBoolean("scroll_blur", scrollBlur) }) }
    }

    override fun onProgress(progress: Float, finished: Boolean) {
        if (this.progress == 0f && progress > 0f && !scrolling) launcher.home.transitions.finishIconReturns()
        // The pane spring also runs while the finger is down.
        this.progress = when {
            !finished -> progress
            progress >= .5f -> 1f
            else -> 0f
        }
        active = if (active) this.progress > .60f else this.progress >= .70f
        if (finished && pendingSettle && !scrolling) {
            pendingSettle = false
            // A reversed opening can settle closed without hiding the assistant window.
            // Flag zero resets its window alpha and releases the status bar region.
            if (this.progress == 0f) {
                if (usingGoogle) google.close(0) else send { closeOverlay(0) }
            }
        }
    }

    fun setBlur(mode: Int) {
        launcher.runOnUiThread { blurMode = Blur.entries.getOrNull(mode) ?: Blur.NONE }
    }

    fun bind(scrollBlur: Boolean = this.scrollBlur, provider: String? = null) {
        if (this.scrollBlur != scrollBlur) {
            this.scrollBlur = scrollBlur
            if (ready && !usingGoogle) onReady()
        }
        val selected = provider ?: runCatching {
            Settings.System.getString(launcher.contentResolver, SWITCH_PA_KEY)
        }.getOrNull()
        val wantGoogle = selected == PA_GOOGLE && launcher.hasGoogleDiscover()
        if (wantGoogle != usingGoogle) {
            release()
            usingGoogle = wantGoogle
        }
        if (usingGoogle) {
            google.setActivityState(lastActivityState)
            google.connect()
        } else if (launcher.checkSelfPermission("miui.personalassistant.ACCESS_PROVIDER") == PackageManager.PERMISSION_GRANTED) {
            connect()
        }
    }

    override fun attach() {
        if (usingGoogle) google.attach() else super.attach()
    }

    override fun state(flags: Int) {
        lastActivityState = flags
        if (usingGoogle) google.setActivityState(flags) else super.state(flags)
    }

    override fun multiWindow(enabled: Boolean, configuration: Configuration) {
        if (!usingGoogle) super.multiWindow(enabled, configuration)
    }

    override fun setOverviewProgress(amount: Float) {
        if (!usingGoogle) super.setOverviewProgress(amount)
    }

    override fun release() {
        if (usingGoogle) {
            google.release()
            reset()
        } else {
            super.release()
        }
    }

    fun checkWidgetAccess() {
        if (!usingGoogle) launcher.home.themeStore.checkAuthority(remote)
    }

    fun startScroll(): Boolean {
        if (!ready || scrolling) return false
        // The Assistant is a separate window. Return icon ownership to the
        // workspace before that window can move over the animation surfaces.
        launcher.home.transitions.finishIconReturns()
        if (usingGoogle) {
            if (!google.startScroll()) return false
            scrolling = true
            pendingSettle = true
            return true
        }
        send {
            this.startScroll()
            scrolling = true
            pendingSettle = true
        }
        return scrolling
    }

    fun scroll(fraction: Float) {
        if (!scrolling) return
        val clamped = fraction.coerceIn(0f, 1f)
        if (usingGoogle) google.scroll(clamped) else send { onScroll(clamped) }
    }

    fun endScroll() {
        if (!scrolling) return
        scrolling = false
        if (usingGoogle) google.endScroll() else send { this.endScroll() }
    }

    override fun reset() {
        blurMode = Blur.NONE
        scrolling = false
        pendingSettle = false
        progress = 0f
        active = false
    }

    fun handleHomeIntent(intent: Intent): Boolean {
        if (!ready || progress == 0f && !scrolling) return false
        endScroll()
        if (usingGoogle) return google.close(0)
        // Assistant handles its own expanded stack and search before hiding the pane.
        send { onNewIntent(intent) }
        return ready
    }

    fun openPage() {
        if (!ready || scrolling || progress != 0f) return
        if (usingGoogle) google.open(0) else send { openOverlay(0) }
    }

    fun close() {
        endScroll()
        if (usingGoogle) google.close(1) else send { closeOverlay(1) }
    }

    private inner class GoogleDiscoverClient(
        private val launcher: Launcher,
        private val onProgressUpdate: (Float, Boolean) -> Unit,
    ) : ServiceConnection {
        private var remote: IGoogleLauncherOverlay? = null
        @Volatile private var callback: Callback? = null
        private var bound = false
        private var activityState = 0
        private var retryAttach = false

        private inner class Callback : IGoogleLauncherOverlayCallback.Stub() {
            override fun overlayScrollChanged(progress: Float) {
                if (!progress.isFinite()) return
                launcher.runOnUiThread {
                    if (callback !== this || !ready) return@runOnUiThread
                    val clamped = progress.coerceIn(0f, 1f)
                    val finished = !scrolling && (clamped == 0f || clamped == 1f)
                    onProgressUpdate(clamped, finished)
                }
            }

            override fun overlayStatusChanged(status: Int) {
                launcher.runOnUiThread {
                    if (callback !== this) return@runOnUiThread
                    val attached = status and 1 != 0
                    if (attached != ready) {
                        ready = attached
                        if (!attached) reset()
                    }
                    if (!attached && !retryAttach) {
                        retryAttach = true
                        launcher.window.decorView.postDelayed({
                            if (callback === this && !ready) attach()
                        }, 500)
                    }
                }
            }
        }

        fun connect(): Boolean {
            if (bound) return true
            val uri = Uri.Builder().scheme("app").encodedAuthority("${launcher.packageName}:${Process.myUid()}")
                .appendQueryParameter("v", "9").appendQueryParameter("cv", "14").build()
            val intent = Intent(GOOGLE_OVERLAY_ACTION, uri).setPackage(GOOGLE_SEARCH_PACKAGE)
            bound = runCatching { launcher.bindService(intent, this, Context.BIND_AUTO_CREATE) }.getOrDefault(false)
            return bound
        }

        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            if (!bound || launcher.isDestroyed) return
            retryAttach = false
            remote = IGoogleLauncherOverlay.Stub.asInterface(service)
            callback = Callback()
            attach()
        }

        override fun onBindingDied(name: ComponentName) {
            if (!bound) return
            release()
            if (activityState != 0 && !launcher.isDestroyed) connect()
        }

        override fun onNullBinding(name: ComponentName) = release()

        override fun onServiceDisconnected(name: ComponentName) {
            if (remote != null) disconnect()
        }

        fun attach() {
            val client = callback ?: return
            if (!launcher.window.decorView.isAttachedToWindow) return
            send {
                val params = Bundle().apply {
                    putParcelable("layout_params", launcher.window.attributes)
                    if (!retryAttach) putParcelable("configuration", launcher.resources.configuration)
                    putInt("client_options", 1)
                }
                windowAttached2(params, client)
                setActivityState(activityState)
            }
        }

        fun setActivityState(flags: Int) {
            activityState = flags
            send { setActivityState(flags) }
        }

        fun startScroll() = send { startScroll() }
        fun scroll(progress: Float) = send { onScroll(progress) }
        fun endScroll() = send { endScroll() }
        fun open(flags: Int) = send { openOverlay(flags) }
        fun close(flags: Int) = send { closeOverlay(flags) }

        fun release() {
            if (!bound) return
            bound = false
            send { windowDetached(launcher.isChangingConfigurations) }
            runCatching { launcher.unbindService(this) }
            disconnect()
        }

        private fun disconnect() {
            callback = null
            remote = null
            if (usingGoogle) ready = false
        }

        private inline fun send(action: IGoogleLauncherOverlay.() -> Unit): Boolean {
            val service = remote ?: return false
            return try {
                service.action()
                true
            } catch (_: RemoteException) {
                disconnect()
                false
            }
        }
    }
}
