package io.github.leekin2.xhyperisland.xposed

import android.content.SharedPreferences
import io.github.leekin2.xhyperisland.data.ConfigStorageSchema
import io.github.leekin2.xhyperisland.data.RemotePrefsRouting
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.leekin2.xhyperisland.xposed.utils.safely
import io.github.libxposed.api.XposedModule
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReferenceArray

/**
 * RemotePreferences-backed configuration reader split across a small core group and shards.
 */
object ConfigManager {

    private const val TAG = "HyperIsland[ConfigManager]"

    @Volatile private var corePrefs: SharedPreferences? = null
    @Volatile private var initialized = false
    @Volatile private var module: XposedModule? = null

    private val shardPrefs = AtomicReferenceArray<SharedPreferences>(RemotePrefsRouting.SHARD_COUNT)
    private val appConfigCache = ConcurrentHashMap<String, CachedAppConfig>()

    @Volatile private var appPackagesCache = AppPackagesCache("", emptyList())

    private val changeListeners = mutableListOf<() -> Unit>()
    private val matchingChangeListeners = mutableListOf<Pair<(String) -> Boolean, () -> Unit>>()
    private val keyedChangeListeners = mutableMapOf<String, MutableList<() -> Unit>>()

    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        safely(TAG) {
            module?.log { "$TAG: prefs changed: key=$key" }
            invalidateCaches(key)
            notifyListeners(key)
        }
    }

    @Synchronized
    fun init(module: XposedModule) {
        if (initialized) return
        try {
            val p = module.getRemotePreferences(RemotePrefsRouting.CORE_NAME)
            p.registerOnSharedPreferenceChangeListener(prefsListener)
            corePrefs = p
            this.module = module
            initialized = true
            keyedChangeListeners.keys.forEach { prefsForKey(it.removePrefix(RemotePrefsRouting.KEY_PREFIX)) }
            module.log { "$TAG: remote prefs '${RemotePrefsRouting.CORE_NAME}' loaded" }
            notifyListeners()
        } catch (e: UnsupportedOperationException) {
            module.logWarn("$TAG: init failed: embedded framework, remote prefs unavailable")
            initialized = true
        } catch (e: Throwable) {
            module.logError("$TAG: init failed: ${e.brief()}")
            initialized = true
        }
    }

    @Synchronized
    fun addChangeListener(listener: () -> Unit) {
        changeListeners += listener
    }

    @Synchronized
    fun addChangeListener(key: String, listener: () -> Unit) {
        keyedChangeListeners.getOrPut(fk(key), ::mutableListOf).add(listener)
        prefsForKey(key)
    }

    /** Observe matching keys in groups already used by the feature. */
    @Synchronized
    fun addChangeListenerMatching(matches: (String) -> Boolean, listener: () -> Unit) {
        matchingChangeListeners += matches to listener
    }

    fun getBoolean(key: String, default: Boolean): Boolean =
        try {
            when (val value = appConfigValue(key)) {
                AppConfigMissing -> default
                null -> prefsForKey(key)?.getBoolean(fk(key), default) ?: default
                is Boolean -> value
                is String -> value.equals("true", ignoreCase = true)
                else -> default
            }
        }
        catch (_: ClassCastException) { default }

    fun getString(key: String, default: String = ""): String =
        try {
            val value = when (val stored = appConfigValue(key)) {
                AppConfigMissing -> default
                null -> prefsForKey(key)?.getString(fk(key), default) ?: default
                else -> stored.toString()
            }
            if (key.startsWith(ConfigStorageSchema.CHANNEL_TEMPLATE_PREFIX)) {
                ConfigStorageSchema.channelTemplate(value)
            } else value
        }
        catch (_: ClassCastException) { default }

    fun getLong(key: String, default: Long): Long =
        try {
            when (val value = appConfigValue(key)) {
                AppConfigMissing -> default
                null -> prefsForKey(key)?.getLong(fk(key), default) ?: default
                is Number -> value.toLong()
                is String -> value.toLongOrNull() ?: default
                else -> default
            }
        } catch (_: ClassCastException) {
            try { prefsForKey(key)?.getInt(fk(key), default.toInt())?.toLong() ?: default }
            catch (_: ClassCastException) { default }
        }

    fun getInt(key: String, default: Int): Int =
        try {
            when (val value = appConfigValue(key)) {
                AppConfigMissing -> default
                null -> prefsForKey(key)?.getLong(fk(key), default.toLong())?.toInt() ?: default
                is Number -> value.toInt()
                is String -> value.toIntOrNull() ?: default
                else -> default
            }
        }
        catch (_: ClassCastException) {
            try { prefsForKey(key)?.getInt(fk(key), default) ?: default }
            catch (_: ClassCastException) { default }
        }

    fun getDouble(key: String, default: Double): Double =
        numericValue(key)?.toDouble() ?: default

    fun getFloat(key: String, default: Float): Float =
        numericValue(key)?.toFloat() ?: default

    private fun numericValue(key: String): Number? {
        val value = appConfigValue(key) ?: try {
            val prefs = prefsForKey(key)
            try {
                prefs?.getString(fk(key), null)
            } catch (_: ClassCastException) {
                try {
                    prefs?.getLong(fk(key), 0L)
                } catch (_: ClassCastException) {
                    try {
                        prefs?.getInt(fk(key), 0)
                    } catch (_: ClassCastException) {
                        prefs?.getFloat(fk(key), Float.NaN)
                    }
                }
            }
        } catch (_: ClassCastException) {
            null
        }
        return when (value) {
            is Number -> value
            is String -> ConfigStorageSchema.decodeDouble(value)
            else -> null
        }
    }

    fun contains(key: String): Boolean = when (appConfigValue(key)) {
        AppConfigMissing -> false
        null -> prefsForKey(key)?.contains(fk(key)) ?: false
        else -> true
    }

    fun isDebugLogEnabled(): Boolean = getBoolean("pref_debug_log", false)

    fun isDebugModeEnabled(): Boolean = getBoolean("pref_debug_mode", false)

    fun disabledDebugHooks(): Set<String> =
        getString("pref_debug_disabled_hooks", "")
            .split(',')
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()

    fun isDebugHookDisabled(name: String): Boolean =
        name.isNotEmpty() && name in disabledDebugHooks()

    /** Returns channel ids that have explicit settings saved for [pkg]. */
    fun configuredChannelIds(pkg: String): Set<String> {
        val settings = appConfigJson(pkg)
            ?.optJSONObject("channels")
            ?.optJSONObject("settings")
            ?: return emptySet()
        val result = LinkedHashSet<String>()
        val keys = settings.keys()
        while (keys.hasNext()) {
            val id = keys.next()
            if (id.isNotEmpty()) result += id
        }
        return result
    }

    /** Scans saved per-app configs for all non-null values of [name] across toast, notification and channels. */
    fun appValues(name: String): List<String> {
        if (name.isEmpty()) return emptyList()
        val packages = LinkedHashSet<String>(appPackages())
        for (index in 0 until RemotePrefsRouting.SHARD_COUNT) {
            val prefs = shardPrefs.get(index) ?: loadShard(index) ?: continue
            val entries = runCatching { prefs.all }.getOrNull() ?: continue
            for (rawKey in entries.keys) {
                val key = rawKey.removePrefix(RemotePrefsRouting.KEY_PREFIX)
                if (key.startsWith("pref_app_config_")) {
                    val pkg = key.removePrefix("pref_app_config_")
                    if (pkg.isNotEmpty()) packages += pkg
                }
            }
        }
        val values = mutableListOf<String>()
        for (pkg in packages) {
            val json = appConfigJson(pkg) ?: continue
            collectFieldValue(json.optJSONObject("toast"), name, values)
            collectFieldValue(json.optJSONObject("notification"), name, values)
            collectFieldValue(json.optJSONObject("channels")?.optJSONObject("defaults"), name, values)
            val channelSettings = json.optJSONObject("channels")?.optJSONObject("settings")
            if (channelSettings != null) {
                val keys = channelSettings.keys()
                while (keys.hasNext()) {
                    collectFieldValue(channelSettings.optJSONObject(keys.next()), name, values)
                }
            }
        }
        return values
    }

    private fun collectFieldValue(obj: JSONObject?, name: String, target: MutableList<String>) {
        if (obj == null) return
        val value = obj.opt(name)
        if (value != null && value !== JSONObject.NULL) {
            target += value.toString()
        }
    }

    fun module(): XposedModule? = module

    private fun fk(key: String) = "${RemotePrefsRouting.KEY_PREFIX}$key"

    private fun appConfigValue(key: String): Any? {
        parseAppField(key, toastFields)?.let { field ->
            val config = appConfigJson(field.pkg) ?: return null
            return config.optJSONObject("toast")?.opt(field.name)?.takeUnless { it == JSONObject.NULL }
                ?: AppConfigMissing
        }
        parseAppField(key, notificationFields)?.let { field ->
            val config = appConfigJson(field.pkg) ?: return null
            return config.optJSONObject("notification")?.opt(field.name)?.takeUnless { it == JSONObject.NULL }
                ?: AppConfigMissing
        }
        parseAppField(key, appChannelDefaultFields)?.let { field ->
            val config = appConfigJson(field.pkg) ?: return null
            return config.optJSONObject("channels")
                ?.optJSONObject("defaults")
                ?.opt(field.name)
                ?.takeUnless { it == JSONObject.NULL }
                ?: AppConfigMissing
        }
        if (key.startsWith("pref_channels_")) {
            val pkg = key.removePrefix("pref_channels_")
            val config = appConfigJson(pkg) ?: return null
            val enabled = config.optJSONObject("channels")?.optJSONArray("enabled")
                ?: return AppConfigMissing
            return (0 until enabled.length()).joinToString(",") { enabled.optString(it) }
        }
        parseChannelField(key)?.let { field ->
            val config = appConfigJson(field.pkg) ?: return null
            val settings = config.optJSONObject("channels")
                ?.optJSONObject("settings")
                ?.optJSONObject(field.channelId)
                ?: return AppConfigMissing
            return settings.opt(field.name)?.takeUnless { it == JSONObject.NULL } ?: AppConfigMissing
        }
        return null
    }

    private fun appConfigJson(pkg: String): JSONObject? {
        val prefKey = "pref_app_config_$pkg"
        val raw = try {
            prefsForKey(prefKey)?.getString(fk(prefKey), null)
        } catch (_: Throwable) {
            null
        } ?: run {
            appConfigCache.remove(pkg)
            return null
        }
        appConfigCache[pkg]?.takeIf { it.raw == raw }?.let { return it.json }
        return try {
            JSONObject(raw).also { appConfigCache[pkg] = CachedAppConfig(raw, it) }
        } catch (_: Throwable) {
            appConfigCache.remove(pkg)
            null
        }
    }

    private fun parseAppField(key: String, fields: List<Pair<String, String>>): AppField? {
        for ((prefix, name) in fields) {
            if (key.startsWith(prefix)) return AppField(key.removePrefix(prefix), name)
        }
        return null
    }

    private fun parseChannelField(key: String): ChannelField? {
        for ((prefix, name) in channelFields) {
            if (!key.startsWith(prefix)) continue
            val rest = key.removePrefix(prefix)
            val pkg = appPackages().firstOrNull { rest == it || rest.startsWith("${it}_") }
                ?: continue
            if (rest.length <= pkg.length + 1) continue
            return ChannelField(pkg, rest.substring(pkg.length + 1), name)
        }
        return null
    }

    private fun appPackages(): List<String> {
        val csv = try { prefsForKey("pref_generic_whitelist")?.getString(fk("pref_generic_whitelist"), "") }
        catch (_: Throwable) { "" }
        val normalized = csv.orEmpty()
        appPackagesCache.takeIf { it.raw == normalized }?.let { return it.packages }
        return normalized.split(',')
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .sortedByDescending { it.length }
            .toList()
            .also { appPackagesCache = AppPackagesCache(normalized, it) }
    }

    private fun invalidateCaches(key: String?) {
        if (key == null) {
            appConfigCache.clear()
            appPackagesCache = AppPackagesCache("", emptyList())
            return
        }
        val rawKey = key.removePrefix(RemotePrefsRouting.KEY_PREFIX)
        if (rawKey.startsWith("pref_app_config_")) {
            appConfigCache.remove(rawKey.removePrefix("pref_app_config_"))
        }
        if (rawKey == "pref_generic_whitelist") {
            appPackagesCache = AppPackagesCache("", emptyList())
        }
    }

    private fun prefsForKey(key: String): SharedPreferences? {
        val index = RemotePrefsRouting.shardIndexForKey(key) ?: return corePrefs
        return shardPrefs.get(index) ?: loadShard(index)
    }

    private fun loadShard(index: Int): SharedPreferences? {
        shardPrefs.get(index)?.let { return it }
        val m = module ?: return null
        return synchronized(this) {
            shardPrefs.get(index) ?: try {
                val name = RemotePrefsRouting.shardName(index)
                m.getRemotePreferences(name).also { prefs ->
                    prefs.registerOnSharedPreferenceChangeListener(prefsListener)
                    shardPrefs.set(index, prefs)
                    m.log { "$TAG: remote prefs '$name' loaded" }
                }
            } catch (e: Throwable) {
                m.logError("$TAG: shard $index load failed: ${e.brief()}")
                null
            }
        }
    }

    private fun notifyListeners(key: String? = null) {
        val listeners = synchronized(this) {
            val rawKey = key?.removePrefix(RemotePrefsRouting.KEY_PREFIX)
            val matching = matchingChangeListeners.mapNotNull { (matches, listener) ->
                listener.takeIf { rawKey == null || matches(rawKey) }
            }
            changeListeners + matching + if (key == null) keyedChangeListeners.values.flatten()
            else keyedChangeListeners[key].orEmpty()
        }
        listeners.forEach { runCatching { it() } }
    }

    private data class AppField(val pkg: String, val name: String)
    private data class ChannelField(val pkg: String, val channelId: String, val name: String)
    private data class CachedAppConfig(val raw: String, val json: JSONObject)
    private data class AppPackagesCache(val raw: String, val packages: List<String>)
    private object AppConfigMissing

    private val toastFields = sortedFields(ConfigStorageSchema.toastFields)
    private val notificationFields = sortedFields(ConfigStorageSchema.notificationFields)
    private val appChannelDefaultFields = sortedFields(ConfigStorageSchema.appChannelDefaultFields)
    private val channelFields = sortedFields(ConfigStorageSchema.channelFields)

    private fun sortedFields(fields: Map<String, ConfigStorageSchema.LegacyField>): List<Pair<String, String>> =
        fields.entries.sortedByDescending { it.value.prefix.length }.map { it.value.prefix to it.key }
}
