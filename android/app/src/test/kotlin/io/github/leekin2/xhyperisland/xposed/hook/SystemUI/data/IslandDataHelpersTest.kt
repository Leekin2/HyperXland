package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class IslandDataHelpersTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun durationKeepsTheTwoLargestUnits() {
        val minute = 60_000L
        assertEquals(listOf(0L to DurationUnit.SECOND), durationParts(-5_000L))
        assertEquals(listOf(0L to DurationUnit.SECOND), durationParts(999L))
        assertEquals(listOf(5L to DurationUnit.SECOND), durationParts(5_400L))
        assertEquals(listOf(45L to DurationUnit.MINUTE), durationParts(45 * minute + 30_000L))
        assertEquals(listOf(2L to DurationUnit.HOUR), durationParts(2 * 60 * minute))
        assertEquals(listOf(2L to DurationUnit.HOUR, 5L to DurationUnit.MINUTE), durationParts((2 * 60 + 5) * minute))
        assertEquals(
            listOf(3L to DurationUnit.DAY, 4L to DurationUnit.HOUR),
            durationParts(((3 * 24 + 4) * 60 + 12) * minute),
        )
        assertEquals(listOf(1L to DurationUnit.DAY), durationParts((24 * 60 + 12) * minute))
    }

    @Test
    fun deviceInfoDisplayNameDeduplicatesManufacturerCaseInsensitively() {
        assertEquals("Xiaomi 15 Pro", DeviceInfoSnapshot("Xiaomi", "15 Pro", "SM8750").displayName)
        assertEquals("Xiaomi", DeviceInfoSnapshot("Xiaomi", "xiaomi", "SM8750").displayName)
        assertEquals("15", DeviceInfoSnapshot("", "15", "SM8750").displayName)
    }

    @Test
    fun readKeyValueFileParsesEqualsAndColonDelimitersAndIgnoresMalformedLines() {
        val file = tempFolder.newFile("uevent")
        file.writeText(
            """
            POWER_SUPPLY_CURRENT_NOW=-123456
            POWER_SUPPLY_VOLTAGE_NOW=4250000
            MemTotal: 16384000 kB
            badline
            =missingKey
            """.trimIndent(),
        )
        val parsed = readKeyValueFile(file)
        assertEquals("-123456", parsed["POWER_SUPPLY_CURRENT_NOW"])
        assertEquals("4250000", parsed["POWER_SUPPLY_VOLTAGE_NOW"])
        assertEquals(" 16384000 kB", parsed["MemTotal"])
        assertEquals(3, parsed.size)
        assertTrue(readKeyValueFile(File(tempFolder.root, "missing")).isEmpty())
    }

    @Test
    fun readFirstLongAndNumberRespectPriorityOrderAndBounds() {
        val missing = File(tempFolder.root, "missing").absolutePath
        val invalid = tempFolder.newFile("invalid").apply { writeText("not-a-number") }.absolutePath
        val valid = tempFolder.newFile("valid").apply { writeText("  42.75 C \n") }.absolutePath
        val longFile = tempFolder.newFile("long").apply { writeText(" 987654 \n") }.absolutePath

        assertEquals(987654L, readFirstLong(listOf(missing, invalid, longFile)))
        assertNull(readFirstLong(listOf(missing, invalid)))
        assertEquals(42.75, readFirstNumber(listOf(missing, invalid, valid))!!, 0.0001)
        assertEquals(123, 123L.toIntOrNull())
        assertNull((Int.MAX_VALUE.toLong() + 1L).toIntOrNull())
        assertNull((Int.MIN_VALUE.toLong() - 1L).toIntOrNull())
    }
}
