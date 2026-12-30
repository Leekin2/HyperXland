package io.github.leekin2.xhyperisland.xposed.message

import java.text.Normalizer

/**
 * Finds a one-time code of 4 to 8 digits in a message. Returns null whenever the number could be
 * something else: showing the whole message is always better than showing a wrong number.
 *
 * Everything runs on folded text (see [fold]); only digits are returned, so no positions have to be
 * mapped back to the original.
 */
object CodeFinder {

    private const val MAX_LENGTH = 1000
    private const val SAME_SENTENCE_REACH = 60
    private const val OTHER_SENTENCE_REACH = 80
    private const val WEAK_REACH = 40
    private const val NAMED_NUMBER_REACH = 40

    private class Span(val start: Int, val end: Int)
    private class Candidate(val digits: String, val start: Int, val end: Int, val grouped: Boolean)

    /** Words that name the code itself. */
    private val STRONG = words(
        // English
        "code", "codes", "passcode", "password", "otp", "pin", "one-time", "one time",
        // Turkish
        "kod", "kodu", "kodun", "kodunu", "kodunuz", "kodunuzu", "kodunuzdur", "kodumuz",
        "şifre", "şifresi", "şifresini", "şifreyi", "şifren", "şifreniz", "şifrenizi", "şifrenizdir",
        "parola", "parolası", "parolanız", "parolanızı", "tek kullanımlık",
        // Russian, Ukrainian
        "код", "кода", "коду", "кодом", "пароль", "пароля", "паролем",
        // Arabic, Persian
        "رمز", "الرمز", "رمزك", "كود", "الكود", "كودك", "كلمة المرور", "كلمة السر", "الرقم السري", "کد",
        // Japanese
        "コード", "パスワード", "暗証番号", "認証番号", "確認番号",
        // Portuguese, Spanish
        "código", "senha", "token", "clave", "contraseña",
        // German, Dutch, Nordic
        "bestätigungscode", "verifizierungscode", "verifikationscode", "sicherheitscode", "einmalcode",
        "anmeldecode", "zugangscode", "aktivierungscode", "freischaltcode", "prüfcode", "logincode",
        "einmalpasswort", "einmalkennwort", "passwort", "kennwort",
        "verificatiecode", "beveiligingscode", "bevestigingscode", "inlogcode",
        "verifieringskod", "engångskod", "säkerhetskod", "engangskode", "sikkerhetskode",
        // French
        "mot de passe", "usage unique",
        // Italian, Romanian
        "codice", "cod", "codul",
        // Indonesian, Vietnamese
        "kode", "kodenya", "sandi", "mã xác minh", "mã xác thực", "mã xác nhận",
        // Hindi
        "कोड", "पासकोड", "पासवर्ड", "ओटीपी", "पिन",
        // Polish, Czech, Greek, Thai
        "hasło", "heslo", "κωδικός", "κωδικό", "รหัส",
        // Chinese, Korean
        "验证码", "校验码", "动态码", "安全码", "确认码", "授权码", "认证码", "密码", "口令",
        "驗證碼", "認證碼", "確認碼", "密碼", "인증번호", "인증 번호", "인증코드", "인증 코드", "비밀번호",
    )

    /** Words that only say something is being confirmed; enough for the usual six digits, not for four. */
    private val WEAK = words(
        "verification", "verify", "authentication", "confirmation", "confirm", "2fa",
        "doğrulama", "doğrulamak", "onay", "onaylamak",
        "подтверждения", "подтверждение", "подтвердите",
        "التحقق", "للتحقق", "تأكيد",
        "認証", "確認", "验证", "인증",
        "verificação", "confirmação", "autenticação", "validação",
        "verificación", "confirmación", "autenticación", "validación",
        "bestätigung", "verifizierung", "vérification", "authentification", "validation",
        "verifica", "conferma", "autenticazione",
        "verifikasi", "konfirmasi", "autentikasi",
        "सत्यापन", "पुष्टि",
    )

    /** "Posta kodu", "error code", "QRコード": a code, but not one to type in. Word before the keyword. */
    private val OTHER_CODE_BEFORE = words(
        "qr", "bar", "zip", "postal", "post", "area", "country", "error", "status", "source", "dress",
        "product", "stock", "color", "colour", "customer", "sort", "swift", "tax", "morse", "exit", "exited with", "return", "response", "http",
        "posta", "alan", "ülke", "hata", "durum", "kaynak", "ürün", "stok", "renk", "müşteri", "vergi", "şube",
        "штрих", "исходный", "バー", "エラー", "ソース", "商品", "郵便",
    )
    private val CODE_STEMS = words("code", "kod", "cod", "код", "コード", "رمز", "كود", "कोड")

    /** The same for languages that put it after the keyword. */
    private val OTHER_CODE_AFTER = words(
        "postal", "postale", "pos", "qr", "de barras", "de barra", "barre", "barres", "a barre", "batang",
        "fiscal", "fiscale", "de erro", "de error", "erreur", "d'erreur", "errore", "error", "kesalahan",
        "fonte", "fuente", "source", "de área", "produk", "barang",
        "ошибки", "города", "товара", "страны", "البريدي", "الخطأ",
    )

    /** "Sipariş 54321", "ref 44120": what the number right after these is. Matched as word beginnings. */
    private val REFERENCE = words(
        "sipariş", "takip", "kargo", "fatura", "referans", "talep", "bilet", "rezervasyon", "belge",
        "order", "tracking", "invoice", "reference", "ticket", "shipment", "parcel", "booking",
        "reservation", "receipt", "call", "phone",
        "заказ", "трек", "счет", "накладн", "طلب", "تتبع", "فاتورة", "شحنة", "هاتف",
        "pedido", "rastre", "seguimiento", "factura", "reserva", "teléfono", "telefon",
        "bestell", "sendung", "rechnung", "auftrag", "buchung",
        "commande", "suivi", "facture", "colis", "réservation",
        "ordine", "tracciamento", "fattura", "spedizione", "prenotazione",
        "pesanan", "pelacakan", "tagihan", "ऑर्डर", "ट्रैकिंग",
    )

    /** "... no 54321", "... number is 48291". */
    private val NUMBER_LABEL = words(
        "no", "nr", "num", "ref", "id", "uid", "iban", "tel", "тел", "number", "numara", "numarası", "numaranız",
        "nummer", "número", "numéro", "numero", "nomor", "номер", "رقم", "नंबर",
    ).toSet()
    private val REFERENCE_UNSPACED = words(
        "注文", "追跡", "伝票", "予約", "受付", "電話", "番号", "订单", "运单", "快递", "单号", "发票", "流水号", "电话",
    )
    private val LINKING = words("is", "ist", "est", "es", "é", "è", "adalah", "olan", "है").toSet()

    /** The last four digits of a card or account. */
    private val CARD_BEFORE = words(
        "son 4", "son 4 hanesi", "son dört hanesi", "ending", "ending in", "ending with", "ends in", "ends with",
        "last 4", "last 4 digits", "last four digits", "оканчивается на", "оканчивающейся на", "تنتهي ب", "تنتهي بـ",
        "terminado em", "terminada em", "final", "terminada en", "termina en", "endet auf", "endend auf",
        "se terminant par", "termina con", "berakhir", "berakhiran", "अंतिम 4", "末尾", "下4桁", "尾号", "卡号",
    )
    private val CARD = words(
        "kart", "hesap", "hesab", "card", "visa", "mastercard", "amex", "account", "karte", "carte", "carta",
        "tarjeta", "cartão", "kartu", "карт", "البطاقة", "कार्ड",
    )
    /** "Order confirmation: 592814", "confirmation de commande": what is confirmed is a purchase, not the user. */
    private val PURCHASE = words(
        "sipariş", "kargo", "fatura", "bilet", "rezervasyon", "teslimat", "ödeme",
        "order", "invoice", "ticket", "shipment", "shipping", "delivery", "parcel", "booking", "reservation",
        "receipt", "purchase", "payment",
        "заказ", "طلب", "الطلب", "شحنة", "pedido", "compra", "reserva", "envío", "bestell", "buchung",
        "commande", "livraison", "réservation", "ordine", "spedizione", "prenotazione",
        "pesanan", "pemesanan", "ऑर्डर",
    )
    private const val PURCHASE_WORDS_AFTER = 3

    private val NAMED_NUMBER_AFTER = words("numaralı", "nolu", "no'lu", "no’lu", "sayılı")
    private val ENDING_AFTER = words("ile biten", "ile başlayan", "ile sonlanan")

    /** "5555'i arayın", "3344'e SMS gönderin": a number to call or write to. Follows the number, folded. */
    private val CONTACT_AFTER = Regex("""^(?:y?[iu] ara(?:yin|yiniz|yabilir\w*|yarak|)\b|y?[ea] (?:sms|mesaj)\b)""")

    private const val CURRENCY_SYMBOLS = "$€£¥₺₽₹₩₫฿₴₪₱"
    private val CURRENCY = words(
        "tl", "try", "usd", "eur", "gbp", "rub", "sar", "aed", "egp", "jpy", "brl", "mxn", "inr", "idr", "rp",
        "rs", "cny", "rmb", "chf", "cad", "aud", "krw", "sgd", "hkd", "pln", "uah", "azn",
        "yen", "won", "peso", "pesos", "real", "reais", "руб", "円", "元", "ر.س", "د.إ", "ريال", "درهم",
    ).toSet()
    private val CURRENCY_BEGINNINGS = words("lira", "dolar", "dollar", "euro", "pound", "рубл", "rupee", "rupi")

    /** "The code has 4500 lines", "10000 kişi", "1430 dakika". */
    private val COUNTED = words(
        "hata", "hatası", "satır", "satırlık", "kez", "kere", "adet", "tane", "kişi", "kişilik", "kullanıcı",
        "takipçi", "izleyici", "seyirci", "oyuncu", "üye", "puan", "adım", "saniye", "sn", "dakika", "dk", "saat", "gün", "hafta", "ay", "yıl", "yılı",
        "yılında", "error", "line", "lines", "row", "rows", "times", "people", "users", "followers", "players", "viewers", "members", "likes", "points", "steps",
        "files", "commits", "sec", "secs", "seconds", "min", "mins", "minutes", "hours", "hrs", "days",
        "weeks", "months", "years", "miles",
        "km", "m", "cm", "mm", "kg", "g", "gr", "gb", "mb", "kb", "mah", "px", "kcal",
        "строк", "раз", "человек", "минут", "минуты", "мин", "сек", "секунд", "часов", "дней", "км", "кг",
        "líneas", "veces", "personas", "puntos", "minutos", "segundos", "horas", "días",
        "linhas", "vezes", "pessoas", "pontos", "zeilen", "leute", "punkte", "minuten", "sekunden",
        "stunden", "tage", "lignes", "fois", "personnes", "secondes", "heures", "jours",
        "righe", "volte", "persone", "punti", "minuti", "secondi", "giorni",
        "baris", "kali", "orang", "poin", "menit", "detik", "jam", "hari",
        "مرة", "شخص", "دقيقة", "دقائق", "ثانية", "ساعة", "मिनट", "लोग", "बार",
    ).toSet()

    private const val COUNTER_CHARS = "年月日時时分秒円元個个件人名次行"

    // 123 456, 12-34-56, 1234-5678, 1 2 3 4 5 6 or an unbroken number.
    private val NUMBER = Regex(
        """(?<!\d)(?:\d{3}[ \-]\d{3}|\d{2}[ \-]\d{2}[ \-]\d{2}|\d{4}-\d{4}|\d(?: \d){5}|\d{4,8})(?!\d)""",
    )
    private val DIGIT_BLOCK = Regex("""\+?+\d(?:[ \-()]{0,2}+\d)*+""")
    private val DIGIT_GROUP = Regex("""\d++""")

    // German banks call it a TAN; in lower case that is an ordinary word or a name.
    private val GERMAN_TAN = Regex("""\b(?:m|sms|push|chip)?-?TAN\b""")

    fun find(title: String, body: String): String? {
        val head = prepare(title)
        val main = prepare(body)
        if (main.isNotEmpty()) {
            val text = "$head\n$main"
            search(text, head.length + 1)?.let { return it }
        }
        // The sender of an SMS is often a short number, so a title counts only if it names the code itself.
        return if (head.isEmpty()) null else search(head, 0)
    }

    private fun prepare(raw: String): String =
        fold(raw.trim().take(MAX_LENGTH).replace(GERMAN_TAN, "otp"))

    /** Looks at numbers from [from] on; keywords may stand anywhere in [text]. */
    private fun search(text: String, from: Int): String? {
        val numbers = NUMBER.findAll(text, from).toList()
        if (numbers.isEmpty()) return null
        val strong = findWords(text, STRONG).filterNot { namesAnotherCode(text, it) }
        val weak = findWords(text, WEAK).filterNot { confirmsPurchase(text, it) }
        if (strong.isEmpty() && weak.isEmpty()) return null

        val blocks = DIGIT_BLOCK.findAll(text).map { it.range }.toList()
        var best: Candidate? = null
        var bestScore = Int.MAX_VALUE
        for (match in numbers) {
            val digits = match.value.filter { it in '0'..'9' }
            val number = Candidate(
                digits = digits,
                start = match.range.first,
                end = match.range.last + 1,
                grouped = digits.length != match.value.length,
            )
            if (!standsAlone(text, number, blocks) || isPlainNumber(number)) continue
            if (isAmountOrCount(text, number) || isReference(text, number, strong)) continue
            val score = score(text, number, strong, weak) ?: continue
            if (score < bestScore) {
                bestScore = score
                best = number
            }
        }
        return best?.digits
    }

    /** Lower is better; null when no keyword vouches for the number. */
    private fun score(text: String, number: Candidate, strong: List<Span>, weak: List<Span>): Int? {
        val sentence = sentenceAround(text, number)
        fun List<Span>.nearest(inSentence: Boolean): Int? =
            filter { !inSentence || (it.start >= sentence.start && it.end <= sentence.end) }
                .minOfOrNull { distance(it, number) }

        strong.nearest(inSentence = true)?.takeIf { it <= SAME_SENTENCE_REACH }?.let { return it }
        val anywhere = strong.nearest(inSentence = false)
        if (anywhere != null) {
            val alone = (sentence.start until sentence.end)
                .none { it !in number.start until number.end && Character.isLetter(text[it]) }
            if (alone) return 1_000 + anywhere
            if (number.digits.length == 6 && anywhere <= OTHER_SENTENCE_REACH) return 2_000 + anywhere
        }
        if (number.digits.length != 6) return null
        return weak.nearest(inSentence = false)?.takeIf { it <= WEAK_REACH }?.let { 3_000 + it }
    }

    /** A number after its keyword is slightly preferred to one before it. */
    private fun distance(word: Span, number: Candidate): Int = when {
        number.start >= word.end -> number.start - word.end
        else -> (word.start - number.end).coerceAtLeast(0) + 1
    }

    // ── What is not a code ────────────────────────────────────────────────────

    /** False for parts of longer numbers, dates, times, phone numbers, links and masked cards. */
    private fun standsAlone(text: String, number: Candidate, blocks: List<IntRange>): Boolean {
        val start = number.start
        val end = number.end
        if (start > 0) {
            val previous = text[start - 1]
            if (previous in "+#№*•×/_@&") return false
            if (isPlainLetter(previous) && wordBefore(text, start) !in STRONG_WORDS) return false
            if (previous in ".,:-" && start > 1) {
                val beforeThat = text[start - 2]
                if (beforeThat in '0'..'9') return false
                // G-123456 is Google's own format; AB-123456 is a reference.
                if (previous == '-' && isPlainLetter(beforeThat)) {
                    val word = wordBefore(text, start - 1)
                    if (word.length > 1 && word !in STRONG_WORDS) return false
                }
            }
            val before = text.substring(0, start).trimEnd()
            if (before.isNotEmpty() && before.last() in "#№*•") return false
            if (before.endsWith("xx")) return false
        }
        if (end < text.length) {
            val next = text[end]
            if (next in "%*•" || next in COUNTER_CHARS || isPlainLetter(next)) return false
            if (next in ".,:/-" && end + 1 < text.length && text[end + 1] in '0'..'9') return false
        }

        val block = blocks.firstOrNull { start in it } ?: return true
        val blockText = text.substring(block)
        if (blockText.startsWith("+")) return false
        if (start != block.first) return false
        val total = blockText.count { it in '0'..'9' }
        if (total == number.digits.length || total < 9) return true
        // "482910 1234 ile biten kart" is a code and a card; "0532 123 45 67" is a phone number.
        return DIGIT_GROUP.findAll(blockText).count() == 2 && number.digits.length >= 5
    }

    /** Years, calendar dates and round numbers are hardly ever codes. */
    private fun isPlainNumber(number: Candidate): Boolean {
        val digits = number.digits
        val value = digits.toInt()
        if (!number.grouped) {
            if (digits.length == 4 && value in 1900..2099) return true
            return value % (if (digits.length >= 6) 1_000 else 100) == 0
        }
        if (digits.length == 8) return digits.take(4).toInt() in 1900..2099
        val first = digits.take(2).toInt()
        val second = digits.substring(2, 4).toInt()
        val inPairs = number.end - number.start == 8
        return inPairs && first in 1..31 && second in 1..31 && (first <= 12 || second <= 12)
    }

    private fun isAmountOrCount(text: String, number: Candidate): Boolean {
        val before = text.substring(0, number.start).trimEnd(' ')
        val after = text.substring(number.end).trimStart(' ')
        if (before.lastOrNull()?.let { it in CURRENCY_SYMBOLS } == true) return true
        if (after.firstOrNull()?.let { it in CURRENCY_SYMBOLS } == true) return true
        val previous = wordBefore(text, number.start)
        val next = wordAfter(text, number.end)
        return previous in CURRENCY || next in CURRENCY || next in COUNTED ||
            CURRENCY_BEGINNINGS.any(next::startsWith)
    }

    private fun isReference(text: String, number: Candidate, strong: List<Span>): Boolean {
        val after = text.substring(number.end).trimStart(' ', '\'', '’')
        if (ENDING_AFTER.any(after::startsWith) || CONTACT_AFTER.containsMatchIn(after)) return true
        val named = strong.any { word ->
            word.end <= number.start && (word.end until number.start).none { isLetter(text[it]) }
        }
        if (named) return false
        if (NAMED_NUMBER_AFTER.any(after::startsWith)) {
            // "482910 numaralı onay kodunuz" is still the code.
            return strong.none { it.start >= number.end && it.start - number.end <= NAMED_NUMBER_REACH }
        }

        var position = number.start
        var label = wordBefore(text, position)
        while (label in LINKING) {
            position = text.lastIndexOf(label, position - 1)
            label = wordBefore(text, position)
        }
        if (label in NUMBER_LABEL) {
            val owner = wordBefore(text, text.lastIndexOf(label, position - 1))
            if (owner !in STRONG_WORDS) return true
        }
        if (REFERENCE.any(label::startsWith) || REFERENCE_UNSPACED.any(label::endsWith)) return true

        if (number.digits.length != 4) return false
        return follows(text, number.start, CARD_BEFORE) || CARD.any(label::startsWith) || CARD.any(after::startsWith)
    }

    private fun namesAnotherCode(text: String, keyword: Span): Boolean {
        val word = text.substring(keyword.start, keyword.end)
        if (CODE_STEMS.none { it in word }) return false
        if (follows(text, keyword.start, OTHER_CODE_BEFORE)) return true
        val after = text.substring(keyword.end).trimStart(' ', '-')
        return OTHER_CODE_AFTER.any { after.startsWith(it) && !isLetterAt(after, it.length) }
    }

    private fun confirmsPurchase(text: String, keyword: Span): Boolean {
        val before = wordBefore(text, keyword.start)
        if (PURCHASE.any(before::startsWith)) return true
        var position = keyword.end
        repeat(PURCHASE_WORDS_AFTER) {
            val word = wordAfter(text, position)
            if (word.isEmpty()) return false
            if (PURCHASE.any(word::startsWith)) return true
            position = text.indexOf(word, position) + word.length
        }
        return false
    }

    // ── Words and sentences ───────────────────────────────────────────────────

    private fun sentenceAround(text: String, number: Candidate): Span {
        var start = number.start
        while (start > 0 && !endsSentence(text, start - 1)) start--
        var end = number.end
        while (end < text.length && !endsSentence(text, end)) end++
        return Span(start, end)
    }

    private fun endsSentence(text: String, index: Int): Boolean = when (text[index]) {
        '\n' -> true
        '.', '!', '?' -> text.getOrNull(index + 1)?.let { it in '0'..'9' } != true
        else -> false
    }

    private fun findWords(text: String, words: List<String>): List<Span> {
        val found = mutableListOf<Span>()
        for (word in words) {
            val anywhere = word.any(::isUnspaced)
            var index = text.indexOf(word)
            while (index >= 0) {
                val end = index + word.length
                if (anywhere || (!isLetterAt(text, index - 1) && !isLetterAt(text, end))) {
                    found += Span(index, end)
                }
                index = text.indexOf(word, index + 1)
            }
        }
        return found
    }

    /** Whether one of [words] stands right before [position], with nothing but punctuation between. */
    private fun follows(text: String, position: Int, words: List<String>): Boolean {
        var end = position
        while (end > 0 && text[end - 1] in " -:.") end--
        return words.any { word ->
            val start = end - word.length
            start >= 0 && text.startsWith(word, start) &&
                (isUnspaced(word[0]) || start == 0 || !isPlainLetter(text[start - 1]))
        }
    }

    private fun wordBefore(text: String, position: Int): String {
        var end = position
        while (end > 0 && text[end - 1] in " -:.") end--
        var start = end
        while (start > 0 && isLetter(text[start - 1])) start--
        return text.substring(start, end)
    }

    private fun wordAfter(text: String, position: Int): String {
        var start = position
        while (start < text.length && text[start] == ' ') start++
        var end = start
        while (end < text.length && (isLetter(text[end]) || (text[end] == '.' && isLetterAt(text, end + 1)))) end++
        return text.substring(start, end)
    }

    private fun isLetterAt(text: String, index: Int): Boolean = text.getOrNull(index)?.let(::isLetter) == true

    private fun isLetter(char: Char): Boolean = Character.isLetter(char) ||
        Character.getType(char).let {
            it == Character.NON_SPACING_MARK.toInt() || it == Character.COMBINING_SPACING_MARK.toInt()
        }

    private fun isPlainLetter(char: Char): Boolean = isLetter(char) && !isUnspaced(char)

    /** Scripts written without spaces between words, or with endings glued to the word (Korean). */
    private fun isUnspaced(char: Char): Boolean =
        char in '\u3040'..'\u30FF' || char in '\u3400'..'\u9FFF' || char in '\uF900'..'\uFAFF' ||
            char in '\u0E00'..'\u0E7F' || char in '\uAC00'..'\uD7AF'

    private fun words(vararg raw: String): List<String> = raw.map(::fold).distinct()

    private val STRONG_WORDS: Set<String> = STRONG.toSet()

    /**
     * Lower case without accents, so that "ŞİFRENİZ", "şifreniz" and the "sifreniz" of plain SMS are the
     * same word. Digits of every script become 0-9, invisible direction marks disappear.
     */
    internal fun fold(text: String): String {
        val out = StringBuilder(text.length)
        for (char in text) {
            when {
                char in '\u0300'..'\u036F' || char == '\u0640' || char in '\u064B'..'\u065F' || char == '\u0670' -> Unit
                char in '\u200B'..'\u200F' || char in '\u202A'..'\u202E' || char in '\u2060'..'\u2069' ||
                    char == '\uFEFF' -> Unit
                char == '\u0130' || char == '\u0131' -> out.append('i')
                Character.isDigit(char) -> out.append('0' + Character.digit(char, 10))
                char == '\n' || char == '\r' -> out.append('\n')
                char.isWhitespace() -> out.append(' ')
                char in '\u2010'..'\u2015' -> out.append('-')
                char == '：' -> out.append(':')
                char == '，' || char == '、' -> out.append(',')
                char == '。' || char == '！' || char == '？' || char == '।' -> out.append('\n')
                char == '؟' -> out.append('?')
                char in '\u00C0'..'\u024F' || char in '\u1E00'..'\u1EFF' || char in '\u0370'..'\u03FF' ->
                    out.append(Normalizer.normalize(char.toString(), Normalizer.Form.NFD)[0].lowercaseChar())
                else -> out.append(char.lowercaseChar())
            }
        }
        return out.toString()
    }
}
