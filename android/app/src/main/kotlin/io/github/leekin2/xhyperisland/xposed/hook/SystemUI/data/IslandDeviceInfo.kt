package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.data

import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.os.Build
import java.util.Locale

internal data class DeviceInfoSnapshot(
    val manufacturer: String,
    val model: String,
    val chipset: String,
) {
    val displayName: String
        get() = listOf(manufacturer, model)
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase(Locale.getDefault()) }
            .joinToString(" ")
}

internal fun resolveDeviceInfo(): DeviceInfoSnapshot {
    val manufacturer = Build.MANUFACTURER
        .trim()
        .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
        .ifBlank { "Android" }
    val marketName = readSystemProperty(
        "ro.product.marketname",
        "ro.product.vendor.marketname",
        "ro.product.odm.marketname",
    )
    val rawModel = marketName.ifBlank { Build.MODEL.orEmpty().trim() }
    val model = rawModel
        .removePrefix(manufacturer)
        .trim()
        .ifBlank { rawModel.ifBlank { Build.DEVICE.orEmpty() } }
    val chipset = readSystemProperty(
        "ro.soc.model",
        "ro.board.platform",
        "ro.hardware",
    ).ifBlank { Build.HARDWARE.orEmpty() }.ifBlank { "Unknown" }
    return DeviceInfoSnapshot(manufacturer, model, chipset)
}

private fun readSystemProperty(vararg keys: String): String {
    val systemProperties = runCatching { Class.forName("android.os.SystemProperties") }.getOrNull()
        ?: return ""
    val get = runCatching { systemProperties.getMethod("get", String::class.java, String::class.java) }
        .getOrNull() ?: return ""
    keys.forEach { key ->
        val value = runCatching { get.invoke(null, key, "") as? String }
            .getOrNull()
            .orEmpty()
            .trim()
        if (value.isNotBlank()) return value
    }
    return ""
}

internal enum class DurationUnit(val millis: Long) {
    DAY(86_400_000L),
    HOUR(3_600_000L),
    MINUTE(60_000L),
    SECOND(1_000L),
}

/** The largest unit and, for days and hours, the one below it: "1 day, 4 hr" says enough on an island. */
internal fun durationParts(millis: Long): List<Pair<Long, DurationUnit>> {
    val largest = DurationUnit.entries.firstOrNull { millis >= it.millis } ?: return listOf(0L to DurationUnit.SECOND)
    val next = when (largest) {
        DurationUnit.DAY -> DurationUnit.HOUR
        DurationUnit.HOUR -> DurationUnit.MINUTE
        else -> null
    }
    return listOfNotNull(
        millis / largest.millis to largest,
        next?.let { millis % largest.millis / it.millis to it }?.takeIf { it.first > 0L },
    )
}

internal fun formatDuration(millis: Long, locale: Locale): String {
    val measures = durationParts(millis).map { (amount, unit) ->
        Measure(
            amount,
            when (unit) {
                DurationUnit.DAY -> MeasureUnit.DAY
                DurationUnit.HOUR -> MeasureUnit.HOUR
                DurationUnit.MINUTE -> MeasureUnit.MINUTE
                DurationUnit.SECOND -> MeasureUnit.SECOND
            },
        )
    }
    return MeasureFormat.getInstance(locale, MeasureFormat.FormatWidth.SHORT).formatMeasures(*measures.toTypedArray())
}
