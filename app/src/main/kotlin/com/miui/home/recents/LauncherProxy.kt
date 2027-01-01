package com.miui.home.recents

import android.graphics.Rect
import android.graphics.Region
import android.graphics.drawable.Icon
import android.os.Binder
import android.os.Bundle
import android.os.Build
import android.os.IBinder
import android.os.Parcel
import com.android.systemui.shared.recents.IOverviewProxy
import com.miui.home.HomeApplication

// API 37 uses ILauncherProxy. API 35/36 use IOverviewProxy with a different
// descriptor and no displayId after the SystemUI flags.
class LauncherProxy(
    private val app: HomeApplication,
    private val delegate: IOverviewProxy,
    private val unbind: () -> Unit,
    private val refreshDisplays: () -> Unit
) : Binder() {
    private val wireName = if (Build.VERSION.SDK_INT >= 37) DESCRIPTOR else IOverviewProxy.DESCRIPTOR

    init {
        attachInterface(null, wireName)
    }

    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        if (code !in FIRST_CALL_TRANSACTION..LAST_CALL_TRANSACTION) {
            return super.onTransact(code, data, reply, flags)
        }
        data.enforceInterface(wireName)
        when (code) {
            7 -> delegate.onOverviewToggle()
            8 -> delegate.onOverviewShown(data.readBoolean())
            9 -> delegate.onOverviewHidden(data.readBoolean(), data.readBoolean())
            12 -> delegate.onActiveNavBarRegionChanges(data.readTypedObject(Region.CREATOR))
            13 -> delegate.onInitialize(data.readTypedObject(Bundle.CREATOR))
            14 -> delegate.onAssistantAvailable(data.readBoolean(), data.dataAvail() == 0 || data.readBoolean())
            15 -> delegate.onAssistantVisibilityChanged(data.readFloat())
            17 -> {
                val mask = data.readLong()
                if (data.dataAvail() == 0 || data.readInt() == 0) delegate.onSystemUiStateChanged(mask)
            }
            19 -> delegate.onRotationProposal(data.readInt(), data.readBoolean())
            20 -> delegate.disable(data.readInt(), data.readInt(), data.readInt(), data.readBoolean())
            21 -> delegate.onSystemBarAttributesChanged(data.readInt(), data.readInt())
            23 -> delegate.onNavButtonsDarkIntensityChanged(data.readFloat())
            24 -> delegate.onNavigationBarLumaSamplingEnabled(data.readInt(), data.readBoolean())
            26 -> {
                val displayId = if (Build.VERSION.SDK_INT >= 37) data.readInt() else 0
                val leftOrTop = data.readBoolean()
                if (displayId == 0) delegate.enterStageSplitFromRunningApp(leftOrTop)
            }
            28 -> delegate.onTaskbarToggled()
            29 -> delegate.onAssistantOverrideInvoked(data.readInt())
            36 -> {
                val callback = data.readStrongBinder()
                unbind()
                if (callback != null) acknowledgeUnbind(callback)
            }
            37, 38, 39 -> if (data.readInt() == 0) refreshDisplays()
            52 -> delegate.onFocusNotifyAnimFinish()
            53 -> delegate.onFocusedNotifUpdate(data.readString(), data.readTypedObject(Icon.CREATOR),
                data.readTypedObject(Rect.CREATOR))
            54 -> delegate.onFocusNotifClicked()
            56 -> delegate.onFocusIconClicked(data.readString())
            57 -> delegate.onStatusBarLaunchAnimFinish()
            58 -> app.mainExecutor.execute { app.transitions.resetWallpaper() }
            101 -> app.systemUi.interruptIslandClose()
            102 -> IslandFrame.read(data)?.let(app.systemUi::resumeIslandWindow)
            103 -> app.systemUi.finishIslandInterrupt(data.readBoolean())
            104 -> app.systemUi.updateIsland(data.readString(), data.readTypedObject(Rect.CREATOR))
            105 -> app.systemUi.continueLaunch(data.readString(), data.readInt())
            // These are navigation bar rendering callbacks. SystemUI owns the
            // bar on phones and continues to animate it independently.
            22, 30, 31, 32, 33, 34, 35, 40, 41, 42 -> Unit
            else -> return false
        }
        reply?.writeNoException()
        return true
    }

    private fun acknowledgeUnbind(callback: IBinder) {
        val parcel = Parcel.obtain(callback)
        try {
            parcel.writeInterfaceToken("android.os.IRemoteCallback")
            parcel.writeTypedObject(Bundle.EMPTY, 0)
            callback.transact(FIRST_CALL_TRANSACTION, parcel, null, FLAG_ONEWAY)
        } finally {
            parcel.recycle()
        }
    }

    companion object {
        private const val DESCRIPTOR = "com.android.systemui.shared.recents.ILauncherProxy"
    }
}
