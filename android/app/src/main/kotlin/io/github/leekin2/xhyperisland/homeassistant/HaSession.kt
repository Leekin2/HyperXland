package io.github.leekin2.xhyperisland.homeassistant

import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

enum class HaStatus {
    Idle,
    Connecting,
    Connected,
    AuthFailed,
    Failed,
}

internal class HaSession(
    private val url: String,
    private val token: String,
    private val listener: Listener,
    private val watchedEntityIds: Set<String> = emptySet(),
) {

    interface Listener {
        fun onEntities(entities: List<HaEntity>)
        fun onStateChanged(entity: HaEntity)
        fun onStatus(status: HaStatus, error: HaError? = null)
        fun onError(error: HaError)
        fun onServerMessage(summary: String) = Unit
    }

    private val stopped = AtomicBoolean(false)
    private val wake = Semaphore(0)
    private var thread: Thread? = null
    private var client: HaWebSocketClient? = null

    @Volatile private var reconnectAttempt = 0

    // Home Assistant requires strictly increasing positive command ids starting at 1.
    private var nextRequestId = 1
    private var statesRequestId = -1
    private var subscribeRequestId = -1

    @Volatile private var lastResolved: Map<String, String> = emptyMap()

    private val lock = Any()

    fun start() {
        if (thread != null) return
        thread = Thread({ runLoop() }, THREAD_NAME).apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        if (!stopped.compareAndSet(false, true)) return
        client?.stop()
        thread?.interrupt()
    }

    /** Ends the pause after a failed attempt; does nothing while connected. */
    fun retryNow() = wake.release()

    fun snapshot(): List<HaEntity> = synchronized(lock) { latestEntities }

    private var latestEntities: List<HaEntity> = emptyList()

    private fun runLoop() {
        while (!stopped.get()) {
            var keepGoing = true
            try {
                keepGoing = runOnce()
            } catch (_: InterruptedException) {
                // stop() interrupts the loop; handled below.
            } catch (t: Throwable) {
                if (!stopped.get()) {
                    runCatching {
                        listener.onStatus(HaStatus.Failed, HaError(HaError.Kind.UNKNOWN, t.javaClass.simpleName))
                    }
                }
            }
            if (stopped.get() || !keepGoing) break
            reconnectAttempt++
            if (!sleepBackoff(reconnectAttempt)) break
        }
        if (stopped.get()) runCatching { listener.onStatus(HaStatus.Idle) }
    }

    private fun runOnce(): Boolean {
        val latch = CountDownLatch(1)
        val socket = HaWebSocketClient(url, token, object : HaWebSocketClient.Listener {
            override fun onAuthenticated() {
                reconnectAttempt = 0
                listener.onStatus(HaStatus.Connected)
                requestStatesAndSubscribe()
            }

            override fun onJson(message: JSONObject) {
                handleMessage(message)
            }

            override fun onFailure(error: HaError) {
                lastFailureError = error
                if (error.isAuthFailed) {
                    authFailedError = error
                }
                latch.countDown()
            }

            override fun onStopped() {
                latch.countDown()
            }
        })
        try {
            client = socket
            listener.onStatus(HaStatus.Connecting)
            socket.start()
            try {
                latch.await()
            } catch (_: InterruptedException) {
                // stop() interrupts the wait.
            }
        } finally {
            runCatching { socket.stop() }
            client = null
        }
        if (stopped.get()) return false

        val authError = authFailedError
        if (authError != null) {
            authFailedError = null
            listener.onStatus(HaStatus.AuthFailed, authError)
            return false
        }
        listener.onStatus(HaStatus.Failed, lastFailureError)
        lastFailureError = null
        return true
    }

    @Volatile private var authFailedError: HaError? = null
    @Volatile private var lastFailureError: HaError? = null

    private fun requestStatesAndSubscribe() {
        val socket = client ?: run {
            listener.onError(HaError(HaError.Kind.UNKNOWN, "session_not_ready"))
            return
        }
        val statesId: Int
        val subscribeId: Int
        synchronized(lock) {
            statesId = nextRequestId++
            subscribeId = nextRequestId++
            subscribeRequestId = subscribeId
        }
        statesRequestId = statesId
        socket.send("{\"id\":$statesId,\"type\":\"get_states\"}")
        socket.send("{\"id\":$subscribeId,\"type\":\"subscribe_events\",\"event_type\":\"state_changed\"}")
    }

    private fun handleMessage(message: JSONObject) {
        val type = message.optString("type")
        if (type != "event") listener.onServerMessage(describeMessage(message))
        when (type) {
            "result" -> {
                val id = message.optInt("id", -1)
                if (id == subscribeRequestId) {
                    if (!message.optBoolean("success", false)) {
                        listener.onError(HaError(HaError.Kind.COMMAND, "subscribe_events:${errorCode(message)}"))
                    }
                    return
                }
                if (id != statesRequestId) return
                if (!message.optBoolean("success", false)) {
                    listener.onError(HaError(HaError.Kind.COMMAND, "get_states:${errorCode(message)}"))
                    return
                }
                val array = message.opt("result") as? JSONArray
                if (array == null) {
                    listener.onError(HaError(HaError.Kind.PROTOCOL, "invalid_get_states"))
                    return
                }
                val entities = buildList {
                    for (index in 0 until array.length()) {
                        val item = array.optJSONObject(index) ?: continue
                        add(HaEntity.fromJson(item))
                    }
                }.sortedBy { it.title.lowercase() }
                synchronized(lock) { latestEntities = entities }
                lastResolved = entities.associate { it.entityId to signature(it) }
                listener.onEntities(entities)
            }

            "event" -> handleEvent(message.optJSONObject("event") ?: return)
        }
    }

    private fun handleEvent(event: JSONObject) {
        val data = event.optJSONObject("data") ?: return
        val newState = data.optJSONObject("new_state") ?: return
        val entity = HaEntity.fromJson(newState)
        if (entity.entityId.isEmpty()) return
        if (watchedEntityIds.isNotEmpty() && entity.entityId !in watchedEntityIds) return
        val previous = lastResolved[entity.entityId]
        val currentSignature = signature(entity)
        synchronized(lock) {
            latestEntities = latestEntities.map { existing ->
                if (existing.entityId == entity.entityId) entity else existing
            }
        }
        if (previous == currentSignature) return
        lastResolved = lastResolved + (entity.entityId to currentSignature)
        listener.onStateChanged(entity)
    }

    private fun signature(entity: HaEntity): String =
        entity.state + "\u0000" + entity.attributes.entries.joinToString("\u0001") { "${it.key}=${it.value}" }

    private fun describeMessage(message: JSONObject): String {
        val type = message.optString("type")
        val id = message.optInt("id", -1)
        if (type != "result") return "$type id=$id"
        return buildString {
            append("result id=").append(id)
            append(" success=").append(message.optBoolean("success", false))
            (message.opt("result") as? JSONArray)?.let { append(" size=").append(it.length()) }
            message.optJSONObject("error")?.optString("code")?.takeIf { it.isNotBlank() }
                ?.let { append(" error=").append(it) }
        }
    }

    private fun errorCode(message: JSONObject): String =
        message.optJSONObject("error")?.optString("code")?.trim()?.takeIf(String::isNotEmpty) ?: "unknown"

    private fun sleepBackoff(attempt: Int): Boolean {
        wake.drainPermits()
        try {
            if (!stopped.get()) wake.tryAcquire(backoffMillis(attempt), TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            // stop() interrupts the pause.
        }
        return !stopped.get()
    }

    internal companion object {
        private const val THREAD_NAME = "HyperIsland-HA-Session"
        private const val MAX_BACKOFF_SECONDS = 300L

        /** A home server is out of reach all day while the phone is away, so the pauses grow to five minutes. */
        fun backoffMillis(attempt: Int): Long = when {
            attempt <= 1 -> 3L
            attempt == 2 -> 6L
            attempt == 3 -> 12L
            attempt <= 5 -> 20L
            else -> (20L shl (attempt - 5).coerceAtMost(5)).coerceAtMost(MAX_BACKOFF_SECONDS)
        } * 1_000L
    }
}
