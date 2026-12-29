package io.github.leekin2.xhyperisland.xposed.message

import kotlin.math.abs

/**
 * Extracts download progress (bytes/percent) and app-provided remaining time across 13 languages,
 * estimates remaining time when an app omits it, and formats a single card line (`downloaded · eta`)
 * that respects RTL ordering and never overflows awkwardly.
 *
 * Kept Android-free so every rule can be unit tested directly on the JVM.
 */
object DownloadProgressText {

    enum class EtaUnit {
        SECONDS,
        MINUTES,
        HOURS,
    }

    data class RoundedEta(
        val value: Int,
        val unit: EtaUnit,
    )

    data class SizeRatio(
        val currentBytes: Double,
        val totalBytes: Double,
        val rawText: String,
    )

    data class DownloadMeta(
        val progressText: String? = null,
        val sizeRatio: SizeRatio? = null,
        val appEtaText: String? = null,
    )

    private const val RTL_MARK = '\u200F'
    private const val FIRST_STRONG_ISOLATE = '\u2068'
    private const val POP_DIRECTIONAL_ISOLATE = '\u2069'
    private const val SEPARATOR = " · "
    internal const val MAX_CARD_LINE_WIDTH = 40
    private const val MAX_ETA_FIELD_LENGTH = 80
    private const val MAX_SPECIAL_ETA_LENGTH = 40
    private const val MAX_FIELD_SCAN_LENGTH = 300
    private const val MAX_TRACKED_HOURS = 24

    private val SEGMENT_SPLIT_REGEX = Regex("""(?:\s*+[·•|]\s*+|\s++[–—-]\s++)""")

    private const val SIZE_UNIT_GROUP =
        """(?:[kmgt]i?b|bytes?|bayt|b|ko|mo|go|to|o|[кмгт]?б|байт|[كمغجت]\.?+\s?+ب|(?:كيلو|ميغا|ميجا|غيغا|جيجا|کیلو|مگا|گیگا)?+\s?+(?:بايت|بایت)|キロバイト|メガバイト|ギガバイト|バイト|千字节|兆字节|吉字节|字节|केबी|एमबी|जीबी|बाइट|কেবি|এমবি|জিবি|বাইট)"""

    private const val NUMBER_TOKEN =
        """(?<![\d\p{Nd}])[\d\p{Nd}]{1,12}+(?:[.,\u066B\u066C][\d\p{Nd}]{1,12}+){0,4}+"""

    private val SIZE_RATIO_PATTERN = Regex(
        """($NUMBER_TOKEN)\s*+($SIZE_UNIT_GROUP)\s*+/\s*+($NUMBER_TOKEN)\s*+($SIZE_UNIT_GROUP)""",
        RegexOption.IGNORE_CASE,
    )

    private val PERCENT_PATTERN = Regex(
        """(?<![\p{L}\p{N}])(?:%\s*+\d{1,3}|\d{1,3}\s*+%)(?![\p{L}\p{N}])""",
    )

    private val ORIG_PERCENT_PATTERN = Regex(
        """(?<![\p{L}\p{N}])(?:[%\u066A\uFF05][\s\u200E\u200F\u061C]*+[\d\p{Nd}]{1,3}|[\d\p{Nd}]{1,3}[\s\u200E\u200F\u061C]*+[%\u066A\uFF05])(?![\p{L}\p{N}])""",
    )

    /** Pure clock countdown like `0:45`, `12:30`, `1:02:30` (never a file/URL/clock with AM/PM). */
    private val CLOCK_ETA_PATTERN = Regex(
        """^(?:\d{1,2}:[0-5]\d(?::[0-5]\d)?+)$""",
    )

    // Folded (lowercase, plain ASCII digits, stripped bidi/harakat) remaining-time patterns for 13+ languages.
    private val TIME_UNIT_FOLDED =
        """(?:hours|hour|hrs|hr|h|minutes|minute|mins|min|m|seconds|second|secs|sec|s|""" +
            """saat|sa|dakika|dak|dk|saniye|sn|""" +
            """часов|часа|час|ч|минуты|минута|минут|мин|секунды|секунда|секунд|сек|""" +
            """時間|時|分間|分|秒間|秒|小时|小時|分钟|分鐘|""" +
            """ساعتان|ساعتين|ساعات|ساعة|ساعه|س|دقيقتان|دقيقتين|دقائق|دقيقة|دقيقه|د|ثانيتان|ثانيتين|ثواني|ثانية|ثانيه|ثوان|ث|""" +
            """stunden|stunde|std|sekunden|sekunde|sek|""" +
            """heures|heure|secondes|seconde|""" +
            """horas|hora|minutos|minuto|segundos|segundo|seg|""" +
            """jam|j|menit|mnt|detik|dtk|""" +
            """घंटों|घंटा|घंटे|घं|मिनट|मि|सेकेंड|सेकंड|से|""" +
            """ঘণ্টা|ঘন্টা|মিনিট|সেকেন্ড|""" +
            """ore|ora|minuti|secondi)\.?+(?=\s|$|[^\p{L}])"""

    private val DURATION_CHUNK_FOLDED =
        """\d{1,12}+\s*+$TIME_UNIT_FOLDED(?:\s*+(?:,|ve|and|und|et|y|e|و)?+\s*+\d{1,12}+\s*+$TIME_UNIT_FOLDED)?+"""

    private val REMAINING_WORD_AFTER_FOLDED =
        """(?:left|remaining|to go|""" +
            """kaldi|kaldı|""" +
            """осталось|осталась|остался|остается|остаётся|""" +
            """متبقية|متبقيه|متبقي|متبق|باقية|باقيه|باقي|""" +
            """残り|""" +
            """restantes|restante|""" +
            """verbleibend|ubrig|übrig|""" +
            """restants|restant|""" +
            """rimasto|rimasta|rimasti|rimaste|rimanenti|rimanente|""" +
            """tersisa|lagi|""" +
            """बाकी|शेष|""" +
            """বাকি|বাকী|অবশিষ্ট|""" +
            """剩余|剩餘|还有|還有)"""

    private val REMAINING_WORD_BEFORE_FOLDED =
        """(?:remaining|about|approx\.?+|estimated|eta|""" +
            """kalan(?:\s++(?:sure|süre))?+|yaklasik|yaklaşık|""" +
            """осталось|осталась|остался|остается|остаётся|примерно|около|""" +
            """الوقت\s++المتبقي|متبقية|متبقيه|متبقي|يتبقى|باقي|""" +
            """残り|あと|約|""" +
            """faltam|falta|restam|resta|quedan|queda|""" +
            """noch|etwa|ca\.?+|""" +
            """il\s++reste|environ|""" +
            """tersisa|sisa|sekitar|""" +
            """शेष|लगभग|""" +
            """বাকি|প্রায়|প্রায়|""" +
            """预计剩余|預計剩餘|剩余时间|剩餘時間|大约|大約|剩余|剩餘|还有|還有|约|約)"""

    private val ETA_DURATION_AFTER_WORD = Regex(
        """^(?:$REMAINING_WORD_BEFORE_FOLDED(?:\s*+[:：]\s*+|\s*+)){1,2}+$DURATION_CHUNK_FOLDED(?:\s++$REMAINING_WORD_AFTER_FOLDED)?+$""",
    )

    private val ETA_DURATION_BEFORE_WORD = Regex(
        """^(?:(?:about|approx\.?+|yaklasik|yaklaşık|около|примерно|environ|etwa|ca\.?+|約|大约|约|sekitar|लगभग|প্রায়|প্রায়)\s++)?+$DURATION_CHUNK_FOLDED\s*+$REMAINING_WORD_AFTER_FOLDED$""",
    )

    private val ETA_WORD_WITH_CLOCK = Regex(
        """^(?:(?:$REMAINING_WORD_BEFORE_FOLDED(?:\s*+[:：]\s*+|\s*+)){1,2}+\d{1,2}:[0-5]\d(?::[0-5]\d)?+|\d{1,2}:[0-5]\d(?::[0-5]\d)?+\s*+$REMAINING_WORD_AFTER_FOLDED)$""",
    )

    /** Phrases like "Less than a minute left", "1 dakikadan az kaldı", "متبقي دقيقة واحدة", "残り1分未満". */
    private val ETA_SPECIAL_PHRASES_FOLDED = listOf(
        // English
        "less than a minute", "less than 1 minute", "less than a second", "a few seconds left",
        "a minute left", "an hour left", "one minute left", "one hour left",
        // Turkish
        "1 dakikadan az", "bir dakikadan az", "birkaç saniye kaldı", "birkac saniye kaldi",
        "az kaldı", "az kaldi",
        // Chinese
        "不到1分钟", "不到 1 分钟", "不足1分钟", "不到1分鐘", "不到 1 分鐘", "剩不到1分钟", "剩不到1分鐘",
        "剩余不到1分钟", "剩餘不到1分鐘",
        // Arabic (worded singular/dual without digits)
        "متبقي ثانية", "متبقي ثانيه", "متبقي ثانيتان", "متبقي ثانيتين",
        "متبقي دقيقة", "متبقي دقيقه", "متبقي دقيقتان", "متبقي دقيقتين",
        "متبقي ساعة", "متبقي ساعه", "متبقي ساعتان", "متبقي ساعتين",
        "أقل من دقيقة", "اقل من دقيقة", "اقل من دقيقه", "بضع ثوان",
        // Japanese
        "残り1分未満", "残り 1 分未満", "あと1分未満", "残り数秒", "あと数秒",
        // Russian
        "менее 1 мин", "менее минуты", "меньше минуты", "несколько секунд",
        // Portuguese / Spanish
        "menos de 1 min", "menos de um minuto", "menos de un minuto", "alguns segundos", "unos segundos",
        // German
        "weniger als 1 min", "weniger als eine minute", "wenige sekunden",
        // French
        "moins d'une minute", "moins de 1 min", "quelques secondes",
        // Indonesian
        "kurang dari 1 menit", "kurang dari semenit", "beberapa detik",
        // Hindi
        "1 मिनट से कम", "कुछ सेकंड",
        // Bengali
        "1 মিনিটের কম", "কয়েক সেকেন্ড", "কয়েক সেকেন্ড",
    ).map { ProgressWords.fold(it) }

    /** Non-ETA clues (emails, URLs, file extensions) that must never be accepted as ETA text. */
    private val NON_ETA_CLUE = Regex("""@|https?://|www\.|\.[a-z0-9]{2,5}$""", RegexOption.IGNORE_CASE)

    /**
     * Parses a size ratio such as `46.34 MB / 130.53 MB`, `2,81 MB / 30,00 MB`,
     * `512 KB / 2.5 GB`, or Arabic-digit `٤٦٫٣٤ م.ب / ١٣٠٫٥٣ م.ب`.
     */
    fun parseSizeRatio(text: String?): SizeRatio? {
        if (text.isNullOrBlank()) return null
        val bounded = text.take(MAX_FIELD_SCAN_LENGTH)
        val match = SIZE_RATIO_PATTERN.find(bounded) ?: return null
        val currentRaw = match.groupValues[1]
        val currentMult = unitMultiplier(match.groupValues[2]) ?: return null
        val totalRaw = match.groupValues[3]
        val totalMult = unitMultiplier(match.groupValues[4]) ?: return null
        var currentVal = parseLocalizedNumber(currentRaw) ?: return null
        var totalVal = parseLocalizedNumber(totalRaw) ?: return null
        var currentBytes = currentVal * currentMult
        var totalBytes = totalVal * totalMult
        if (currentBytes.isFinite() && totalBytes.isFinite() && currentBytes > totalBytes * 1.001) {
            // Re-try single 3-digit comma groups (e.g. "950 KB / 1,200 KB") as thousands separators.
            val retryTotal = parseLocalizedNumber(totalRaw, singleCommaAsThousands = true)
            val retryCurrent = parseLocalizedNumber(currentRaw, singleCommaAsThousands = true)
            if (retryTotal != null && retryCurrent != null) {
                val retryTotalBytes = retryTotal * totalMult
                val retryCurrentBytes = retryCurrent * currentMult
                if (retryCurrentBytes <= retryTotalBytes * 1.001) {
                    currentVal = retryCurrent
                    totalVal = retryTotal
                    currentBytes = retryCurrentBytes
                    totalBytes = retryTotalBytes
                }
            }
        }
        if (!currentBytes.isFinite() || !totalBytes.isFinite() || totalBytes <= 0.0) return null
        if (currentBytes < 0.0 || currentBytes > totalBytes * 1.001) return null
        return SizeRatio(
            currentBytes = currentBytes.coerceAtMost(totalBytes),
            totalBytes = totalBytes,
            rawText = match.value.trim(),
        )
    }

    /**
     * Returns true when [text] is strictly a remaining-time expression (in any of the 13 languages
     * or a clean `mm:ss`/`h:mm:ss` countdown) and not an account name, email, or filename.
     */
    fun isRemainingTime(text: String?): Boolean {
        val trimmed = text?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.length > MAX_ETA_FIELD_LENGTH) return false
        if (NON_ETA_CLUE.containsMatchIn(trimmed)) return false
        val folded = ProgressWords.fold(trimmed).trim('(', ')', '[', ']', ' ')
        if (folded.isEmpty()) return false
        if (CLOCK_ETA_PATTERN.matches(folded)) return true
        if (ETA_DURATION_BEFORE_WORD.matches(folded)) return true
        if (ETA_DURATION_AFTER_WORD.matches(folded)) return true
        if (ETA_WORD_WITH_CLOCK.matches(folded)) return true
        if (matchesSpecialEtaPhrase(folded)) return true
        return false
    }

    private fun matchesSpecialEtaPhrase(folded: String): Boolean {
        if (folded.length > MAX_SPECIAL_ETA_LENGTH) return false
        return ETA_SPECIAL_PHRASES_FOLDED.any { phrase -> isPhraseAtEdge(folded, phrase) }
    }

    private fun isPhraseAtEdge(folded: String, phrase: String): Boolean {
        if (folded == phrase) return true
        val cjk = phrase.any { isWideCodePoint(it.code) }
        if (folded.startsWith(phrase)) {
            val next = folded.getOrNull(phrase.length) ?: return true
            if (cjk || !Character.isLetterOrDigit(next)) return true
        }
        if (folded.endsWith(phrase)) {
            val prevIdx = folded.length - phrase.length - 1
            if (prevIdx < 0) return true
            if (cjk || !Character.isLetterOrDigit(folded[prevIdx])) return true
        }
        return false
    }

    /**
     * Extracts remaining-time text from a notification field that may hold a single value
     * (`"58 sn. kaldı"`) or delimited segments (`"46.34 MB / 130.53 MB · 1 min left"` or
     * `"user@example.com · 1 min left"`).
     */
    fun extractRemainingTime(text: String?): String? {
        val trimmed = text?.trim().orEmpty().take(MAX_FIELD_SCAN_LENGTH)
        if (trimmed.isEmpty()) return null
        if (isRemainingTime(trimmed)) return trimmed
        val parts = SEGMENT_SPLIT_REGEX.split(trimmed)
        if (parts.size <= 1) return null
        return parts.firstOrNull { part -> isRemainingTime(part) }?.trim()
    }

    /**
     * Reads progress (`46.34 MB / 130.53 MB` or `42%`) and app-supplied remaining time from all
     * candidate notification fields without ever picking up unrelated strings like account names.
     */
    fun extractDownloadMeta(
        title: String? = null,
        text: String? = null,
        subText: String? = null,
        infoText: String? = null,
        summaryText: String? = null,
        bigText: String? = null,
        shortCriticalText: String? = null,
    ): DownloadMeta {
        val bodyFields = listOfNotNull(
            text,
            bigText,
            subText,
            infoText,
            summaryText,
            shortCriticalText,
        ).map { it.trim().take(MAX_FIELD_SCAN_LENGTH) }.filter { it.isNotEmpty() }

        var sizeRatio: SizeRatio? = null
        var bodyPercentText: String? = null
        var appEta: String? = null

        for (field in bodyFields) {
            if (sizeRatio == null) {
                parseSizeRatio(field)?.let { sizeRatio = it }
            }
            if (bodyPercentText == null) {
                extractPercentToken(field)?.let { bodyPercentText = it }
            }
            if (appEta == null) {
                extractRemainingTime(field)?.let { appEta = it }
            }
        }

        // Title is only used as a size-ratio fallback for ETA calculation; a percentage already shown
        // in the title must never be duplicated as a body progress metric.
        var bodyProgressText = sizeRatio?.rawText ?: bodyPercentText
        if (sizeRatio == null && !title.isNullOrBlank()) {
            parseSizeRatio(title)?.let { sizeRatio = it }
        }
        if (bodyProgressText != null && sizeRatio == null && hasPercent(title)) {
            bodyProgressText = null
        }

        return DownloadMeta(
            progressText = bodyProgressText,
            sizeRatio = sizeRatio,
            appEtaText = appEta,
        )
    }

    /**
     * Returns true when a progress notification is known to be an active download/upload so our
     * ETA estimator is allowed to produce a remaining-time estimate.
     */
    fun isKnownTransfer(
        hasSizeRatio: Boolean,
        isDownloadPackage: Boolean,
        states: Collection<ProgressState>,
    ): Boolean = hasSizeRatio ||
        isDownloadPackage ||
        ProgressState.DOWNLOADING in states ||
        ProgressState.UPLOADING in states

    /** Returns true when [text] already contains a percentage token (in any supported script). */
    fun hasPercent(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        return extractPercentToken(text) != null
    }

    /**
     * Rounds a raw remaining-seconds estimate so the card does not jump on every update:
     * - < 60 s: rounded to nearest 5 s (minimum 5 s; 58..59 s promotes to 1 min)
     * - 60..3599 s: rounded to nearest minute (60 min promotes to 1 hr)
     * - >= 3600 s: rounded to nearest hour (up to 24 h; > 24 h returns null)
     */
    fun roundEta(rawSeconds: Long): RoundedEta? {
        if (rawSeconds <= 0L) return null
        if (rawSeconds < 60L) {
            val rounded = (((rawSeconds + 2L) / 5L) * 5L).toInt().coerceAtLeast(5)
            return if (rounded >= 60) {
                RoundedEta(1, EtaUnit.MINUTES)
            } else {
                RoundedEta(rounded, EtaUnit.SECONDS)
            }
        }
        val minutes = ((rawSeconds + 30L) / 60L).toInt().coerceAtLeast(1)
        if (minutes < 60) {
            return RoundedEta(minutes, EtaUnit.MINUTES)
        }
        val hours = ((rawSeconds + 1800L) / 3600L).toInt().coerceAtLeast(1)
        if (hours > MAX_TRACKED_HOURS) return null
        return RoundedEta(hours, EtaUnit.HOURS)
    }

    /**
     * Combines downloaded amount (`progressPart`) and remaining time (`etaPart`) into a single
     * clean card line.
     *
     * - When both fit, returns `progress · eta` (with Unicode isolates in RTL so `progress` stays
     *   first on the right and `eta` follows on the left without scrambling mixed-script digits).
     * - When the combined line would overflow [maxVisualWidth], drops the ETA first so the
     *   downloaded progress/percentage stays intact rather than clipping mid-word.
     */
    fun composeCardLine(
        progressPart: String?,
        etaPart: String?,
        isRtl: Boolean = false,
        maxVisualWidth: Int = MAX_CARD_LINE_WIDTH,
    ): String? {
        val progress = progressPart?.trim()?.takeIf { it.isNotEmpty() }
        val eta = etaPart?.trim()?.takeIf { it.isNotEmpty() }
        if (progress == null && eta == null) return null
        if (progress == null) return eta
        if (eta == null) return progress

        val combinedWidth = visualWidth(progress) + visualWidth(SEPARATOR) + visualWidth(eta)
        if (combinedWidth > maxVisualWidth) {
            return progress
        }
        return if (isRtl) {
            "$RTL_MARK$FIRST_STRONG_ISOLATE$progress$POP_DIRECTIONAL_ISOLATE$SEPARATOR" +
                "$FIRST_STRONG_ISOLATE$eta$POP_DIRECTIONAL_ISOLATE"
        } else {
            "$progress$SEPARATOR$eta"
        }
    }

    /** True when [text] has no words of its own: empty, or nothing but size, percentage and remaining time. */
    fun isOnlyProgress(text: String?): Boolean {
        val trimmed = text?.trim().orEmpty()
        if (trimmed.isEmpty()) return true
        if (trimmed.length > MAX_FIELD_SCAN_LENGTH) return false
        if (isRemainingTime(trimmed)) return true
        return SEGMENT_SPLIT_REGEX.split(trimmed).filter { it.isNotBlank() }.all { part ->
            val piece = part.trim()
            isRemainingTime(piece) || parseSizeRatio(piece)?.rawText == piece || extractPercentToken(piece) == piece
        }
    }

    /**
     * The card line of a transfer. Words the app wrote itself (a file name, "Downloading…") stay;
     * only what they do not say yet is added, and only as far as it fits.
     */
    fun cardLine(
        ownText: String?,
        progressPart: String?,
        etaPart: String?,
        isRtl: Boolean = false,
    ): String? {
        if (isOnlyProgress(ownText)) return composeCardLine(progressPart, etaPart, isRtl)
        val own = ownText?.trim().orEmpty()
        val progress = progressPart?.takeUnless { hasProgressMetric(own) }
        val eta = etaPart?.takeUnless { extractRemainingTime(own) != null }
        val withProgress = composeCardLine(own, progress, isRtl) ?: return null
        if (progress != null && withProgress == own) return own
        return composeCardLine(withProgress, eta, isRtl)
    }

    /** Returns true when [text] already contains a percentage or byte ratio so we never duplicate it. */
    fun hasProgressMetric(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        return parseSizeRatio(text) != null || extractPercentToken(text) != null
    }

    internal fun visualWidth(text: String): Int {
        var width = 0
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            i += Character.charCount(cp)
            val type = Character.getType(cp).toByte()
            if (type == Character.NON_SPACING_MARK ||
                type == Character.ENCLOSING_MARK ||
                type == Character.FORMAT
            ) {
                continue
            }
            width += if (isWideCodePoint(cp)) 2 else 1
        }
        return width
    }

    internal fun extractPercentToken(text: String): String? {
        val bounded = text.take(MAX_FIELD_SCAN_LENGTH)
        val folded = ProgressWords.fold(bounded)
        val direct = PERCENT_PATTERN.find(folded)
        if (direct != null) {
            val orig = ORIG_PERCENT_PATTERN.find(bounded)?.value?.trim()
            val num = direct.value.filter { it in '0'..'9' }.toIntOrNull()
            if (num != null && num in 0..100) {
                return orig ?: direct.value.trim()
            }
        }
        // Also check delimited segments such as "42% · 30 min left".
        for (part in SEGMENT_SPLIT_REGEX.split(bounded)) {
            val trimmed = part.trim()
            val foldedPart = ProgressWords.fold(trimmed)
            if (PERCENT_PATTERN.matches(foldedPart)) {
                val num = foldedPart.filter { it in '0'..'9' }.toIntOrNull()
                if (num != null && num in 0..100) return trimmed
            }
        }
        return null
    }

    private fun parseLocalizedNumber(raw: String, singleCommaAsThousands: Boolean = false): Double? {
        val ascii = StringBuilder(raw.length)
        for (ch in raw) {
            when {
                ch == '\u066B' -> ascii.append('.') // Arabic decimal separator
                ch == '\u066C' -> ascii.append(',') // Arabic thousands separator
                Character.isDigit(ch) -> ascii.append('0' + Character.digit(ch, 10))
                ch == '.' || ch == ',' -> ascii.append(ch)
            }
        }
        val s = ascii.toString()
        if (s.isEmpty()) return null
        val dotCount = s.count { it == '.' }
        val commaCount = s.count { it == ',' }
        val normalized = when {
            dotCount > 0 && commaCount > 0 -> {
                // Whichever appears last is the decimal separator (e.g. "1,234.56" vs "1.234,56").
                if (s.lastIndexOf(',') > s.lastIndexOf('.')) {
                    s.replace(".", "").replace(',', '.')
                } else {
                    s.replace(",", "")
                }
            }
            commaCount == 1 && dotCount == 0 -> {
                val commaIdx = s.indexOf(',')
                val trailingDigits = s.length - commaIdx - 1
                if (singleCommaAsThousands && commaIdx > 0 && trailingDigits == 3) {
                    s.replace(",", "")
                } else {
                    // Download sizes normally use 1-2 decimal places ("2,81 MB"), so comma -> '.'.
                    s.replace(',', '.')
                }
            }
            commaCount > 1 && dotCount == 0 -> s.replace(",", "")
            dotCount > 1 && commaCount == 0 -> s.replace(".", "")
            else -> s
        }
        return normalized.toDoubleOrNull()
    }

    private fun unitMultiplier(rawUnit: String): Double? {
        val u = ProgressWords.fold(rawUnit).replace(".", "").replace(" ", "")
        return when (u) {
            "b", "byte", "bytes", "bayt", "o", "б", "байт", "بايت", "بایت", "バイト", "字节", "बाइट", "বাইট" ->
                1.0
            "kb", "kib", "ko", "кб", "كب", "كيلوبايت", "کیلوبایت", "キロバイト", "千字节", "केबी", "কেবি" ->
                1024.0
            "mb", "mib", "mo", "мб", "مب", "ميغابايت", "ميجابايت", "مگابایت", "メガバイト", "兆字节", "एमबी", "এমবি" ->
                1024.0 * 1024.0
            "gb", "gib", "go", "гб", "جب", "غب", "غيغابايت", "جيجابايت", "گیگابایت", "ギガバイト", "吉字节", "जीबी", "জিবি" ->
                1024.0 * 1024.0 * 1024.0
            "tb", "tib", "to", "тб", "تب" ->
                1024.0 * 1024.0 * 1024.0 * 1024.0
            else -> null
        }
    }

    private fun isWideCodePoint(codePoint: Int): Boolean =
        codePoint in 0x1100..0x115F ||
            codePoint in 0x2E80..0xA4CF ||
            codePoint in 0xAC00..0xD7A3 ||
            codePoint in 0xF900..0xFAFF ||
            codePoint in 0xFE30..0xFE6F ||
            codePoint in 0xFF00..0xFF60 ||
            codePoint in 0xFFE0..0xFFE6 ||
            codePoint in 0x1F000..0x1FAFF ||
            codePoint in 0x20000..0x3FFFD
}

/**
 * Bounded per-notification ETA estimator using monotonic (`elapsedRealtime`) timestamps and
 * EWMA-smoothed transfer rates.
 *
 * - Stores at most [maxKeys] active notification keys (LRU eviction).
 * - Requires at least [minAdvances] progress advances (3 samples total) and [minElapsedMs] ms
 *   before emitting an estimate.
 * - Resets samples immediately if progress moves backwards, total size changes, or mode switches.
 * - Returns null when speed is 0, stalled, complete, or total size is unknown.
 */
class DownloadEtaTracker(
    private val maxKeys: Int = DEFAULT_MAX_KEYS,
    private val minAdvances: Int = DEFAULT_MIN_ADVANCES,
    private val minElapsedMs: Long = DEFAULT_MIN_ELAPSED_MS,
    private val stallMs: Long = DEFAULT_STALL_MS,
) {

    private data class TrackState(
        var firstMs: Long,
        var lastMs: Long,
        var lastAdvanceMs: Long,
        var lastCurrent: Double,
        var total: Double,
        var isSizeMode: Boolean,
        var advanceCount: Int = 0,
        var smoothedRate: Double = 0.0,
    )

    private val states = object : LinkedHashMap<String, TrackState>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, TrackState>?): Boolean =
            size > maxKeys
    }

    /**
     * Records a progress observation for [key] at monotonic time [nowMs] and returns the estimated
     * remaining seconds, or `null` when an estimate should not yet be shown.
     */
    @Synchronized
    fun recordAndEstimate(
        key: String,
        nowMs: Long,
        current: Double,
        total: Double,
        isSizeMode: Boolean,
    ): Long? {
        if (!current.isFinite() || !total.isFinite() || total <= 0.0 || current < 0.0) {
            states.remove(key)
            return null
        }
        if (current >= total) {
            states.remove(key)
            return null
        }

        val existing = states[key]
        val totalChanged = existing != null &&
            abs(total - existing.total) > existing.total * TOTAL_CHANGE_TOLERANCE
        val resetNeeded = existing == null ||
            existing.isSizeMode != isSizeMode ||
            totalChanged ||
            current < existing.lastCurrent ||
            nowMs < existing.lastMs

        if (resetNeeded) {
            states[key] = TrackState(
                firstMs = nowMs,
                lastMs = nowMs,
                lastAdvanceMs = nowMs,
                lastCurrent = current,
                total = total,
                isSizeMode = isSizeMode,
            )
            return null
        }

        val state = existing!!
        if (current > state.lastCurrent) {
            val dtMs = nowMs - state.lastAdvanceMs
            if (dtMs >= MIN_STEP_MS) {
                val instantRate = (current - state.lastCurrent) / (dtMs / 1000.0)
                if (instantRate.isFinite() && instantRate > 0.0) {
                    state.smoothedRate = if (state.smoothedRate <= 0.0) {
                        instantRate
                    } else {
                        EWMA_ALPHA * instantRate + (1.0 - EWMA_ALPHA) * state.smoothedRate
                    }
                    state.advanceCount++
                    state.lastAdvanceMs = nowMs
                    state.lastCurrent = current
                }
            }
            state.lastMs = nowMs
        } else {
            state.lastMs = nowMs
            if (nowMs - state.lastAdvanceMs >= stallMs) {
                state.smoothedRate = 0.0
                return null
            }
        }

        val elapsedMs = nowMs - state.firstMs
        if (state.advanceCount < minAdvances || elapsedMs < minElapsedMs) {
            return null
        }
        val rate = state.smoothedRate
        if (!rate.isFinite() || rate <= 0.0) return null

        val remaining = total - state.lastCurrent
        if (remaining <= 0.0) return null

        val etaSeconds = (remaining / rate).toLong()
        if (etaSeconds <= 0L || etaSeconds > MAX_ETA_SECONDS) return null
        return etaSeconds
    }

    @Synchronized
    fun remove(key: String) {
        states.remove(key)
    }

    @Synchronized
    fun clear() {
        states.clear()
    }

    @Synchronized
    fun size(): Int = states.size

    companion object {
        const val DEFAULT_MAX_KEYS = 16
        const val DEFAULT_MIN_ADVANCES = 2
        const val DEFAULT_MIN_ELAPSED_MS = 3_000L
        const val DEFAULT_STALL_MS = 10_000L
        private const val MIN_STEP_MS = 250L
        private const val EWMA_ALPHA = 0.35
        private const val TOTAL_CHANGE_TOLERANCE = 0.02
        private const val MAX_ETA_SECONDS = 86_400L
    }
}
