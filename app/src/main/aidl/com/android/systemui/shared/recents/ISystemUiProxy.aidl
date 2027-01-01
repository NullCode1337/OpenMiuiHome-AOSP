package com.android.systemui.shared.recents;

import android.os.Bundle;
import android.view.MotionEvent;
import android.view.KeyEvent;

oneway interface ISystemUiProxy {
    void onOverviewShown(boolean fromHome) = 6;
    void onStatusBarMotionEvent(in MotionEvent event) = 9;
    void onAssistantProgress(float progress) = 12;
    void startAssistant(in Bundle params) = 13;
    void onAssistantGestureCompletion(float velocity) = 18;
    void notifySwipeToHomeFinished() = 23;
    void expandNotificationPanel() = 29;
    void onBackEvent(in KeyEvent keyEvent) = 44;
    void onKeyEventOnDisplay(int keyCode, int displayId) = 60;
    void onOverviewShownOnDisplay(int displayId) = 61;
    void onOverviewHiddenOnDisplay(int displayId) = 62;
    void onSleepEvent(in MotionEvent event) = 66;
}
