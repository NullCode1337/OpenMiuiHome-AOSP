package com.miui.home.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.os.IBinder
import android.os.Process
import android.os.RemoteException
import android.view.ViewConfiguration
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.miui.launcher.overlay.ILauncherOverlay
import com.miui.launcher.overlay.ILauncherOverlayCallback

/** WINDOW_OVERLAY v6. Each pane owns a separate connection to the same HOME window. */
internal abstract class LauncherOverlayConnection(
    protected val launcher: Launcher,
    private val packageName: String,
) : ServiceConnection {
    var ready by mutableStateOf(false)
        protected set
    protected var remote: ILauncherOverlay? = null
        private set
    @Volatile private var callback: Callback? = null
    private var bound = false
    private var activityState = 0
    private var retryAttach = false

    private inner class Callback : ILauncherOverlayCallback.Stub() {
        override fun call(method: String?, arg: String?, extras: Bundle?) =
            if (callback === this) onCall(method, extras) else null

        override fun invoke(method: String?, arg: String?, extras: Bundle?) {
            if (callback === this) onInvoke(method, extras)
        }

        override fun overlayScrollStart(progress: Float) = dispatch(progress)
        override fun overlayScrollChanged(progress: Float) = dispatch(progress)
        override fun overlayScrollEnd(progress: Float) = dispatch(progress, finished = true)

        private fun dispatch(progress: Float, finished: Boolean = false) {
            if (!progress.isFinite()) return
            launcher.runOnUiThread {
                if (callback === this && ready) onProgress(progress.coerceIn(0f, 1f), finished)
            }
        }

        override fun overlayStatusChanged(status: Int) {
            launcher.runOnUiThread {
                if (callback !== this) return@runOnUiThread
                val attached = status and 1 != 0
                if (attached != ready) {
                    ready = attached
                    if (attached) onReady() else reset()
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

    protected open fun onCall(method: String?, extras: Bundle?): Bundle? = null
    protected open fun onInvoke(method: String?, extras: Bundle?) = Unit
    protected abstract fun onProgress(progress: Float, finished: Boolean)
    protected abstract fun onReady()
    protected abstract fun reset()
    protected open fun onConnectionLost() = Unit
    protected open fun reconnect() { connect() }

    open fun multiWindow(enabled: Boolean, configuration: Configuration) {
        send { onMultiWindowModeChanged(enabled, configuration) }
    }

    protected fun connect(boost: Boolean = false): Boolean {
        if (bound) return true
        val uri = Uri.Builder().scheme("app").encodedAuthority("${launcher.packageName}:${Process.myUid()}")
            .appendQueryParameter("sv", "6").appendQueryParameter("cv", "3").build()
        val intent = Intent("com.miui.launcher.WINDOW_OVERLAY", uri).setPackage(packageName)
        if (boost) intent.putExtra("mirim_service_boost", true)
        bound = runCatching { launcher.bindService(intent, this, Context.BIND_AUTO_CREATE) }.getOrDefault(false)
        return bound
    }

    override fun onServiceConnected(name: ComponentName, service: IBinder) {
        if (!bound || launcher.isDestroyed) return
        retryAttach = false
        remote = ILauncherOverlay.Stub.asInterface(service)
        callback = Callback()
        attach()
    }

    override fun onBindingDied(name: ComponentName) {
        if (!bound) return
        release()
        onConnectionLost()
        if (activityState != 0 && !launcher.isDestroyed) reconnect()
    }

    override fun onNullBinding(name: ComponentName) {
        release()
        onConnectionLost()
    }

    override fun onServiceDisconnected(name: ComponentName) {
        if (remote != null) {
            disconnect()
            onConnectionLost()
        }
    }

    private fun disconnect() {
        callback = null
        remote = null
        ready = false
        reset()
    }

    open fun attach() {
        val client = callback ?: return
        if (!launcher.window.decorView.isAttachedToWindow) return
        send {
            val params = Bundle().apply {
                putParcelable("layout_params", launcher.window.attributes)
                if (!retryAttach) putParcelable("configuration", launcher.resources.configuration)
                putInt("client_options", 1)
                putFloat("client_options_touch_slop", ViewConfiguration.get(launcher).scaledTouchSlop.toFloat())
            }
            windowAttached(params, client)
            setActivityState(activityState)
        }
    }

    open fun state(flags: Int) {
        activityState = flags
        send { setActivityState(flags) }
    }

    open fun setOverviewProgress(amount: Float) {
        val fraction = amount.coerceIn(0f, 1f)
        send { setAlphaAndScale(1f - fraction, 1f - .05f * fraction) }
    }

    open fun release() {
        if (!bound) return
        bound = false
        send { windowDetached(launcher.isChangingConfigurations) }
        launcher.unbindService(this)
        disconnect()
    }

    protected fun send(action: ILauncherOverlay.() -> Unit): Boolean {
        val service = remote ?: return false
        return try {
            service.action()
            true
        } catch (_: RemoteException) {
            disconnect()
            if (bound) onConnectionLost()
            false
        }
    }
}
