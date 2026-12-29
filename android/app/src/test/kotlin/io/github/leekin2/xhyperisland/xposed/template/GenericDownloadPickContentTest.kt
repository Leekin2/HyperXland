package io.github.leekin2.xhyperisland.xposed.template

import io.github.leekin2.xhyperisland.xposed.templates.GenericDownloadIslandNotification
import org.junit.Assert.assertEquals
import org.junit.Test

class GenericDownloadPickContentTest {

    @Test
    fun prefersFilenameFromPrefixedTitleWhenSubtitleHasNoDigits() {
        assertEquals(
            "dosya.apk",
            GenericDownloadIslandNotification.pickContent("İndiriliyor: dosya.apk", "Hızlanıyor..."),
        )
        assertEquals(
            "dosya.apk",
            GenericDownloadIslandNotification.pickContent("dosya.apk indiriliyor", "Hızlanıyor..."),
        )
        assertEquals(
            "rom.zip",
            GenericDownloadIslandNotification.pickContent("Downloading rom.zip", "Accelerating..."),
        )
        assertEquals(
            "dosya.apk",
            GenericDownloadIslandNotification.pickContent("正在下载 dosya.apk", "引擎加速中"),
        )
    }

    @Test
    fun keepsSubtitleWhenItContainsDigitsForMetrics() {
        assertEquals(
            "2.4 MB/s · 12 sn kaldı",
            GenericDownloadIslandNotification.pickContent("İndiriliyor: dosya.apk", "2.4 MB/s · 12 sn kaldı"),
        )
        assertEquals(
            "14 MB / 100 MB",
            GenericDownloadIslandNotification.pickContent("Downloading dosya.apk", "14 MB / 100 MB"),
        )
        assertEquals(
            "%42",
            GenericDownloadIslandNotification.pickContent("İndiriliyor: dosya.apk", "%42"),
        )
        assertEquals(
            "10 seconds left",
            GenericDownloadIslandNotification.pickContent("Downloading movie.mp4", "10 seconds left"),
        )
    }

    @Test
    fun handlesPausedAndCompletedDownloadNotifications() {
        assertEquals(
            "dosya.apk",
            GenericDownloadIslandNotification.pickContent("Duraklatıldı", "dosya.apk"),
        )
        assertEquals(
            "dosya.apk",
            GenericDownloadIslandNotification.pickContent("dosya.apk", "İndirme tamamlandı"),
        )
        assertEquals(
            "dosya.apk",
            GenericDownloadIslandNotification.pickContent("dosya.apk", "Download complete"),
        )
    }
}
