package io.github.leekin2.xhyperisland.data

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLanguagesTest {

    private fun tag(tag: String) = AppLanguages.match(tag)?.tag

    @Test
    fun `regions and old codes find their translation`() {
        assertEquals("tr", tag("tr-TR"))
        assertEquals("pt-BR", tag("pt-PT"))
        assertEquals("es", tag("es-419"))
        assertEquals("id", tag("in"))
        assertEquals("id", tag("id-ID"))
        assertEquals("zh", tag("zh-Hans-CN"))
        assertEquals("de", tag("de_AT"))
    }

    @Test
    fun `languages we do not have find nothing`() {
        listOf("", "-", "ko-KR", "zh-Hant-TW", "zh-HK", "x").forEach { assertNull(it, tag(it)) }
    }

    @Test
    fun `Android's language page offers the same languages`() {
        val xml = File("src/main/res/xml/locales_config.xml").readText()
        val offered = Regex("android:name=\"([^\"]+)\"").findAll(xml).map { it.groupValues[1] }.toList()
        assertEquals(AppLanguages.all.map { it.tag }, offered)
    }

    @Test
    fun `there are thirteen languages with a name each`() {
        assertEquals(13, AppLanguages.all.size)
        assertEquals(13, AppLanguages.all.map { it.name }.distinct().size)
        assertTrue(AppLanguages.all.none { it.name.isBlank() })
    }
}
