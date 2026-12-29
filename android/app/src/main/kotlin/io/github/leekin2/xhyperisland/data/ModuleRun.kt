package io.github.leekin2.xhyperisland.data

/**
 * Whether the module really runs inside System UI. LSPosed being connected does not tell that: after the
 * first switch-on and after every update System UI has to be restarted once.
 */
internal enum class ModuleRun {
    /** Not asked, or kept off on purpose (crash guard, original HyperIsland). */
    UNKNOWN,
    NOT_STARTED,
    OLD_VERSION,
    RUNNING;

    companion object {
        /** [systemUi] is what System UI answered, null when it stayed silent. */
        fun of(systemUi: ProcessStatus?, installedAt: Long, versionCode: Int, buildTime: String): ModuleRun = when {
            systemUi == null -> NOT_STARTED
            systemUi.isOld(installedAt, versionCode, buildTime) -> OLD_VERSION
            else -> RUNNING
        }
    }
}

/** A process that loaded the module before the last update still runs the previous version. */
internal fun ProcessStatus.isOld(installedAt: Long, versionCode: Int, buildTime: String): Boolean =
    startedAt < installedAt || this.versionCode != versionCode || this.buildTime != buildTime
