package android.view;

import android.graphics.Rect;
import java.util.concurrent.Executor;

/** Compile-time declaration of the hidden platform class, which the boot class path supplies at runtime. */
public abstract class CompositionSamplingListener {
    public CompositionSamplingListener(Executor executor) {
    }

    public void destroy() {
    }

    public abstract void onSampleCollected(float medianLuma);

    public static void register(CompositionSamplingListener listener, int displayId,
            SurfaceControl stopLayer, Rect samplingArea) {
    }

    public static void unregister(CompositionSamplingListener listener) {
    }
}
