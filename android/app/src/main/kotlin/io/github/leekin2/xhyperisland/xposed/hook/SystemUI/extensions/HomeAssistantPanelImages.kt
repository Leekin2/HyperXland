package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions

import android.graphics.drawable.Icon
import android.graphics.Bitmap
import io.github.leekin2.xhyperisland.core.net.SmallHttp
import io.github.leekin2.xhyperisland.homeassistant.HaEntity
import io.github.leekin2.xhyperisland.homeassistant.HaImageAddress
import io.github.leekin2.xhyperisland.homeassistant.HaSubscription
import io.github.leekin2.xhyperisland.xposed.utils.safely
import io.github.libxposed.api.XposedModule
import java.util.concurrent.ConcurrentHashMap

internal class HomeAssistantPanelImages(
    private val serverUrl: () -> String,
    private val tokenProvider: () -> String,
    private val isSubscriptionShowing: (HaSubscription) -> Boolean,
    private val onImageReady: (String) -> Unit,
    private val moduleProvider: () -> XposedModule?,
    private val reportError: (XposedModule, String) -> Unit,
    private val reportDebug: (XposedModule, () -> String) -> Unit,
) {
    fun hasImage(path: String, version: String): Boolean {
        if (path.isBlank()) return false
        val url = HaImageAddress.of(serverUrl(), path).url
        return cachedEntityImage(entityImageKey(url, version), url, allowStale = false) != null
    }

    /**
     * 设备面板左侧图标用的实体图片位图缓存（LRU）。
     *
     * key 是 [entityImageKey]（绝对地址 + 图片版本号）：HA 的 image 实体换图时版本号会变，
     * 换 key 即失效，**图片没换就不会重新下载**，比定时轮询省电得多。
     * 面板图标只有 58dp，采样上限 [ENTITY_IMAGE_MAX_PX] 足够，把每个位图控制在 ~80KB。
     * 所有访问都必须拿 [entityImageCache] 的锁（主线程与下载线程都会碰）。
     */
    private val entityImageCache = object : LinkedHashMap<String, CachedEntityImage>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedEntityImage>): Boolean =
            size > ENTITY_IMAGE_CACHE_MAX
    }

    /** 在途下载的 key 集合：同一个 key 只允许一次请求。 */
    private val entityImagePending = java.util.Collections.synchronizedSet(HashSet<String>())

    /** key → 上次发起下载的时间；失败时限流重试，成功且未过期时不会再发。 */
    private val entityImageAttempts = ConcurrentHashMap<String, Long>()

    /** 实体图片下载线程（单线程串行，避免同时在拉多张图）。 */
    private val entityImageExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "HyperIsland-HA-image").apply { isDaemon = true }
    }

    private data class CachedEntityImage(val bitmap: Bitmap, val at: Long, val url: String)

    /**
     * 设备面板左侧图标：实体图片（image / camera 的 `entity_picture`）或本地自定义图片。
     *
     * 实体图片要带 Bearer 令牌拉取，不能在渲染线程同步下载（渲染既可能发生在主线程的轮播里，
     * 也可能发生在 WS 回调线程）。所以这里只读缓存：未命中就丢给后台线程下载并先返回 null，
     * 下载完成后再重投一次（见 [requestEntityImage]）。
     */
    fun panelLogo(subscription: HaSubscription, values: Map<String, HaEntity>): Icon? {
        val entityId = subscription.deviceImageEntityId
        if (entityId.isBlank()) return loadCustomIcon(subscription.deviceIconPath)
        val entity = values[entityId]
        val path = entity?.entityPictureUrl.orEmpty()
        if (path.isBlank()) return null
        val address = HaImageAddress.of(serverUrl(), path)
        val url = address.url
        val version = entity?.imageVersion.orEmpty()
        val key = entityImageKey(url, version)
        // 有版本号（image 实体）：只有版本变化才取图，图片没换一次都不请求；
        // 没版本号（camera 等）：退回 TTL，过期后跟着面板重投顺带刷新。
        val current = cachedEntityImage(key, url, allowStale = false)
        val stale = current == null ||
            (version.isBlank() && System.currentTimeMillis() - current.at >= ENTITY_IMAGE_TTL_MS)
        // 只有「这条订阅正在显示」时才允许取图：条件已不满足（岛已撤）、订阅被禁用、
        // 或配置刚重载还没重新评估时，一张都不许拉 —— 不然面板都没了图片还在后台下载，纯白耗电。
        if (stale && isSubscriptionShowing(subscription)) requestEntityImage(key, address, entityId)
        // 换图时新旧位图是两个 key：新图没下完之前先拿同一地址的旧图顶上，避免图标闪一下空白。
        val shown = current ?: cachedEntityImage(key, url, allowStale = true)
        return shown?.let { Icon.createWithBitmap(it.bitmap) }
    }

    /**
     * 缓存键：绝对地址 + 图片版本号。
     *
     * 版本号为空（实体不提供换图信号）时退化成纯地址键，由 TTL 兜底。
     */
    private fun entityImageKey(url: String, version: String): String =
        if (version.isBlank()) url else "$url#$version"

    /**
     * 读缓存。[allowStale] 为 true 时，精确 key 未命中会退回**同一地址**的旧版本位图
     * （面板先显示旧图，新图下完再替换）；为 false 时只认精确 key，用于签名里的就绪判定。
     */
    private fun cachedEntityImage(key: String, url: String, allowStale: Boolean): CachedEntityImage? =
        synchronized(entityImageCache) {
            entityImageCache[key] ?: if (allowStale) entityImageCache.values.lastOrNull { it.url == url } else null
        }

    /**
     * 后台下载实体图片；成功后清掉相关订阅的内容签名，让下一次评估把图片补上。
     *
     * [key] 是带版本号的缓存键（限流、去重、落缓存都用它），[address] 才是真正要请求的地址。
     */
    private fun requestEntityImage(key: String, address: HaImageAddress, entityId: String) {
        val url = address.url
        val now = System.currentTimeMillis()
        entityImageAttempts[key]?.let { if (now - it < ENTITY_IMAGE_RETRY_MS) return }
        // key 带版本号，会随每次换图新增；失败记录必须限长，否则这个 map 会一直长。
        if (entityImageAttempts.size > ENTITY_IMAGE_ATTEMPTS_MAX) {
            entityImageAttempts.entries.removeAll { now - it.value >= ENTITY_IMAGE_RETRY_MS }
        }
        synchronized(entityImagePending) { if (!entityImagePending.add(key)) return }
        entityImageAttempts[key] = now
        val token = if (address.own) tokenProvider() else ""
        runCatching {
            entityImageExecutor.execute {
                safely(TAG) {
                    val bitmap = try {
                        downloadEntityImage(url, token)
                    } finally {
                        synchronized(entityImagePending) { entityImagePending.remove(key) }
                    } ?: return@safely
                    synchronized(entityImageCache) {
                        val iterator = entityImageCache.entries.iterator()
                        while (iterator.hasNext()) {
                            val existing = iterator.next().key
                            if (existing != key && existing.startsWith("$url#")) iterator.remove()
                        }
                        entityImageCache[key] = CachedEntityImage(bitmap, System.currentTimeMillis(), url)
                    }
                    entityImageAttempts.remove(key)
                    moduleProvider()?.let { reportDebug(it) { "entity image ready entity=$entityId ${bitmap.width}x${bitmap.height}" } }
                    onImageReady(entityId)
                }
            }
        }.onFailure {
            synchronized(entityImagePending) { entityImagePending.remove(key) }
        }
    }

    /** Null, with a line in the log, when there is no picture to be had. */
    private fun downloadEntityImage(url: String, token: String): Bitmap? {
        val headers = buildMap {
            put("Accept", "image/*")
            // Home Assistant's own examples add `?time=` for this. Here the address is also a cache key and part of
            // the island's content, so it must stay the same.
            put("Cache-Control", "no-cache")
            if (token.isNotBlank()) put("Authorization", "Bearer $token")
        }
        val problem = try {
            val reply = SmallHttp.request(url, headers, timeoutMs = ENTITY_IMAGE_TIMEOUT_MS, maxBytes = ENTITY_IMAGE_MAX_BYTES)
            val bitmap = if (reply.ok) decodeSampledImage(reply.body) else null
            if (bitmap != null) return bitmap
            "http ${reply.code}"
        } catch (e: Exception) {
            e.javaClass.simpleName
        }
        moduleProvider()?.let { reportError(it, "entity image failed: $problem") }
        return null
    }

    /** 按 [ENTITY_IMAGE_MAX_PX] 采样解码；面板图标只有 58dp，不需要原图。 */
    private fun decodeSampledImage(bytes: ByteArray): Bitmap? {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sampleSize = 1
        while (bounds.outWidth / sampleSize > ENTITY_IMAGE_MAX_PX || bounds.outHeight / sampleSize > ENTITY_IMAGE_MAX_PX) {
            sampleSize *= 2
        }
        return android.graphics.BitmapFactory.decodeByteArray(
            bytes,
            0,
            bytes.size,
            android.graphics.BitmapFactory.Options().apply { inSampleSize = sampleSize },
        )
    }

    private companion object {
        private const val TAG = "HyperIsland[HomeAssistant]"
        private const val ENTITY_IMAGE_CACHE_MAX = 6
        private const val ENTITY_IMAGE_MAX_PX = 144
        private const val ENTITY_IMAGE_TIMEOUT_MS = 4000
        private const val ENTITY_IMAGE_MAX_BYTES = 8 * 1024 * 1024

        /**
         * 兜底刷新间隔，**只对拿不到版本号的实体生效**（camera 等）。
         *
         * HA 的 image 实体有 `image_last_updated`，换图会随 state_changed 推过来，走的是版本驱动、
         * 零轮询；这类实体完全不吃这个 TTL。只有不会随图片变化而改状态的实体（camera 快照）
         * 才按这个间隔、在面板因其它数据重投时顺带刷新一次。
         */
        private const val ENTITY_IMAGE_TTL_MS = 5 * 60 * 1000L

        /** 同一 key 的最短重试间隔，避免下载失败后每次状态更新都打一次 HA。 */
        private const val ENTITY_IMAGE_RETRY_MS = 60 * 1000L

        /** 失败限流记录的条数上限，超过就顺手清掉已过期的。 */
        private const val ENTITY_IMAGE_ATTEMPTS_MAX = 32
    }
}
