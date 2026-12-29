package io.github.leekin2.xhyperisland.compose.service

import android.content.Context
import io.github.leekin2.xhyperisland.data.ConfigStorageSchema
import io.github.leekin2.xhyperisland.data.ScopePackages
import io.github.leekin2.xhyperisland.utils.RootShell
import org.json.JSONObject
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilderFactory

/** What the original HyperIsland app on this device has stored. */
internal class OriginalSettings(
    /** In the format of [ConfigBackupService.exportJson]. */
    val backup: String,
    /** JSON list of the presets the user saved, or null. */
    val presets: String?,
)

/** [empty] means the files were readable, but nothing was ever changed in HyperIsland. */
internal class OriginalSettingsException(val empty: Boolean) : IllegalStateException()

/**
 * Reads the settings of the original HyperIsland app on the same device. Android keeps the files of an app
 * private, so this needs root. HyperIsland's files are only read, and nothing comes from the network.
 */
internal object OriginalSettingsReader {
    private const val SETTINGS_FILE = "FlutterSharedPreferences.xml"
    private const val PRESETS_FILE = "HyperIslandPresets.xml"
    private const val KEY_PRESETS = "local_presets"
    private const val KEY_PREFIX = "flutter."
    private const val EXIT_MISSING = 44
    private const val MAX_BYTES = 4 * 1024 * 1024

    /** Our own welcome steps, version notes and bottom bar stay as they are. */
    private val skippedKeys = ConfigStorageSchema.privateKeys + setOf(
        "pref_onboarding_completed",
        "pref_config_app_version",
        "pref_navigation_bar_style",
        "pref_floating_navigation_bar",
        "pref_liquid_glass_navigation_bar",
    )

    fun read(context: Context): OriginalSettings {
        val folder = runCatching {
            context.packageManager.getApplicationInfo(ScopePackages.ORIGINAL_HYPERISLAND, 0).dataDir + "/shared_prefs"
        }.getOrElse { throw OriginalSettingsException(empty = false) }
        val settings = readFile("$folder/$SETTINGS_FILE") ?: throw OriginalSettingsException(empty = true)
        return OriginalSettings(
            backup = toBackup(settings) ?: throw OriginalSettingsException(empty = true),
            presets = runCatching { readFile("$folder/$PRESETS_FILE")?.let(::savedPresets) }.getOrNull(),
        )
    }

    /** Null when the file does not exist; throws when root is refused or the file is far too large. */
    private fun readFile(path: String): ByteArray? {
        val result = runCatching { RootShell.run(readCommand(path)) }
            .getOrElse { throw OriginalSettingsException(empty = false) }
        return when {
            result.exitCode == EXIT_MISSING -> null
            result.exitCode != 0 || result.stdout.size > MAX_BYTES -> throw OriginalSettingsException(empty = false)
            else -> result.stdout
        }
    }

    /**
     * Android hides the folders of other apps from an app, and a root shell started by the app shares that view
     * in the default setting of Magisk and KernelSU. The first process of the system sees every folder.
     */
    private fun readCommand(path: String) =
        "for f in '/proc/1/root$path' '$path'; do " +
            "[ -f \"\$f\" ] && { head -c ${MAX_BYTES + 1} \"\$f\"; exit; }; " +
            "done; exit $EXIT_MISSING"

    /** Null when the file holds no setting that belongs in a backup. */
    internal fun toBackup(xml: ByteArray): String? {
        val settings = JSONObject()
        entries(xml).forEach { (name, value) ->
            val key = name.removePrefix(KEY_PREFIX)
            if (key.length == name.length || !key.startsWith("pref_") || key in skippedKeys) return@forEach
            settings.put(key, value)
        }
        if (settings.length() == 0) return null
        return JSONObject()
            .put("version", settings.optInt("pref_config_schema_version", 1))
            .put("settings", settings)
            .toString()
    }

    internal fun savedPresets(xml: ByteArray): String? =
        entries(xml)[KEY_PRESETS]?.toString()?.takeIf(String::isNotBlank)

    /** Names and values of an Android preferences file. Sets are not used by HyperIsland. */
    private fun entries(xml: ByteArray): Map<String, Any> {
        val root = runCatching {
            DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(ByteArrayInputStream(xml)).documentElement
        }.getOrElse { throw OriginalSettingsException(empty = false) }
        val result = LinkedHashMap<String, Any>()
        for (index in 0 until root.childNodes.length) {
            val entry = root.childNodes.item(index) as? Element ?: continue
            val raw = entry.getAttribute("value")
            val value: Any? = when (entry.tagName) {
                "string" -> entry.textContent.orEmpty().let { text ->
                    if (text.startsWith(ConfigStorageSchema.DOUBLE_PREFIX)) ConfigStorageSchema.decodeDouble(text) else text
                }
                "boolean" -> raw.toBooleanStrictOrNull()
                "int", "long" -> raw.toLongOrNull()
                "float" -> raw.toDoubleOrNull()
                else -> null
            }
            if (value != null) result[entry.getAttribute("name")] = value
        }
        return result
    }
}
