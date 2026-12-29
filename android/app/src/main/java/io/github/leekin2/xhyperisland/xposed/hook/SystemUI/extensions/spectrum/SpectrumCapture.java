// Copyright 2026 wxxsfxyzm
// SPDX-License-Identifier: Apache-2.0
// Modified by xHyperIsland

package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.spectrum;

import io.github.leekin2.xhyperisland.BuildConfig;

import android.content.Context;
import android.os.Handler;

public interface SpectrumCapture {
    static SpectrumCapture create(SpectrumCapture.Reporter reporter, Handler main, Sink sink) {
        return !BuildConfig.NATIVE_TAP_BUILD.isEmpty()
                ? new SelectableSpectrum(reporter, main, sink) : new LiveSpectrum(reporter, main, sink);
    }

    interface Reporter {
        void report(String message, Throwable failure);
    }

    interface Sink {
        void frame(float[] levels, long uptime, boolean healthy);
        /** Main looper: mute/volume-0 intentionally paused sampling, not a failure. */
        default void silenced(boolean value) { }
        /** Main looper: true when DRM/HAL probe failed and native HyperOS animation should resume. */
        default void fallback(boolean nativeFallback) { }
    }

    void execute(Runnable action);
    void audio(Context context);
    void media(String packageName, int userId);
    void stopWhenMuted(boolean value);
    void demand(boolean enabled, int count);
    default String captureMode() { return "visualizer"; }
    /** Single-token capture status for status report: "session", "mix", or "none:<reason>". */
    default String audioRoute() { return SpectrumPolicy.ROUTE_NONE_OFF; }
    void close();
}
