package io.github.leekin2.xhyperisland.xposed.template

import io.github.leekin2.xhyperisland.xposed.renderer.splitLongText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LongTextTest {

    @Test
    fun shortTextStaysOnOneLine() {
        assertNull(splitLongText(""))
        assertNull(splitLongText("See you at eight"))
        assertNull(splitLongText("a".repeat(36)))
    }

    @Test
    fun longTextIsSplitBetweenWords() {
        assertEquals(
            "Can you bring the documents we" to "talked about yesterday?",
            splitLongText("Can you bring the documents we talked about yesterday?"),
        )
    }

    @Test
    fun turkishRussianAndArabicLettersAreNotCountedAsWide() {
        assertNull(splitLongText("ışığı söndürüp çıkıyorum, görüşürüz"))
        assertEquals(
            "Yarın akşam işten çıkınca aşağıdaki" to "şubeye uğrayıp dosyayı alır mısın?",
            splitLongText("Yarın akşam işten çıkınca aşağıdaki şubeye uğrayıp dosyayı alır mısın?"),
        )
        assertNull(splitLongText("Привет, я буду дома через полчаса"))
        assertNull(splitLongText("سأكون في المنزل بعد نصف ساعة"))
    }

    @Test
    fun chineseTextIsStillSplitAfterEighteenCharacters() {
        val text = "今天晚上七点我们在公司门口见面然后一起去吃饭吧"
        assertEquals(text.take(18) to text.drop(18), splitLongText(text))
    }

    @Test
    fun wordLongerThanTheLineIsCutAtTheEdge() {
        val word = "x".repeat(50)
        assertEquals("x".repeat(36) to "x".repeat(14), splitLongText(word))
    }

    @Test
    fun emojiIsNeverCutInHalf() {
        val text = "a".repeat(35) + "\uD83D\uDE00" + "b".repeat(10)
        val (first, rest) = splitLongText(text)!!
        assertEquals(text, first + rest)
        assertEquals(false, first.last().isHighSurrogate())
        assertEquals(false, rest.first().isLowSurrogate())
    }

    @Test
    fun trailingSpacesDoNotMakeAnEmptySecondLine() {
        assertNull(splitLongText("a".repeat(30) + " ".repeat(20)))
    }
}
