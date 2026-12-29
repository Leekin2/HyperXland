package io.github.leekin2.xhyperisland.xposed.message

import io.github.leekin2.xhyperisland.xposed.message.DownloadProgressText.EtaUnit
import io.github.leekin2.xhyperisland.xposed.message.DownloadProgressText.RoundedEta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadProgressTextTest {

    // ── Size ratio parsing (Western, European comma, Arabic/Persian digits, mixed units) ──

    @Test
    fun parsesWesternAndCommaSizeRatios() {
        val en = DownloadProgressText.parseSizeRatio("46.34 MB / 130.53 MB")
        assertNotNull(en)
        assertEquals(46.34 * 1024 * 1024, en!!.currentBytes, 1024.0)
        assertEquals(130.53 * 1024 * 1024, en.totalBytes, 1024.0)
        assertEquals("46.34 MB / 130.53 MB", en.rawText)

        val tr = DownloadProgressText.parseSizeRatio("2,81 MB / 30,00 MB")
        assertNotNull(tr)
        assertEquals(2.81 * 1024 * 1024, tr!!.currentBytes, 1024.0)
        assertEquals(30.0 * 1024 * 1024, tr.totalBytes, 1024.0)
        assertEquals("2,81 MB / 30,00 MB", tr.rawText)
    }

    @Test
    fun parsesMixedUnitsAndLocalizedScripts() {
        val mixed = DownloadProgressText.parseSizeRatio("512 KB / 2.5 GB")
        assertNotNull(mixed)
        assertEquals(512.0 * 1024, mixed!!.currentBytes, 1.0)
        assertEquals(2.5 * 1024 * 1024 * 1024, mixed.totalBytes, 1024.0)

        val arabic = DownloadProgressText.parseSizeRatio("٤٦٫٣٤ م.ب / ١٣٠٫٥٣ م.ب")
        assertNotNull(arabic)
        assertEquals(46.34 * 1024 * 1024, arabic!!.currentBytes, 1024.0)
        assertEquals(130.53 * 1024 * 1024, arabic.totalBytes, 1024.0)

        val persian = DownloadProgressText.parseSizeRatio("۴۶,۳۴ مگابایت / ۱۳۰,۵۳ مگابایت")
        assertNotNull(persian)
        assertEquals(46.34 * 1024 * 1024, persian!!.currentBytes, 1024.0)

        val russian = DownloadProgressText.parseSizeRatio("50 МБ / 200 МБ")
        assertNotNull(russian)
        assertEquals(50.0 / 200.0, russian!!.currentBytes / russian.totalBytes, 0.001)

        val french = DownloadProgressText.parseSizeRatio("120 Mo / 1,2 Go")
        assertNotNull(french)
        assertTrue(french!!.totalBytes > french.currentBytes)
    }

    @Test
    fun rejectsInvalidOrInvertedSizeRatios() {
        assertNull(DownloadProgressText.parseSizeRatio("200 MB / 100 MB"))
        assertNull(DownloadProgressText.parseSizeRatio("0 MB / 0 MB"))
        assertNull(DownloadProgressText.parseSizeRatio("Downloading file.zip"))
    }

    // ── Remaining-time recognition across 13 languages & false-positive resistance ──

    @Test
    fun recognizesRemainingTimeAcross13LanguagesAndClockFormat() {
        val samples = listOf(
            "1 min left",
            "30 minutes left",
            "45 secs remaining",
            "About 2 mins left",
            "Less than a minute left",
            "58 sn. kaldı",
            "12 dk kaldı",
            "2 saat kaldı",
            "1 dakikadan az kaldı",
            "剩余 2 分钟",
            "剩餘 30 秒",
            "还有 1 小时",
            "不到 1 分钟",
            "متبقي ٣ دقائق",
            "متبقي 5 ثوان",
            "متبقي دقيقة واحدة",
            "أقل من دقيقة",
            "残り 2 分",
            "残り30秒",
            "残り1分未満",
            "Faltam 2 min",
            "30 seg restantes",
            "Осталось 2 мин",
            "Осталась 1 минута",
            "Quedan 5 min",
            "2 min restantes",
            "2 मिनट बाकी",
            "30 सेकंड शेष",
            "২ মিনিট বাকি",
            "30 সেকেন্ড বাকি",
            "2 mnt tersisa",
            "30 dtk lagi",
            "Noch 2 Min.",
            "2 Min. verbleibend",
            "2 min restantes",
            "Il reste 2 min",
            "0:45",
            "1:02:30",
        )
        for (sample in samples) {
            assertTrue("Expected ETA recognition for: $sample", DownloadProgressText.isRemainingTime(sample))
        }
    }

    @Test
    fun ignoresAccountNamesEmailsAndFilenamesAsEta() {
        val nonEtas = listOf(
            "user@gmail.com",
            "Personal",
            "Downloads",
            "test_kalan_sure.bin",
            "movie_2min_left.mp4",
            "46.34 MB / 130.53 MB",
            "42%",
            "Downloading",
            "Hızlanıyor...",
            "https://example.com/1min",
            "Paused",
        )
        for (text in nonEtas) {
            assertFalse("Must NOT recognize as ETA: $text", DownloadProgressText.isRemainingTime(text))
        }
    }

    @Test
    fun extractsChromeSubTextAndPlayTextWithoutLeakingAccountName() {
        // Real Chrome notification observed on emulator-5560
        val chrome = DownloadProgressText.extractDownloadMeta(
            title = "test_kalan_sure.bin",
            text = "2,81 MB / 30,00 MB",
            subText = "58 sn. kaldı",
        )
        assertEquals("2,81 MB / 30,00 MB", chrome.progressText)
        assertEquals("58 sn. kaldı", chrome.appEtaText)
        assertNotNull(chrome.sizeRatio)

        // Chrome Beta case where subText is absent (needs our estimator)
        val chromeNoEta = DownloadProgressText.extractDownloadMeta(
            title = "archive.zip",
            text = "46.34 MB / 130.53 MB",
            subText = "account@gmail.com",
        )
        assertEquals("46.34 MB / 130.53 MB", chromeNoEta.progressText)
        assertNull(chromeNoEta.appEtaText)

        // Google Play case: ETA in text, no downloaded amount in text
        val play = DownloadProgressText.extractDownloadMeta(
            title = "My Game",
            text = "30 minutes left",
            subText = "player@gmail.com",
        )
        assertNull(play.progressText)
        assertEquals("30 minutes left", play.appEtaText)

        // Delimited subText carrying both account email and ETA
        val mixedSub = DownloadProgressText.extractDownloadMeta(
            title = "update.apk",
            text = "42%",
            subText = "me@example.com · 3 min left",
        )
        assertEquals("42%", mixedSub.progressText)
        assertEquals("3 min left", mixedSub.appEtaText)

        // Android 16 ProgressStyle shortCriticalText
        val progressStyle = DownloadProgressText.extractDownloadMeta(
            title = "App Update",
            text = "Downloading",
            shortCriticalText = "2 min left",
        )
        assertEquals("2 min left", progressStyle.appEtaText)
    }

    // ── ETA estimator: steady speed, varying speed, pause, rewind, stall, unknown size, LRU ──

    @Test
    fun steadySpeedProducesAccurateEtaAfterWarmup() {
        val tracker = DownloadEtaTracker()
        val total = 100.0 * 1024 * 1024 // 100 MB
        // Rate = 1 MB/s -> at 4 s (4 MB), remaining = 96 s
        assertNull(tracker.recordAndEstimate("k1", 0L, 0.0, total, isSizeMode = true))
        assertNull(tracker.recordAndEstimate("k1", 1_500L, 1.5 * 1024 * 1024, total, isSizeMode = true))
        // 2 advances reached at 3.0 s -> should now emit ~97 s
        val est1 = tracker.recordAndEstimate("k1", 3_000L, 3.0 * 1024 * 1024, total, isSizeMode = true)
        assertNotNull(est1)
        assertTrue("Expected ~97s, got $est1", est1!! in 95L..99L)

        val est2 = tracker.recordAndEstimate("k1", 10_000L, 10.0 * 1024 * 1024, total, isSizeMode = true)
        assertNotNull(est2)
        assertTrue("Expected ~90s, got $est2", est2!! in 88L..92L)
    }

    @Test
    fun varyingSpeedSmoothsAndAdaptsWithoutWildJumps() {
        val tracker = DownloadEtaTracker()
        val total = 100.0
        assertNull(tracker.recordAndEstimate("k", 0L, 0.0, total, isSizeMode = false))
        assertNull(tracker.recordAndEstimate("k", 2_000L, 4.0, total, isSizeMode = false)) // 2/s
        val estAt2PerSec = tracker.recordAndEstimate("k", 4_000L, 8.0, total, isSizeMode = false)!! // ~46 s
        assertTrue("Expected ~46s, got $estAt2PerSec", estAt2PerSec in 44L..48L)

        // Speed suddenly halves to 1/s
        val est1 = tracker.recordAndEstimate("k", 6_000L, 10.0, total, isSizeMode = false)!!
        val est2 = tracker.recordAndEstimate("k", 8_000L, 12.0, total, isSizeMode = false)!!
        val est3 = tracker.recordAndEstimate("k", 10_000L, 14.0, total, isSizeMode = false)!!
        // Smoothed: first step should not jump immediately to 90s, then trend upward toward ~86s
        assertTrue("First step should smooth transition: $est1", est1 in 48L..70L)
        assertTrue("Subsequent steps should adapt upward: $est1 -> $est2 -> $est3", est3 > est2 && est2 > est1)
    }

    @Test
    fun backwardProgressOrTotalChangeResetsSamples() {
        val tracker = DownloadEtaTracker()
        assertNull(tracker.recordAndEstimate("k", 0L, 10.0, 100.0, isSizeMode = false))
        assertNull(tracker.recordAndEstimate("k", 2_000L, 20.0, 100.0, isSizeMode = false))
        assertNotNull(tracker.recordAndEstimate("k", 4_000L, 30.0, 100.0, isSizeMode = false))

        // Retry resets progress backward to 5%
        assertNull(tracker.recordAndEstimate("k", 5_000L, 5.0, 100.0, isSizeMode = false))
        // Needs warmup again before emitting
        assertNull(tracker.recordAndEstimate("k", 6_500L, 10.0, 100.0, isSizeMode = false))
        assertNotNull(tracker.recordAndEstimate("k", 8_500L, 15.0, 100.0, isSizeMode = false))

        // Total size change also resets
        assertNull(tracker.recordAndEstimate("k", 10_000L, 20.0, 200.0, isSizeMode = false))
    }

    @Test
    fun zeroSpeedStallPauseAndUnknownSizeProduceNoEta() {
        val tracker = DownloadEtaTracker()
        assertNull(tracker.recordAndEstimate("k", 0L, 0.0, 0.0, isSizeMode = false))
        assertNull(tracker.recordAndEstimate("k", 0L, 0.0, -1.0, isSizeMode = false))

        assertNull(tracker.recordAndEstimate("k", 0L, 10.0, 100.0, isSizeMode = false))
        assertNull(tracker.recordAndEstimate("k", 2_000L, 20.0, 100.0, isSizeMode = false))
        assertNotNull(tracker.recordAndEstimate("k", 4_000L, 30.0, 100.0, isSizeMode = false))

        // Stalled for >= 10s -> speed treated as 0 -> null
        assertNull(tracker.recordAndEstimate("k", 14_500L, 30.0, 100.0, isSizeMode = false))

        // Pause removes key; resuming requires fresh warmup
        tracker.remove("k")
        assertEquals(0, tracker.size())
        assertNull(tracker.recordAndEstimate("k", 20_000L, 35.0, 100.0, isSizeMode = false))
    }

    @Test
    fun boundedKeyTableEvictsLeastRecentlyUsed() {
        val tracker = DownloadEtaTracker(maxKeys = 16)
        for (i in 1..25) {
            tracker.recordAndEstimate("key_$i", i * 1_000L, 10.0, 100.0, isSizeMode = false)
        }
        assertEquals(16, tracker.size())
        tracker.remove("key_25")
        assertEquals(15, tracker.size())
    }

    // ── Rounding & Card Composition (LTR, RTL, overflow) ──

    @Test
    fun roundsSecondsByFiveMinutesAndHoursCleanly() {
        assertNull(DownloadProgressText.roundEta(0))
        assertNull(DownloadProgressText.roundEta(-5))
        assertEquals(RoundedEta(5, EtaUnit.SECONDS), DownloadProgressText.roundEta(1))
        assertEquals(RoundedEta(5, EtaUnit.SECONDS), DownloadProgressText.roundEta(7))
        assertEquals(RoundedEta(10, EtaUnit.SECONDS), DownloadProgressText.roundEta(8))
        assertEquals(RoundedEta(55, EtaUnit.SECONDS), DownloadProgressText.roundEta(57))
        assertEquals(RoundedEta(1, EtaUnit.MINUTES), DownloadProgressText.roundEta(58))
        assertEquals(RoundedEta(1, EtaUnit.MINUTES), DownloadProgressText.roundEta(89))
        assertEquals(RoundedEta(2, EtaUnit.MINUTES), DownloadProgressText.roundEta(90))
        assertEquals(RoundedEta(1, EtaUnit.HOURS), DownloadProgressText.roundEta(3570))
        assertEquals(RoundedEta(2, EtaUnit.HOURS), DownloadProgressText.roundEta(7200))
        assertNull(DownloadProgressText.roundEta(25 * 3600L))
    }

    @Test
    fun composesCardLineWithProgressFirstRtlIsolationAndOverflowFallback() {
        // Chrome example
        assertEquals(
            "46.34 MB / 130.53 MB · 1 min left",
            DownloadProgressText.composeCardLine("46.34 MB / 130.53 MB", "1 min left", isRtl = false),
        )
        // Google Play example
        assertEquals(
            "42% · 30 minutes left",
            DownloadProgressText.composeCardLine("42%", "30 minutes left", isRtl = false),
        )
        // RTL: progress stays logically first (right side), isolated from ETA
        val rtl = DownloadProgressText.composeCardLine("46.34 MB / 130.53 MB", "متبقي 1 دقيقة", isRtl = true)
        assertNotNull(rtl)
        assertTrue(rtl!!.startsWith("\u200F\u206846.34 MB / 130.53 MB\u2069 · \u2068متبقي 1 دقيقة\u2069"))

        // Overflow: drops ETA first, keeps downloaded progress intact
        val overflow = DownloadProgressText.composeCardLine(
            progressPart = "123.45 MB / 987.65 MB",
            etaPart = "Less than 25 minutes remaining",
            isRtl = false,
            maxVisualWidth = 38,
        )
        assertEquals("123.45 MB / 987.65 MB", overflow)

        // Only progress or only ETA
        assertEquals("42%", DownloadProgressText.composeCardLine("42%", null))
        assertEquals("30 minutes left", DownloadProgressText.composeCardLine(null, "30 minutes left"))
        assertNull(DownloadProgressText.composeCardLine(null, null))
    }

    @Test
    fun detectsExistingProgressMetricToAvoidDuplication() {
        assertTrue(DownloadProgressText.hasProgressMetric("42%"))
        assertTrue(DownloadProgressText.hasProgressMetric("%42"))
        assertTrue(DownloadProgressText.hasProgressMetric("Downloading (42%)"))
        assertTrue(DownloadProgressText.hasProgressMetric("46.34 MB / 130.53 MB"))
        assertFalse(DownloadProgressText.hasProgressMetric("30 minutes left"))
        assertFalse(DownloadProgressText.hasProgressMetric("test_kalan_sure.bin"))
    }

    @Test
    fun wordsOfTheAppStayOnTheCard() {
        assertFalse(DownloadProgressText.isOnlyProgress("Your courier is on the way"))
        assertFalse(DownloadProgressText.isOnlyProgress("Courier · 5 min left"))
        assertTrue(DownloadProgressText.isOnlyProgress("42% · 30 minutes left"))
        assertTrue(DownloadProgressText.isOnlyProgress("2,81 MB / 30,00 MB"))
        assertTrue(DownloadProgressText.isOnlyProgress(""))
        assertEquals("42% · 3 min left", DownloadProgressText.cardLine("", "42%", "3 min left"))
        assertEquals("movie.mkv · 42% · 3 min left", DownloadProgressText.cardLine("movie.mkv", "42%", "3 min left"))
        assertEquals("movie.mkv 42% · 3 min left", DownloadProgressText.cardLine("movie.mkv 42%", "42%", "3 min left"))
        val long = "a very long file name that fills the card.mkv"
        assertEquals(long, DownloadProgressText.cardLine(long, "42%", "3 min left"))
    }

    @Test
    fun adversarialInputsDoNotBacktrackOrHang() {
        val ca80 = ("ca ".repeat(25) + "5m x").take(80)
        val yue38 = "约".repeat(38)
        val yue38Spaced = ("约 ".repeat(38) + "x").take(80)
        val digits4000 = "1".repeat(4000) + "x"

        val startNs = System.nanoTime()
        assertFalse(DownloadProgressText.isRemainingTime(ca80))
        assertFalse(DownloadProgressText.isRemainingTime(yue38))
        assertFalse(DownloadProgressText.isRemainingTime(yue38Spaced))
        assertNull(DownloadProgressText.extractRemainingTime(ca80))
        assertNull(DownloadProgressText.parseSizeRatio(digits4000))
        assertFalse(DownloadProgressText.hasProgressMetric(digits4000))
        assertFalse(DownloadProgressText.isOnlyProgress(digits4000))
        assertFalse(ProgressWords.isStatusNoise(digits4000))
        assertNull(CodeFinder.find("code", digits4000))
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
        assertTrue("Regex checks took ${elapsedMs}ms (expected < 200ms)", elapsedMs < 200L)
    }

    @Test
    fun specialEtaPhrasesRequireShortTextAtStartOrEnd() {
        assertTrue(DownloadProgressText.isRemainingTime("az kaldı"))
        assertTrue(DownloadProgressText.isRemainingTime("1 dakikadan az kaldı"))
        assertTrue(DownloadProgressText.isRemainingTime("Less than a minute left"))
        // Long app sentence (> 40 chars) or mid-sentence phrase must NOT be treated as pure ETA.
        val longSentence = "İndirme bitmesine az kaldı, paket doğrulanıyor"
        assertFalse(DownloadProgressText.isRemainingTime(longSentence))
        assertFalse(DownloadProgressText.isOnlyProgress(longSentence))
        assertFalse(DownloadProgressText.isRemainingTime("Paket az kaldı doğrulanıyor"))
        // App sentence stays intact on cardLine instead of disappearing.
        assertEquals(longSentence, DownloadProgressText.cardLine(longSentence, "42%", null))
    }

    @Test
    fun knownTransferGateBlocksEtaOnUnknownProgressBars() {
        assertFalse(
            DownloadProgressText.isKnownTransfer(
                hasSizeRatio = false,
                isDownloadPackage = false,
                states = emptyList(),
            ),
        )
        assertTrue(
            DownloadProgressText.isKnownTransfer(
                hasSizeRatio = true,
                isDownloadPackage = false,
                states = emptyList(),
            ),
        )
        assertTrue(
            DownloadProgressText.isKnownTransfer(
                hasSizeRatio = false,
                isDownloadPackage = true,
                states = emptyList(),
            ),
        )
        assertTrue(
            DownloadProgressText.isKnownTransfer(
                hasSizeRatio = false,
                isDownloadPackage = false,
                states = listOf(ProgressState.DOWNLOADING),
            ),
        )
        assertTrue(
            DownloadProgressText.isKnownTransfer(
                hasSizeRatio = false,
                isDownloadPackage = false,
                states = listOf(ProgressState.UPLOADING),
            ),
        )
    }

    @Test
    fun titlePercentIsNotDuplicatedInBodyAndArabicBidiPercentAndThousandsCommaWork() {
        // Title already contains percentage -> body progressText must stay null so it is not duplicated.
        val titlePct = DownloadProgressText.extractDownloadMeta(
            title = "app.apk (42%)",
            text = "İndiriliyor...",
        )
        assertNull(titlePct.progressText)
        assertTrue(DownloadProgressText.hasPercent("app.apk (42%)"))

        // If body also repeats bare percentage while title already has it, omit duplicate body percentage.
        val bothPct = DownloadProgressText.extractDownloadMeta(
            title = "app.apk (42%)",
            text = "42%",
        )
        assertNull(bothPct.progressText)

        // Body size ratio is still preserved even when title has a percentage.
        val titlePctWithSize = DownloadProgressText.extractDownloadMeta(
            title = "app.apk (42%)",
            text = "46.34 MB / 130.53 MB",
        )
        assertEquals("46.34 MB / 130.53 MB", titlePctWithSize.progressText)

        // Arabic percentage with RLM keeps its original form and is recognized as progress-only.
        val arabicRtlPercent = "٤٥\u200F٪"
        assertEquals(arabicRtlPercent, DownloadProgressText.extractPercentToken(arabicRtlPercent))
        assertTrue(DownloadProgressText.isOnlyProgress(arabicRtlPercent))
        val arabicMeta = DownloadProgressText.extractDownloadMeta(
            title = "ملف.zip",
            text = arabicRtlPercent,
        )
        assertEquals(arabicRtlPercent, arabicMeta.progressText)

        // Thousands comma when total < current under decimal interpretation ("950 KB / 1,200 KB").
        val thousands = DownloadProgressText.parseSizeRatio("950 KB / 1,200 KB")
        assertNotNull(thousands)
        assertEquals(950.0 * 1024.0, thousands!!.currentBytes, 1.0)
        assertEquals(1200.0 * 1024.0, thousands.totalBytes, 1.0)
        assertEquals("950 KB / 1,200 KB", thousands.rawText)
        // European decimal comma still parses normally.
        val decimalComma = DownloadProgressText.parseSizeRatio("2,81 MB / 30,00 MB")
        assertNotNull(decimalComma)
        assertEquals(2.81 * 1024 * 1024, decimalComma!!.currentBytes, 1024.0)
        // Truly inverted ratio still rejected.
        assertNull(DownloadProgressText.parseSizeRatio("200 KB / 1,5 KB"))
    }
}
