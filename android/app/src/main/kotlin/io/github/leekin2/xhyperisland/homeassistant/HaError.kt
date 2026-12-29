package io.github.leekin2.xhyperisland.homeassistant

internal data class HaError(
    val kind: Kind,
    val detail: String = "",
) {
    enum class Kind {
        ADDRESS,
        NOT_FOUND,
        BLOCKED,
        GATEWAY,
        HANDSHAKE,
        AUTH,
        TLS,
        DNS,
        TIMEOUT,
        HEARTBEAT,
        REFUSED,
        CLOSED,
        PROTOCOL,
        COMMAND,
        UNKNOWN,
    }

    val isAuthFailed: Boolean
        get() = kind == Kind.AUTH

    fun formatForLog(): String = if (detail.isBlank()) kind.name else "${kind.name}: $detail"
}
