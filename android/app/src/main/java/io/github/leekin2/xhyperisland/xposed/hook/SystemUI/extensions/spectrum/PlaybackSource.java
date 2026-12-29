// Copyright 2026 wxxsfxyzm
// SPDX-License-Identifier: Apache-2.0
// Modified by xHyperIsland
// Partly based on XNotify (XApps) by Leekin2

package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.spectrum;

import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.media.Spatializer;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Worker-only, read-only session discovery (also when Spatializer is off) and mute inspection. */
final class PlaybackSource {
    record State(
            int sessionId,
            int uid,
            boolean spatial,
            String reason,
            int sourceChannels,
            int captureChannels,
            boolean perAppMuted,
            boolean masterMuted) {
        State(int sessionId, int uid, boolean spatial, String reason) {
            this(sessionId, uid, spatial, reason, 0, 0, false, false);
        }
    }

    private final AudioManager audio;
    private final PackageManager packages;
    private String packageName;
    private int userId = -1, uid = -1;
    private boolean methodsResolved;
    private Method clientUid, sessionId, playerState, playerType, isMuted, getMutedBy, isMasterMute;
    private List<AudioPlaybackConfiguration> cachedConfigs;

    PlaybackSource(Context context, AudioManager audio) {
        this.audio = audio;
        this.packages = context.getPackageManager();
    }

    void updateActiveConfigs(List<AudioPlaybackConfiguration> configs) {
        cachedConfigs = configs;
    }

    void media(String name, int user) throws ReflectiveOperationException {
        if (Objects.equals(packageName, name) && userId == user && uid >= 0) return;
        packageName = name;
        userId = user;
        uid = -1;
        if (name == null || name.isEmpty() || user < 0) return;
        uid = (Integer) PackageManager.class.getMethod("getPackageUidAsUser", String.class, int.class)
                .invoke(packages, name, user);
    }

    State read() throws ReflectiveOperationException {
        return read(false);
    }

    State readNative() throws ReflectiveOperationException {
        return read(true);
    }

    private void resolveMethods() {
        if (methodsResolved) return;
        methodsResolved = true;
        clientUid = findMethod(AudioPlaybackConfiguration.class, "getClientUid");
        sessionId = findMethod(AudioPlaybackConfiguration.class, "getSessionId");
        playerState = findMethod(AudioPlaybackConfiguration.class, "getPlayerState");
        playerType = findMethod(AudioPlaybackConfiguration.class, "getPlayerType");
        isMuted = findMethod(AudioPlaybackConfiguration.class, "isMuted");
        getMutedBy = findMethod(AudioPlaybackConfiguration.class, "getMutedBy");
        isMasterMute = findMethod(AudioManager.class, "isMasterMute");
    }

    private State read(boolean nativeCapture)
            throws ReflectiveOperationException {
        resolveMethods();
        Spatializer spatializer = audio.getSpatializer();
        boolean spatial = spatializer != null && spatializer.isEnabled() && spatializer.isAvailable();
        boolean masterMuted = invokeBool(isMasterMute, audio, false);
        if (nativeCapture && uid < 0) {
            return new State(-1, uid, spatial, "media_uid_unavailable", 0, 0, false, masterMuted);
        }
        List<AudioPlaybackConfiguration> configs = cachedConfigs != null
                ? cachedConfigs
                : audio.getActivePlaybackConfigurations();
        ArrayList<AudioSessionSelector.Candidate> candidates = new ArrayList<>();
        if (configs != null) {
            for (AudioPlaybackConfiguration config : configs) {
                if (config == null) continue;
                int cUid = invokeInt(clientUid, config, -1);
                int cSession = invokeInt(sessionId, config, 0);
                int cState = invokeInt(playerState, config, -1);
                int cType = invokeInt(playerType, config, -1);
                boolean cMuted = invokeBool(isMuted, config, false);
                int cMutedBy = invokeInt(getMutedBy, config, 0);
                int usage = AudioAttributes.USAGE_UNKNOWN;
                try {
                    AudioAttributes attr = config.getAudioAttributes();
                    if (attr != null) usage = attr.getUsage();
                } catch (RuntimeException ignored) {
                }
                boolean isMedia = usage == AudioAttributes.USAGE_MEDIA;
                candidates.add(new AudioSessionSelector.Candidate(
                        cUid, cSession, cState == 2, isMedia, cType, usage, cMuted, cMutedBy));
            }
        }
        AudioSessionSelector.Selection selected = AudioSessionSelector.select(uid, candidates);
        int chosenSession = nativeCapture
                ? (selected.sessionId() > 0 && selected.matchedUid() == uid ? selected.sessionId() : -1)
                : selected.sessionId();
        String reason = nativeCapture && chosenSession > 0 ? "native_media_session" : selected.reason();
        State state = new State(
                chosenSession, uid, spatial, reason, 0, 0, selected.perAppMuted(), masterMuted);
        if (nativeCapture || chosenSession <= 0 || !spatial || configs == null) return state;
        try {
            return channels(state, spatializer, configs, candidates);
        } catch (ReflectiveOperationException | RuntimeException unsupported) {
            return state;
        }
    }

    @SuppressWarnings("unchecked")
    private State channels(
            State state,
            Spatializer spatializer,
            List<AudioPlaybackConfiguration> configs,
            List<AudioSessionSelector.Candidate> candidates) throws ReflectiveOperationException {
        int sourceChannels = 0;
        Method spatialized = AudioPlaybackConfiguration.class.getMethod("isSpatialized");
        Method channelMask = AudioPlaybackConfiguration.class.getMethod("getChannelMask");
        for (int i = 0; i < configs.size(); i++) {
            AudioSessionSelector.Candidate candidate = candidates.get(i);
            if ((uid > 0 && candidate.uid() != uid) || candidate.sessionId() != state.sessionId()
                    || !candidate.active() || !candidate.media()) continue;
            if (!(Boolean) spatialized.invoke(configs.get(i))) return state;
            int channels = Integer.bitCount((Integer) channelMask.invoke(configs.get(i)));
            if (channels < 2 || (sourceChannels != 0 && sourceChannels != channels)) return state;
            sourceChannels = channels;
        }
        List<Integer> masks = (List<Integer>) Spatializer.class.getMethod("getSpatializedChannelMasks")
                .invoke(spatializer);
        int captureChannels = masks.stream().mapToInt(Integer::bitCount).max().orElse(0);
        return new State(
                state.sessionId(), uid, true, state.reason(), sourceChannels, captureChannels,
                state.perAppMuted(), state.masterMuted());
    }

    private static Method findMethod(Class<?> cls, String name) {
        try {
            Method m = cls.getMethod(name);
            m.setAccessible(true);
            return m;
        } catch (Throwable ignored) {
            try {
                Method m = cls.getDeclaredMethod(name);
                m.setAccessible(true);
                return m;
            } catch (Throwable ignored2) {
                return null;
            }
        }
    }

    private static int invokeInt(Method m, Object target, int fallback) {
        if (m == null || target == null) return fallback;
        try {
            Object r = m.invoke(target);
            return r instanceof Integer i ? i : fallback;
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    private static boolean invokeBool(Method m, Object target, boolean fallback) {
        if (m == null || target == null) return fallback;
        try {
            Object r = m.invoke(target);
            return r instanceof Boolean b ? b : fallback;
        } catch (Throwable ignored) {
            return fallback;
        }
    }
}
