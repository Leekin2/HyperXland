package io.github.leekin2.xhyperisland.compose.data

import android.content.Context
import android.content.SharedPreferences
import io.github.leekin2.xhyperisland.compose.service.ConfigBackupService
import io.github.leekin2.xhyperisland.compose.service.InvalidConfigException
import org.json.JSONArray
import org.json.JSONObject

/**
 * Local configuration preset stored on device.
 *
 * [fromJson] ignores unknown fields so JSON copied from upstream HyperIsland stays readable.
 */
internal data class ConfigPreset(
    val id: String,
    val title: String,
    val content: String,
    val author: String,
    val createdAt: Long = 0L,
    val sections: Map<String, JSONObject>,
) {
    fun toJson(): JSONObject {
        val sectionsJson = JSONObject()
        sections.forEach { (id, value) -> sectionsJson.put(id, value) }
        return JSONObject()
            .put("id", id)
            .put("title", title)
            .put("content", content)
            .put("author", author)
            .put("createdAt", createdAt)
            .put("sections", sectionsJson)
    }

    companion object {
        fun fromJson(json: JSONObject): ConfigPreset {
            val sectionsJson = json.optJSONObject("sections") ?: JSONObject()
            val sections = LinkedHashMap<String, JSONObject>()
            sectionsJson.keys().forEach { id ->
                sectionsJson.optJSONObject(id)?.let { sections[id] = it }
            }
            return ConfigPreset(
                id = json.optString("id"),
                title = json.optString("title"),
                content = json.optString("content"),
                author = json.optString("author"),
                createdAt = json.optLong("createdAt", 0L),
                sections = sections,
            )
        }
    }
}

internal const val PRESET_TITLE_MAX = 40
internal const val PRESET_CONTENT_MAX = 200
internal const val PRESET_AUTHOR_MAX = 40

/**
 * Stores local presets in `HyperIslandPresets` separately from `FlutterSharedPreferences`
 * so presets are not synced into the Xposed process or mixed into full backups.
 */
internal object PresetStore {
    private const val PRESETS_PREFS = "HyperIslandPresets"
    private const val KEY_LOCAL = "local_presets"
    private const val FLUTTER_PREFS = "FlutterSharedPreferences"
    private const val FLUTTER_PREFIX = "flutter."
    private const val DOUBLE_PREFIX = "VGhpcyBpcyB0aGUgcHJlZml4IGZvciBEb3VibGUu"
    private val appLabels = LinkedHashMap<String, String>(512, 0.75f, true)

    fun loadLocal(context: Context): List<ConfigPreset> =
        presetsPrefs(context).getString(KEY_LOCAL, null)?.let(::parseList).orEmpty()

    /** How many presets [addMissing] would add. */
    fun countMissing(context: Context, raw: String): Int = missingPresets(loadLocal(context), parseList(raw)).size

    /** Adds presets saved in HyperIsland. One that is already here stays as it is. */
    fun addMissing(context: Context, raw: String): Int {
        val current = loadLocal(context)
        val added = missingPresets(current, parseList(raw))
        if (added.isNotEmpty()) persist(context, current + added)
        return added.size
    }

    internal fun missingPresets(current: List<ConfigPreset>, incoming: List<ConfigPreset>): List<ConfigPreset> {
        val known = current.mapTo(HashSet()) { it.id }
        return incoming.filter { it.title.isNotBlank() && it.sections.isNotEmpty() && known.add(it.id) }
    }

    internal fun parseList(raw: String): List<ConfigPreset> = runCatching {
        val array = JSONArray(raw)
        List(array.length()) { index ->
            ConfigPreset.fromJson(array.optJSONObject(index) ?: JSONObject())
        }.filter { it.id.isNotEmpty() }
    }.getOrDefault(emptyList())

    fun saveLocal(context: Context, preset: ConfigPreset) {
        val updated = loadLocal(context).toMutableList()
        updated.removeAll { it.id == preset.id }
        updated.add(0, preset)
        persist(context, updated)
    }

    fun deleteLocal(context: Context, id: String) {
        persist(context, loadLocal(context).filterNot { it.id == id })
    }

    fun snapshot(context: Context, leafIds: Set<String>): Map<String, JSONObject> {
        val prefs = flutterPrefs(context)
        val entries = logicalEntries(prefs)
        val roots = appConfigRoots(prefs)
        val result = LinkedHashMap<String, JSONObject>()
        leafIds.forEach { id ->
            parseAppConfigLeafId(id)?.let { (kind, packageName) ->
                val root = roots[packageName] ?: return@forEach
                val partial = JSONObject()
                kind.subKeys.forEach { sub ->
                    root.optJSONObject(sub)?.let { partial.put(sub, it) }
                }
                if (partial.length() > 0) {
                    result[id] = JSONObject().put(APP_CONFIG_PREFIX + packageName, partial)
                }
                return@forEach
            }
            val section = findConfigSection(id) ?: return@forEach
            val values = JSONObject()
            entries.forEach { (key, value) ->
                if (section.matches(key)) values.put(key, exportValue(value))
            }
            result[id] = values
        }
        return result
    }

    fun apply(context: Context, preset: ConfigPreset, selectedSectionIds: Set<String>) {
        if (selectedSectionIds.isEmpty()) return
        val prefs = flutterPrefs(context)
        val editor = prefs.edit()
        val appRoots = appConfigRoots(prefs).toMutableMap()
        preset.sections.forEach { (id, values) ->
            if (id !in selectedSectionIds) return@forEach
            parseAppConfigLeafId(id)?.let { (kind, packageName) ->
                val prefKey = APP_CONFIG_PREFIX + packageName
                val partial = values.optJSONObject(prefKey) ?: return@forEach
                val existing = appRoots.getOrPut(packageName) { JSONObject() }
                kind.subKeys.forEach { sub -> existing.remove(sub) }
                kind.subKeys.forEach { sub -> partial.optJSONObject(sub)?.let { existing.put(sub, it) } }
                if (existing.length() == 0) editor.remove(storageKey(prefKey))
                else editor.putString(storageKey(prefKey), existing.toString())
                return@forEach
            }

            val section = findConfigSection(id) ?: return@forEach
            val validated = validateSectionValues(section, values)
            (section.allExactKeys + logicalEntries(prefs).keys.filter(section::matches)).distinct()
                .filterNot { it in validated.invalidKeys }
                .forEach { key -> editor.remove(storageKey(key)) }
            validated.values.forEach { (key, value) ->
                when (value) {
                    is Boolean -> editor.putBoolean(storageKey(key), value)
                    is Int, is Long -> editor.putLong(storageKey(key), (value as Number).toLong())
                    is Double, is Float -> editor.putString(storageKey(key), DOUBLE_PREFIX + (value as Number).toDouble())
                    is String -> editor.putString(storageKey(key), value)
                }
            }
        }
        editor.apply()
    }

    internal data class ValidatedSectionValues(
        val values: Map<String, Any>,
        val invalidKeys: Set<String>,
    )

    internal fun validateSectionValues(section: ConfigSection, values: JSONObject): ValidatedSectionValues {
        val checked = LinkedHashMap<String, Any>()
        val invalid = LinkedHashSet<String>()
        values.keys().forEach { key ->
            // A copied preset may come from somebody else: it only sets what its section covers.
            if (!section.matches(key)) return@forEach
            val raw = values.opt(key)?.takeIf { it !== JSONObject.NULL }
            if (raw == null) {
                invalid += key
                return@forEach
            }
            try {
                checked[key] = ConfigBackupService.checkedValue(key, raw)
            } catch (_: InvalidConfigException) {
                invalid += key
            }
        }
        return ValidatedSectionValues(checked, invalid)
    }

    fun reset(context: Context, selectedSectionIds: Set<String>) {
        val prefs = flutterPrefs(context)
        val entries = logicalEntries(prefs)
        val roots = appConfigRoots(prefs)
        val editor = prefs.edit()
        selectedSectionIds.forEach { id ->
            val appLeaf = parseAppConfigLeafId(id)
            if (appLeaf != null) {
                val (kind, packageName) = appLeaf
                val root = roots[packageName] ?: return@forEach
                kind.subKeys.forEach(root::remove)
                val key = storageKey(APP_CONFIG_PREFIX + packageName)
                if (root.length() == 0) editor.remove(key)
                else editor.putString(key, root.toString())
            } else {
                val section = findConfigSection(id) ?: return@forEach
                (section.allExactKeys + entries.keys.filter(section::matches)).distinct()
                    .forEach { editor.remove(storageKey(it)) }
            }
        }
        editor.apply()
    }

    fun appConfigSectionTree(context: Context): List<ConfigSection> {
        val roots = appConfigRoots(flutterPrefs(context))
        val notificationApps = ArrayList<ConfigSection>()
        val toastApps = ArrayList<ConfigSection>()
        roots.forEach { (packageName, root) ->
            val label = appLabel(context, packageName)
            if (root.has("notification") || root.has("channels")) {
                notificationApps += appLeafSection(AppConfigKind.Notification, packageName, label)
            }
            if (root.has("toast")) {
                toastApps += appLeafSection(AppConfigKind.Toast, packageName, label)
            }
        }
        notificationApps.sortBy { it.title?.lowercase() }
        toastApps.sortBy { it.title?.lowercase() }
        return ConfigSectionGroups.map { section ->
            when (section.id) {
                "notification" -> section.copy(children = notificationApps)
                "toast" -> section.copy(children = toastApps)
                else -> section
            }
        }
    }

    fun appLabel(context: Context, packageName: String): String {
        synchronized(appLabels) { appLabels[packageName]?.let { return it } }
        val label = runCatching {
            val packageManager = context.packageManager
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)).toString()
        }.getOrDefault(packageName)
        synchronized(appLabels) {
            appLabels[packageName] = label
            while (appLabels.size > 512) appLabels.remove(appLabels.keys.first())
        }
        return label
    }

    private fun appLeafSection(kind: AppConfigKind, packageName: String, label: String): ConfigSection =
        ConfigSection(
            id = appConfigLeafId(kind, packageName),
            titleRes = kind.titleRes,
            title = label,
        )

    fun presetSectionTree(context: Context, leafIds: Set<String>): List<ConfigSection> {
        fun filter(node: ConfigSection): ConfigSection? {
            if (node.children.isEmpty()) return node.takeIf { it.id in leafIds }
            val children = node.children.mapNotNull { filter(it) }
            return node.takeIf { children.isNotEmpty() }?.copy(children = children)
        }
        val appLeaves = leafIds.mapNotNull { id ->
            parseAppConfigLeafId(id)?.let { it.first to it.second }
        }
        return ConfigSectionGroups.mapNotNull { group ->
            when (group.id) {
                "notification" -> appChildren(context, group, appLeaves, AppConfigKind.Notification)
                "toast" -> appChildren(context, group, appLeaves, AppConfigKind.Toast)
                else -> filter(group)
            }
        } + leafIds
            .filter { parseAppConfigLeafId(it) == null && findConfigSection(it) == null }
            .map { ConfigSection(id = it, titleRes = 0, title = it) }
    }

    private fun appChildren(
        context: Context,
        group: ConfigSection,
        appLeaves: List<Pair<AppConfigKind, String>>,
        kind: AppConfigKind,
    ): ConfigSection? {
        val children = appLeaves
            .filter { it.first == kind }
            .map { (_, packageName) -> appLeafSection(kind, packageName, appLabel(context, packageName)) }
            .sortedBy { it.title?.lowercase() }
        return group.takeIf { children.isNotEmpty() }?.copy(children = children)
    }

    private fun appConfigRoots(prefs: SharedPreferences): Map<String, JSONObject> {
        val result = LinkedHashMap<String, JSONObject>()
        logicalEntries(prefs).forEach { (key, value) ->
            if (!key.startsWith(APP_CONFIG_PREFIX) || value !is String) return@forEach
            runCatching { JSONObject(value) }.getOrNull()?.let {
                result[key.removePrefix(APP_CONFIG_PREFIX)] = it
            }
        }
        return result
    }

    fun sectionKeyCounts(context: Context): Map<String, Int> {
        val keys = logicalEntries(flutterPrefs(context)).keys
        val result = LinkedHashMap<String, Int>()
        ConfigSectionGroups.forEach { top ->
            top.leafIds.forEach { leafId ->
                val section = findConfigSection(leafId) ?: return@forEach
                result[leafId] = keys.count(section::matches)
            }
        }
        return result
    }

    private fun persist(context: Context, presets: List<ConfigPreset>) {
        val array = JSONArray()
        presets.forEach { array.put(it.toJson()) }
        presetsPrefs(context).edit().putString(KEY_LOCAL, array.toString()).apply()
    }

    private fun presetsPrefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PRESETS_PREFS, Context.MODE_PRIVATE)

    private fun flutterPrefs(context: Context): SharedPreferences =
        context.getSharedPreferences(FLUTTER_PREFS, Context.MODE_PRIVATE)

    private fun logicalEntries(prefs: SharedPreferences): Map<String, Any?> = prefs.all
        .filterKeys { it.startsWith(FLUTTER_PREFIX) }
        .mapKeys { it.key.removePrefix(FLUTTER_PREFIX) }

    private fun exportValue(value: Any?): Any = if (value is String && value.startsWith(DOUBLE_PREFIX)) {
        value.removePrefix(DOUBLE_PREFIX).toDoubleOrNull() ?: value
    } else {
        value ?: JSONObject.NULL
    }

    private fun storageKey(key: String): String =
        if (key.startsWith(FLUTTER_PREFIX)) key else FLUTTER_PREFIX + key
}
