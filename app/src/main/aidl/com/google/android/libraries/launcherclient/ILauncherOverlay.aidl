package com.google.android.libraries.launcherclient;

import android.os.Bundle;
import com.google.android.libraries.launcherclient.ILauncherOverlayCallback;

interface ILauncherOverlay {
    oneway void startScroll();
    oneway void onScroll(float progress);
    oneway void endScroll();
    oneway void windowAttached(in android.view.WindowManager.LayoutParams lp, ILauncherOverlayCallback cb, int options);
    oneway void windowDetached(boolean isChangingConfigurations);
    oneway void closeOverlay(int options);
    oneway void onPause();
    oneway void onResume();
    oneway void openOverlay(int options);
    oneway void requestVoiceDetection(boolean start);
    String getVoiceSearchLanguage();
    boolean isVoiceDetectionRunning();
    boolean hasOverlayContent();
    oneway void windowAttached2(in Bundle bundle, ILauncherOverlayCallback cb);
    oneway void unusedMethod();
    oneway void setActivityState(int activityState);
    boolean startSearch(in byte[] config, in Bundle extras);
}
