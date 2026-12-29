// Copyright 2026 wxxsfxyzm
// SPDX-License-Identifier: Apache-2.0
// Modified by xHyperIsland
// Partly based on XNotify (XApps) by Leekin2

package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.spectrum;

import java.util.List;

/** Deterministic session selection across active audio playbacks. */
final class AudioSessionSelector {
    record Candidate(
            int uid,
            int sessionId,
            boolean active,
            boolean media,
            int playerType,
            int usage,
            boolean muted,
            int mutedBy) {
        Candidate(int uid, int sessionId, boolean active, boolean media) {
            this(uid, sessionId, active, media, -1, media ? 1 : 0, false, 0);
        }

        boolean isEffectivelyMuted() {
            return muted || mutedBy != 0;
        }
    }

    record Selection(int sessionId, String reason, boolean perAppMuted, int matchedUid) {
        Selection(int sessionId, String reason) {
            this(sessionId, reason, false, -1);
        }
    }

    static Selection select(int uid, List<Candidate> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return new Selection(0, "no_active_media_session", false, -1);
        }
        Candidate best = null;
        int bestScore = Integer.MIN_VALUE;
        for (int i = 0; i < candidates.size(); i++) {
            Candidate c = candidates.get(i);
            if (!c.active || c.playerType == 3) continue; // PLAYER_TYPE_SOUNDPOOL
            if (!c.media && c.usage != 1 && c.usage != 14 && c.usage != 0) continue;
            int score = i;
            if (uid > 0 && c.uid == uid) score += 10_000;
            if (c.media || c.usage == 1) score += 1_000;
            else if (c.usage == 14) score += 200;
            if (c.sessionId > 0) score += 500;
            if (!c.isEffectivelyMuted()) score += 100;
            if (score >= bestScore) {
                bestScore = score;
                best = c;
            }
        }
        if (best == null) {
            return new Selection(0, "no_active_media_session", false, -1);
        }
        boolean appMuted = best.isEffectivelyMuted() && (uid <= 0 || best.uid <= 0 || best.uid == uid);
        int chosen = best.sessionId > 0 ? best.sessionId : 0;
        String reason = chosen > 0 ? "media_session" : "output_mix";
        return new Selection(chosen, reason, appMuted, best.uid);
    }
}
