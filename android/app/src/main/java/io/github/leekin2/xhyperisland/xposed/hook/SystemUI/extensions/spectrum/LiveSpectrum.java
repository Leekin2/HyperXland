// Copyright 2026 wxxsfxyzm
// SPDX-License-Identifier: Apache-2.0
// Modified by xHyperIsland
// Partly based on XNotify (XApps) by Leekin2

package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.spectrum;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.media.audiofx.Visualizer;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Message;
import android.os.SystemClock;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Event-driven Visualizer capture running all Binder IPC and 6-band float FFT off the main thread.
 * Driven solely by demand() (screen state is owned by MusicSpectrum/ScreenGate).
 */
final class LiveSpectrum implements SpectrumCapture {
    private static final String ACTION_VOLUME_CHANGED = "android.media.VOLUME_CHANGED_ACTION";
    private static final String ACTION_STREAM_MUTE_CHANGED = "android.media.STREAM_MUTE_CHANGED_ACTION";
    private static final String ACTION_MASTER_MUTE_CHANGED = "android.media.MASTER_MUTE_CHANGED_ACTION";
    private static final String EXTRA_VOLUME_STREAM_TYPE = "android.media.EXTRA_VOLUME_STREAM_TYPE";
    private static final long ROUTE_SETTLE_MS = 350L;
    private static final float SIGNAL_EPSILON = 0.005f;
    private static final Method VIS_SET_SERVER_DIED = findServerDiedMethod();

    private final SpectrumCapture.Reporter reporter;
    private final Sink sink;
    private final HandlerThread thread = new HandlerThread("IslandSpectrumLive");
    private final Handler worker;
    private final Handler main;
    private final VolumeCompensation compensation = new VolumeCompensation();
    private final Visualizer.MeasurementPeakRms measurement = new Visualizer.MeasurementPeakRms();
    private final AtomicBoolean errorReported = new AtomicBoolean();
    private final SpectrumSessionMachine machine;

    private static final class Published {
        final float[] levels;
        final long time;
        final boolean healthy;

        Published(float[] levels, long time, boolean healthy) {
            this.levels = levels;
            this.time = time;
            this.healthy = healthy;
        }
    }

    private volatile boolean closed;
    private boolean demanded;
    private boolean listenersRegistered;
    private Context hostContext;
    private AudioManager audio;
    private AudioManager.AudioPlaybackCallback playbackCallback;
    private AudioDeviceCallback deviceCallback;
    private BroadcastReceiver audioReceiver;
    private PlaybackSource playbackSource;
    private PlaybackSource.State source;
    private OutputRoute outputRoute;
    private OutputRoute.State output;

    private long generation;
    private long lastFrame, lastLog;
    private long frames;
    private int sourceChannels, captureChannels;
    private double channelGain = 1;
    private double outputGain = 1;
    private long lastVolume, lastVolumeError, captureAfter;
    private boolean muted;
    private boolean stopWhenMuted = true;
    private boolean silencedSent;
    private boolean fallbackSent;
    private boolean measurementReady;
    private boolean normalized;
    private SpectrumDsp dsp;
    private BassResponse bass;
    private float[] latest = new float[SpectrumDsp.BARS];
    private volatile Published published;
    private final AtomicBoolean deliveryQueued = new AtomicBoolean();
    private volatile String currentRoute = "none:" + SpectrumPolicy.REASON_IDLE;

    private final Runnable watchdogTask = this::onWatchdogTick;
    private final Runnable deliverTask = this::deliver;
    private final Runnable sparseCheckTask = this::onSparseCheck;
    private final Runnable settleTask = this::onRouteSettled;
    private final Runnable retryTask = this::onRetryTick;

    LiveSpectrum(SpectrumCapture.Reporter reporter, Handler main, Sink sink) {
        this.reporter = reporter;
        this.main = main;
        this.sink = sink;
        this.machine = new SpectrumSessionMachine(
                this::openVisualizerLocked,
                handle -> {
                    closeVisualizerLocked(handle);
                    return kotlin.Unit.INSTANCE;
                });
        thread.start();
        worker = new Handler(thread.getLooper()) {
            @Override public void dispatchMessage(Message msg) {
                try {
                    super.dispatchMessage(msg);
                } catch (Throwable failure) {
                    reportErrorOnce("live_worker_error", failure);
                }
            }
        };
    }

    private static Method findServerDiedMethod() {
        try {
            for (Method m : Visualizer.class.getDeclaredMethods()) {
                if ("setServerDiedListener".equals(m.getName()) && m.getParameterCount() == 1) {
                    m.setAccessible(true);
                    return m;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private void reportErrorOnce(String label, Throwable failure) {
        if (!errorReported.compareAndSet(false, true)) return;
        try {
            reporter.report(label, failure);
        } catch (Throwable ignored) {
        }
    }

    @Override public String audioRoute() {
        return currentRoute;
    }

    @Override public void execute(Runnable action) {
        worker.post(() -> {
            try {
                synchronized (this) { if (closed) return; }
                action.run();
            } catch (Throwable failure) {
                reportErrorOnce("live_execute_error", failure);
            }
        });
    }

    @Override public void audio(Context context) {
        final Context resolved = SpectrumPolicy.INSTANCE.resolveHostContext(context);
        execute(() -> {
            try {
                synchronized (this) {
                    if (closed || resolved == null) return;
                    hostContext = resolved;
                    audio = resolved.getSystemService(AudioManager.class);
                    outputRoute = audio == null ? null : new OutputRoute(audio);
                    playbackSource = audio == null ? null : new PlaybackSource(resolved, audio);
                    if (demanded) {
                        registerListenersLocked();
                        evaluateLocked(true, false, true);
                    }
                }
            } catch (Throwable failure) {
                reportErrorOnce("live_audio_init_error", failure);
            }
        });
    }

    @Override public void media(String packageName, int userId) {
        execute(() -> {
            synchronized (this) {
                if (closed || playbackSource == null) return;
                try {
                    playbackSource.media(packageName, userId);
                    if (demanded) evaluateLocked(true, false, false);
                } catch (ReflectiveOperationException | RuntimeException failure) {
                    reporter.report("spectrum_media_uid_unavailable", failure);
                }
            }
        });
    }

    @Override public void stopWhenMuted(boolean value) {
        execute(() -> {
            synchronized (this) {
                if (closed) return;
                stopWhenMuted = value;
                if (demanded) evaluateLocked(false, false, true);
            }
        });
    }

    @Override public void demand(boolean enabled, int count) {
        worker.post(() -> {
            try {
                synchronized (this) {
                    if (closed) return;
                    boolean wasDemanded = demanded;
                    demanded = enabled;
                    if (!enabled) {
                        cancelTimersLocked();
                        machine.stopAll();
                        updatePublishedStateLocked();
                        unregisterListenersLocked();
                        latest = new float[SpectrumDsp.BARS];
                        lastFrame = 0L;
                        queueDeliveryLocked();
                        return;
                    }
                    registerListenersLocked();
                    evaluateLocked(!wasDemanded, false, !wasDemanded);
                    scheduleSparseCheckLocked();
                }
            } catch (Throwable failure) {
                reportErrorOnce("live_demand_error", failure);
            }
        });
    }

    private void registerListenersLocked() {
        if (listenersRegistered || hostContext == null) return;
        if (audio != null) {
            if (playbackCallback == null) {
                try {
                    playbackCallback = new AudioManager.AudioPlaybackCallback() {
                        @Override
                        public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> configs) {
                            try {
                                synchronized (LiveSpectrum.this) {
                                    if (closed || !demanded) return;
                                    if (playbackSource != null) playbackSource.updateActiveConfigs(configs);
                                    evaluateLocked(false, false, false);
                                }
                            } catch (Throwable failure) {
                                reportErrorOnce("live_playback_cb_error", failure);
                            }
                        }
                    };
                    audio.registerAudioPlaybackCallback(playbackCallback, worker);
                } catch (Throwable ignored) {
                    playbackCallback = null;
                }
            }
            if (deviceCallback == null) {
                try {
                    deviceCallback = new AudioDeviceCallback() {
                        @Override public void onAudioDevicesAdded(AudioDeviceInfo[] added) {
                            scheduleRouteSettle();
                        }
                        @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] removed) {
                            scheduleRouteSettle();
                        }
                    };
                    audio.registerAudioDeviceCallback(deviceCallback, worker);
                } catch (Throwable ignored) {
                    deviceCallback = null;
                }
            }
        }
        if (audioReceiver == null) {
            try {
                IntentFilter filter = new IntentFilter();
                filter.addAction(ACTION_VOLUME_CHANGED);
                filter.addAction(ACTION_STREAM_MUTE_CHANGED);
                filter.addAction(ACTION_MASTER_MUTE_CHANGED);
                filter.addAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
                audioReceiver = new BroadcastReceiver() {
                    @Override public void onReceive(Context context, Intent intent) {
                        try {
                            if (intent == null) return;
                            String action = intent.getAction();
                            if (ACTION_VOLUME_CHANGED.equals(action)
                                    || ACTION_STREAM_MUTE_CHANGED.equals(action)) {
                                int stream = intent.getIntExtra(EXTRA_VOLUME_STREAM_TYPE, AudioManager.STREAM_MUSIC);
                                if (stream == AudioManager.STREAM_MUSIC) {
                                    worker.post(() -> handleVolumeEvent());
                                }
                            } else if (ACTION_MASTER_MUTE_CHANGED.equals(action)) {
                                worker.post(() -> handleVolumeEvent());
                            } else if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(action)) {
                                scheduleRouteSettle();
                            }
                        } catch (Throwable failure) {
                            reportErrorOnce("live_receiver_error", failure);
                        }
                    }
                };
                if (Build.VERSION.SDK_INT >= 33) {
                    hostContext.registerReceiver(audioReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
                } else {
                    hostContext.registerReceiver(audioReceiver, filter);
                }
                listenersRegistered = true;
            } catch (Throwable failure) {
                audioReceiver = null;
                reportErrorOnce("live_receiver_register_error", failure);
            }
        } else {
            listenersRegistered = true;
        }
    }

    private void unregisterListenersLocked() {
        if (!listenersRegistered && playbackCallback == null && deviceCallback == null && audioReceiver == null) {
            return;
        }
        if (audio != null) {
            if (playbackCallback != null) {
                try { audio.unregisterAudioPlaybackCallback(playbackCallback); } catch (Throwable ignored) { }
                playbackCallback = null;
            }
            if (deviceCallback != null) {
                try { audio.unregisterAudioDeviceCallback(deviceCallback); } catch (Throwable ignored) { }
                deviceCallback = null;
            }
        }
        if (audioReceiver != null && hostContext != null) {
            try { hostContext.unregisterReceiver(audioReceiver); } catch (Throwable ignored) { }
            audioReceiver = null;
        }
        listenersRegistered = false;
    }

    /** Volume/mute step: refresh volume and mute without resetting compensation or reopening Visualizer. */
    private void handleVolumeEvent() {
        try {
            synchronized (this) {
                if (closed || !demanded) return;
                boolean wasMuted = machine.getState() == SpectrumPolicy.CaptureState.MUTED_IDLE;
                evaluateLocked(wasMuted, false, true);
            }
        } catch (Throwable failure) {
            reportErrorOnce("live_volume_event_error", failure);
        }
    }

    private void scheduleRouteSettle() {
        try {
            worker.removeCallbacks(settleTask);
            worker.postDelayed(settleTask, ROUTE_SETTLE_MS);
        } catch (Throwable failure) {
            reportErrorOnce("live_settle_error", failure);
        }
    }

    private void onRouteSettled() {
        try {
            synchronized (this) {
                if (closed || !demanded) return;
                if (playbackSource != null) playbackSource.updateActiveConfigs(null);
                evaluateLocked(true, false, true);
            }
        } catch (Throwable failure) {
            reportErrorOnce("live_route_settle_error", failure);
        }
    }

    private void onSparseCheck() {
        try {
            synchronized (this) {
                if (closed || !demanded) return;
                if (playbackSource != null) playbackSource.updateActiveConfigs(null);
                evaluateLocked(false, false, false);
                scheduleSparseCheckLocked();
            }
        } catch (Throwable failure) {
            reportErrorOnce("live_sparse_error", failure);
        }
    }

    private void onRetryTick() {
        try {
            synchronized (this) {
                if (closed || !demanded) return;
                if (playbackSource != null) playbackSource.updateActiveConfigs(null);
                evaluateLocked(false, true, false);
            }
        } catch (Throwable failure) {
            reportErrorOnce("live_retry_error", failure);
        }
    }

    private void onWatchdogTick() {
        try {
            synchronized (this) {
                if (closed || !demanded) return;
                long now = SystemClock.uptimeMillis();
                machine.onWatchdog(now);
                updatePublishedStateLocked();
                scheduleNextTimerLocked(now);
            }
        } catch (Throwable failure) {
            reportErrorOnce("live_watchdog_error", failure);
        }
    }

    private void evaluateLocked(boolean strongEvent, boolean autoRetry, boolean bypassVolumeThrottle) {
        long now = SystemClock.uptimeMillis();
        readSourceLocked();
        boolean routeChanged = readVolumeLocked(now, bypassVolumeThrottle, machine.getActiveHandle() == null);
        boolean perAppOrMasterMuted = source != null && (source.perAppMuted() || source.masterMuted());
        boolean effectivelyMuted = stopWhenMuted && (muted || perAppOrMasterMuted);
        int preferredSession = source != null && source.sessionId() > 0 ? source.sessionId() : 0;

        machine.evaluate(
                now,
                demanded,
                true,
                effectivelyMuted,
                preferredSession,
                strongEvent || routeChanged,
                autoRetry,
                routeChanged);
        updatePublishedStateLocked();
        scheduleNextTimerLocked(now);
    }

    private void scheduleNextTimerLocked(long now) {
        if (machine.getActiveHandle() != null) {
            worker.removeCallbacks(retryTask);
            scheduleWatchdogLocked();
        } else {
            worker.removeCallbacks(watchdogTask);
            if (machine.getCanScheduleAutoRetry()) {
                scheduleRetryLocked(now);
            } else {
                worker.removeCallbacks(retryTask);
            }
        }
    }

    private void readSourceLocked() {
        PlaybackSource.State next;
        try {
            next = playbackSource == null
                    ? new PlaybackSource.State(0, -1, false, "audio_unavailable")
                    : playbackSource.read();
        } catch (ReflectiveOperationException | RuntimeException failure) {
            next = new PlaybackSource.State(0, -1, false, "query_" + failure.getClass().getSimpleName());
        }
        source = next;
        sourceChannels = next.sourceChannels();
        captureChannels = next.captureChannels();
    }

    private boolean readVolumeLocked(long now, boolean bypassThrottle, boolean forceReset) {
        if (outputRoute == null || (!bypassThrottle && now - lastVolume < 150L)) return false;
        lastVolume = now;
        try {
            int uid = source == null ? -1 : source.uid();
            int session = machine.getBoundSessionId();
            OutputRoute.State next = outputRoute.read(uid, session, generation);
            boolean changed = output != null && (!output.key.equals(next.key) || output.mode != next.mode);
            output = next;
            muted = next.muted;
            // Only reset VolumeCompensation on output route change or fresh capture, never on volume steps.
            compensation.target(next.gain(), now, forceReset || changed, muted);
            return changed;
        } catch (RuntimeException failure) {
            compensation.target(VolumeCompensation.DISPLAY_GAIN, now, true);
            if (now - lastVolumeError >= 5000L) {
                lastVolumeError = now;
                reporter.report("spectrum_volume_unavailable", failure);
            }
            return false;
        }
    }

    private Object openVisualizerLocked(int sessionId) {
        final long myGen = ++generation;
        Visualizer vis = null;
        try {
            vis = new Visualizer(sessionId);
            if (vis.getEnabled()) check(vis.setEnabled(false));
            int[] range = Visualizer.getCaptureSizeRange();
            int size = 1024;
            while (size < range[0]) size *= 2;
            while (size > range[1]) size /= 2;
            check(vis.setCaptureSize(size));
            measurementReady = vis.setMeasurementMode(Visualizer.MEASUREMENT_MODE_PEAK_RMS) == Visualizer.SUCCESS;
            normalized = measurementReady;
            check(vis.setScalingMode(normalized
                    ? Visualizer.SCALING_MODE_NORMALIZED : Visualizer.SCALING_MODE_AS_PLAYED));
            attachServerDiedListener(vis, myGen);
            dsp = new SpectrumDsp(size);
            bass = new BassResponse();
            compensation.resetEnvelope();
            check(vis.setDataCaptureListener(new Visualizer.OnDataCaptureListener() {
                @Override public void onWaveFormDataCapture(Visualizer v, byte[] bytes, int rate) {
                    try {
                        handleWaveformFrame(myGen, v, bytes, rate);
                    } catch (Throwable failure) {
                        reportErrorOnce("live_waveform_error", failure);
                    }
                }
                @Override public void onFftDataCapture(Visualizer v, byte[] bytes, int rate) { }
            }, Math.min(20_000, Visualizer.getMaxCaptureRate()), true, false));
            check(vis.setEnabled(true));
            captureAfter = SystemClock.uptimeMillis() + 80L;
            lastFrame = 0L;
            frames = 0L;
            lastLog = SystemClock.uptimeMillis();
            reporter.report("live_capture_start sessionId=" + sessionId + " captureSize=" + size, null);
            return vis;
        } catch (Throwable failure) {
            reporter.report("live_capture_open_failed sessionId=" + sessionId, failure);
            if (vis != null) closeVisualizerLocked(vis);
            return null;
        }
    }

    private void closeVisualizerLocked(Object handle) {
        generation++;
        worker.removeCallbacks(watchdogTask);
        if (handle instanceof Visualizer vis) {
            try { vis.setEnabled(false); } catch (Throwable ignored) { }
            try { vis.setDataCaptureListener(null, 0, false, false); } catch (Throwable ignored) { }
            try { vis.release(); } catch (Throwable ignored) { }
        }
    }

    private void attachServerDiedListener(Visualizer vis, long myGen) {
        if (VIS_SET_SERVER_DIED == null || vis == null) return;
        try {
            Class<?> iface = VIS_SET_SERVER_DIED.getParameterTypes()[0];
            Object proxy = Proxy.newProxyInstance(
                    iface.getClassLoader(),
                    new Class<?>[]{iface},
                    (p, m, args) -> {
                        String name = m.getName();
                        if ("onServerDied".equals(name)) {
                            worker.post(() -> handleServerDied(myGen));
                            return null;
                        }
                        if ("hashCode".equals(name) && m.getParameterCount() == 0) return System.identityHashCode(p);
                        if ("equals".equals(name) && m.getParameterCount() == 1) return args != null && args[0] == p;
                        if ("toString".equals(name) && m.getParameterCount() == 0) return "HyperIslandVisualizerDied";
                        Class<?> ret = m.getReturnType();
                        if (ret == boolean.class) return Boolean.FALSE;
                        if (ret == int.class) return 0;
                        return null;
                    });
            VIS_SET_SERVER_DIED.invoke(vis, proxy);
        } catch (Throwable ignored) {
        }
    }

    private void handleServerDied(long myGen) {
        try {
            synchronized (this) {
                if (closed || myGen != generation) return;
                long now = SystemClock.uptimeMillis();
                long delayMs = machine.onServerDied(now);
                reporter.report("live_server_died retryMs=" + delayMs, null);
                updatePublishedStateLocked();
                if (demanded) {
                    worker.removeCallbacks(retryTask);
                    worker.postDelayed(retryTask, delayMs);
                }
            }
        } catch (Throwable failure) {
            reportErrorOnce("live_server_died_error", failure);
        }
    }

    private void handleWaveformFrame(long myGen, Visualizer v, byte[] bytes, int rate) {
        synchronized (this) {
            if (closed || myGen != generation || v != machine.getActiveHandle()) return;
            long now = SystemClock.uptimeMillis();
            if (now < captureAfter) return;
            try {
                if (measurementReady && v.getMeasurementPeakRms(measurement) != Visualizer.SUCCESS) {
                    measurementReady = normalized = false;
                    check(v.setScalingMode(Visualizer.SCALING_MODE_AS_PLAYED));
                    return;
                }
                channelGain = CaptureChannels.gain(sourceChannels, captureChannels, normalized);
                outputGain = compensation.captureGain(now, normalized, measurement.mRms, channelGain);
                latest = dsp.levels(bytes, rate, normalized, measurement.mRms, false, outputGain);
                latest[0] = bass.level(dsp.bandAmplitudes()[0], now);
            } catch (Throwable failure) {
                reporter.report("live_capture_error reason=invalid_waveform", failure);
                machine.onCaptureError(now);
                updatePublishedStateLocked();
                scheduleNextTimerLocked(now);
                return;
            }
            boolean signal = hasSignal(latest);
            machine.onFrame(now, signal);
            updatePublishedStateLocked();
            scheduleNextTimerLocked(now);
            if (machine.getActiveHandle() != null && !machine.getShowNativeFallback()) {
                lastFrame = now;
                frames++;
                queueDeliveryLocked();
            }
            if (now - lastLog >= 10_000L) {
                lastLog = now;
                reporter.report("live_capture_tick route=" + currentRoute + " frames=" + frames, null);
            }
        }
    }

    private void updatePublishedStateLocked() {
        currentRoute = machine.getStatusText();
        boolean isMuted = machine.getState() == SpectrumPolicy.CaptureState.MUTED_IDLE;
        if (isMuted != silencedSent) {
            silencedSent = isMuted;
            final boolean silent = isMuted;
            main.post(() -> {
                try {
                    if (closed) return;
                    sink.silenced(silent);
                } catch (Throwable failure) {
                    reportErrorOnce("live_silenced_error", failure);
                }
            });
        }
        boolean isFallback = machine.getShowNativeFallback();
        if (isFallback != fallbackSent) {
            fallbackSent = isFallback;
            final boolean fb = isFallback;
            main.post(() -> {
                try {
                    if (closed) return;
                    sink.fallback(fb);
                } catch (Throwable failure) {
                    reportErrorOnce("live_fallback_error", failure);
                }
            });
        }
    }

    private static boolean hasSignal(float[] levels) {
        if (levels == null) return false;
        for (float v : levels) if (v > SIGNAL_EPSILON) return true;
        return false;
    }

    private void scheduleWatchdogLocked() {
        worker.removeCallbacks(watchdogTask);
        worker.postDelayed(watchdogTask, SpectrumPolicy.NO_CALLBACK_TIMEOUT_MS);
    }

    private void scheduleSparseCheckLocked() {
        worker.removeCallbacks(sparseCheckTask);
        if (demanded) {
            worker.postDelayed(sparseCheckTask, SpectrumPolicy.SPARSE_REFRESH_MS);
        }
    }

    private void scheduleRetryLocked(long now) {
        long target = machine.getNextRetryAtMs();
        if (target == Long.MAX_VALUE) {
            worker.removeCallbacks(retryTask);
            return;
        }
        long delay = Math.max(250L, target - now);
        worker.removeCallbacks(retryTask);
        if (demanded) worker.postDelayed(retryTask, delay);
    }

    private void cancelTimersLocked() {
        worker.removeCallbacks(watchdogTask);
        worker.removeCallbacks(sparseCheckTask);
        worker.removeCallbacks(settleTask);
        worker.removeCallbacks(retryTask);
    }

    private static void check(int status) {
        if (status != Visualizer.SUCCESS) throw new IllegalStateException("Visualizer status=" + status);
    }

    private void queueDeliveryLocked() {
        float[] levels = Arrays.copyOf(latest, latest.length);
        long time = lastFrame;
        SpectrumPolicy.CaptureState st = machine.getState();
        boolean healthy = machine.getActiveHandle() != null
                && !machine.getShowNativeFallback()
                && (st == SpectrumPolicy.CaptureState.LIVE_ACTIVE
                || st == SpectrumPolicy.CaptureState.LIVE_SILENT_HOLD
                || st == SpectrumPolicy.CaptureState.PROBING)
                && time != 0L;
        published = new Published(levels, time, healthy);
        if (deliveryQueued.compareAndSet(false, true)) {
            main.post(deliverTask);
        }
    }

    private void deliver() {
        try {
            deliveryQueued.set(false);
            if (closed) return;
            Published snap = published;
            if (snap == null) return;
            sink.frame(snap.levels, snap.time, snap.healthy);
        } catch (Throwable failure) {
            reportErrorOnce("live_deliver_error", failure);
        }
    }

    @Override public void close() {
        closed = true;
        synchronized (this) {
            demanded = false;
            published = null;
            deliveryQueued.set(false);
            worker.removeCallbacksAndMessages(null);
            machine.stopAll();
            updatePublishedStateLocked();
            unregisterListenersLocked();
            main.removeCallbacks(deliverTask);
        }
        thread.quitSafely();
        try {
            thread.join(1500);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Capture retirement interrupted", e);
        }
        if (thread.isAlive()) throw new IllegalStateException("Capture worker did not retire");
    }
}
