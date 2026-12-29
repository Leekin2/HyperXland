package io.github.leekin2.xhyperisland.xposed.message

import java.text.Normalizer

/**
 * Recognizes notification action buttons whose sole purpose is copying a one-time code, across all
 * 13 supported app languages regardless of the device locale.
 *
 * Intentionally narrow: if a button contains any unrecognized word (such as "link", "address",
 * "message", "text", "promo", "order"), it returns false so the button is kept.
 */
object CodeCopyButtonFilter {

    private const val TOKEN_COPY = "__copy__"
    private const val TOKEN_CODE = "__code__"
    private const val MAX_TITLE_LENGTH = 300

    private val DIGIT_RUN = Regex("""\d{1,12}+(?:[\s\-–—]\d{1,12}+){0,6}+""")

    /** Multi-word copy verbs that include an auxiliary verb (folded). */
    private val MULTI_WORD_COPY = listOf(
        "कॉपी करें", "कॉपी करे", "कॉपी करना", "कॉपी कीजिए",
        "कापी करें", "कापी करे",
        "কপি করুন", "কপি কর", "কপি করা",
    ).map(::foldPlain).distinct()

    /** Multi-word code/password expressions whose component words must not match alone (folded). */
    private val MULTI_WORD_CODE = listOf(
        "mot de passe",
        "kata sandi",
        "كلمة المرور",
        "كلمة السر",
        "الرقم السري",
        "رقم سري",
    ).map(::foldPlain).distinct()

    private val COPY_VERBS = setOf(
        // en
        "copy",
        // tr
        "kopyala",
        // ar
        "نسخ", "انسخ",
        // pt-BR / es
        "copiar", "copie", "copia",
        // ru
        "копировать", "скопировать",
        // hi
        "कॉपी", "कापी",
        // bn
        "কপি",
        // id
        "salin",
        // de
        "kopieren", "kopiere",
        // fr
        "copier", "copiez",
    ).map(::foldPlain).toSet() + TOKEN_COPY

    private val CODE_NOUNS = setOf(
        // en & international
        "code", "codes", "passcode", "password", "otp", "pin", "2fa", "mfa",
        // tr
        "kod", "kodu", "kodunu", "kodunuzu", "kodun", "kodunuz",
        "şifre", "şifreyi", "şifresi", "şifresini", "şifrenizi", "şifren", "şifreniz",
        "parola", "parolayı", "parolasını", "parolanızı",
        "otpyi", "pini", "pinini",
        // ar
        "رمز", "الرمز", "رمزك", "كود", "الكود", "كودك", "شفرة", "الشفرة",
        // pt-BR / es
        "código", "senha", "contraseña", "clave",
        // ru
        "код", "кода", "пароль", "пароля", "пин", "пинкод",
        // hi
        "कोड", "पासकोड", "पासवर्ड", "ओटीपी", "पिन",
        // bn
        "কোড", "কোডটি", "পাসকোড", "পাসওয়ার্ড", "পাসওয়ার্ড", "ওটিপি", "পিন",
        // id
        "kode", "kodenya", "sandi", "katasandi",
        // de
        "bestätigungscode", "verifizierungscode", "verifikationscode", "sicherheitscode",
        "einmalcode", "anmeldecode", "zugangscode", "aktivierungscode", "freischaltcode",
        "prüfcode", "logincode", "authentifizierungscode",
        "passwort", "einmalpasswort", "kennwort", "einmalkennwort",
        "tan", "smstan", "pushtan", "chiptan", "mtan",
    ).map(::foldPlain).toSet() + TOKEN_CODE

    /** Qualifiers valid only when paired with a [CODE_NOUNS] word. */
    private val QUALIFIERS = setOf(
        // en
        "verification", "verify", "confirmation", "confirm", "authentication", "auth",
        "security", "login", "signin", "sign", "in", "access", "activation",
        "one", "time", "onetime", "single", "use", "sms", "two", "factor", "step",
        "temporary", "temp",
        // tr
        "doğrulama", "onay", "güvenlik", "giriş", "erişim", "aktivasyon", "etkinleştirme",
        "tek", "kullanımlık", "geçici",
        // ar
        "التحقق", "تحقق", "للتحقق", "التأكيد", "تأكيد", "للتأكيد",
        "الأمان", "أمان", "الدخول", "دخول", "التفعيل", "تفعيل",
        "المصادقة", "مصادقة", "المؤقت", "مؤقت",
        // pt-BR
        "verificação", "confirmação", "autenticação", "segurança", "acesso",
        "ativação", "único", "uso", "temporário", "temporária",
        // ru
        "подтверждения", "подтверждение", "проверки", "проверочный", "безопасности",
        "доступа", "входа", "авторизации", "активации", "одноразовый", "смс",
        "временный", "секретный",
        // es
        "verificación", "confirmación", "autenticación", "seguridad", "acceso",
        "inicio", "sesión", "activación", "un", "solo", "temporal",
        // hi
        "सत्यापन", "पुष्टि", "सुरक्षा", "लॉगिन", "लॉग", "प्रमाणीकरण", "वन", "टाइम", "एसएमएस",
        // bn
        "যাচাইকরণ", "যাচাই", "নিশ্চিতকরণ", "নিরাপত্তা", "লগইন", "ভেরিফিকেশন",
        "ওয়ান", "ওয়ান", "টাইম", "এসএমএস",
        // id
        "verifikasi", "konfirmasi", "autentikasi", "otentikasi", "keamanan",
        "masuk", "akses", "aktivasi", "sekali", "pakai",
        // de
        "bestätigung", "verifizierung", "sicherheit", "sicherheits", "anmelde",
        "zugangs", "aktivierungs", "einmal",
        // fr
        "vérification", "confirmation", "authentification", "sécurité", "connexion",
        "accès", "activation", "validation", "usage", "unique", "temporaire",
    ).map(::foldPlain).toSet()

    /** Short articles, prepositions and pronouns valid alongside a code noun or stripped code. */
    private val FILLERS = setOf(
        // en
        "the", "this", "your", "my",
        // tr (including apostrophe-separated case suffixes on OTP'yi / PIN'i)
        "bu", "şu", "i", "yi", "u", "yu",
        // ar
        "هذا", "الخاص", "بك",
        // pt-BR / es
        "o", "a", "os", "as", "de", "do", "da", "el", "la", "del",
        "este", "esse", "seu", "sua", "tu", "su",
        // ru
        "этот", "ваш", "для",
        // hi
        "को", "यह", "अपना", "का",
        // bn
        "এই", "আপনার", "টি", "টা",
        // id
        "ini", "tersebut", "anda",
        // de
        "den", "die", "das", "diesen", "ihren", "deinen",
        // fr
        "le", "les", "l", "ce", "cet", "votre", "du", "d",
    ).map(::foldPlain).toSet()

    private enum class CjkKind { COPY, CODE, QUALIFIER, FILLER }

    private val CJK_LEXICON: List<Pair<String, CjkKind>> = buildList {
        // Copy verbs (zh simplified/traditional + ja)
        listOf("コピーします", "コピーする", "コピー", "复制", "複製", "拷贝", "拷貝")
            .forEach { add(it to CjkKind.COPY) }
        // Code nouns (zh simplified/traditional + ja)
        listOf(
            "ワンタイムパスワード", "ワンタイムコード", "アクティベーションコード",
            "セキュリティコード", "ログインコード", "アクセスコード",
            "認証コード", "確認コード", "パスコード", "仮パスワード", "パスワード", "コード",
            "暗証番号", "認証番号", "確認番号",
            "验证码", "驗證碼", "校验码", "校驗碼", "动态码", "動態碼",
            "安全码", "安全碼", "确认码", "確認碼", "认证码", "認證碼",
            "登录码", "登入碼", "激活码", "激活碼", "授权码", "授權碼",
            "密码", "密碼", "口令", "代码", "代碼", "码", "碼",
        ).forEach { add(it to CjkKind.CODE) }
        // Qualifiers (zh simplified/traditional)
        listOf(
            "一次性", "单次", "單次", "临时", "臨時", "短信", "简讯", "簡訊",
            "登录", "登入", "验证", "驗證", "安全", "确认", "確認", "认证", "認證",
            "动态", "動態", "两步", "兩步", "双重", "雙重",
        ).forEach { add(it to CjkKind.QUALIFIER) }
        // Fillers (ja + zh)
        listOf("この", "を", "の", "这个", "這個", "此", "该", "該")
            .forEach { add(it to CjkKind.FILLER) }
    }.sortedByDescending { it.first.length }

    /**
     * Picks the first action from [actions] that is NOT a duplicate code-copy button, so another
     * useful app action (e.g. "Delete" or "Mark as read") takes the second slot beside our own Copy.
     */
    fun <T> selectSecondaryAction(
        actions: List<T>,
        code: String,
        titleOf: (T) -> CharSequence?,
    ): T? = actions.firstOrNull { action -> !isCodeCopyTitle(titleOf(action), code) }

    /**
     * Returns true only when [title] clearly means "Copy" or "Copy code/password" (optionally
     * embedding [code] itself). Uncertain or broader copy buttons ("Copy link", "Copy message",
     * "Copy text", "Copy address") return false.
     */
    fun isCodeCopyTitle(title: CharSequence?, code: String): Boolean {
        val raw = title?.toString() ?: return false
        if (raw.isBlank() || raw.length > MAX_TITLE_LENGTH) return false

        val normalized = normalize(raw)
        if (normalized.isEmpty()) return false

        val (withoutCode, removedCode) = stripMatchingCode(normalized, code)
        if (withoutCode.isEmpty()) return false

        var prepared = replacePhrases(withoutCode, MULTI_WORD_COPY, TOKEN_COPY)
        prepared = replacePhrases(prepared, MULTI_WORD_CODE, TOKEN_CODE)

        val tokens = prepared.split(' ').filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return false

        var copyCount = 0
        var hasCodeNoun = false
        var hasQualifier = false
        var hasFiller = false

        for (token in tokens) {
            if (token.any(::isCjk)) {
                val parsed = consumeCjkMixedToken(token) ?: return false
                copyCount += parsed.copyCount
                if (parsed.hasCodeNoun) hasCodeNoun = true
                if (parsed.hasQualifier) hasQualifier = true
                if (parsed.hasFiller) hasFiller = true
            } else {
                when (token) {
                    in COPY_VERBS -> copyCount++
                    in CODE_NOUNS -> hasCodeNoun = true
                    in QUALIFIERS -> hasQualifier = true
                    in FILLERS -> hasFiller = true
                    else -> return false
                }
            }
        }

        if (copyCount != 1) return false
        if (hasQualifier && !hasCodeNoun) return false
        if (hasFiller && !hasCodeNoun && !removedCode) return false
        return true
    }

    private data class TokenCounts(
        val copyCount: Int,
        val hasCodeNoun: Boolean,
        val hasQualifier: Boolean,
        val hasFiller: Boolean,
    )

    /**
     * Consumes a token containing CJK characters (which may be adjacent to Latin letters such as
     * "OTPをコピー" or "复制OTP"). Returns null if any piece is unrecognized.
     */
    private fun consumeCjkMixedToken(token: String): TokenCounts? {
        var copyCount = 0
        var hasCodeNoun = false
        var hasQualifier = false
        var hasFiller = false
        var index = 0
        while (index < token.length) {
            if (isCjk(token[index])) {
                val match = CJK_LEXICON.firstOrNull { (word, _) ->
                    token.startsWith(word, index)
                } ?: return null
                when (match.second) {
                    CjkKind.COPY -> copyCount++
                    CjkKind.CODE -> hasCodeNoun = true
                    CjkKind.QUALIFIER -> hasQualifier = true
                    CjkKind.FILLER -> hasFiller = true
                }
                index += match.first.length
            } else {
                val start = index
                while (index < token.length && !isCjk(token[index])) index++
                val piece = token.substring(start, index)
                when (piece) {
                    in COPY_VERBS -> copyCount++
                    in CODE_NOUNS -> hasCodeNoun = true
                    in QUALIFIERS -> hasQualifier = true
                    in FILLERS -> hasFiller = true
                    else -> return null
                }
            }
        }
        return TokenCounts(copyCount, hasCodeNoun, hasQualifier, hasFiller)
    }

    private fun stripMatchingCode(text: String, code: String): Pair<String, Boolean> {
        val codeDigits = code.filter { it in '0'..'9' }
        if (codeDigits.length < 4) return text to false
        var removed = false
        val replaced = DIGIT_RUN.replace(text) { match ->
            val digits = match.value.filter { it in '0'..'9' }
            if (digits == codeDigits) {
                removed = true
                " "
            } else {
                match.value
            }
        }
        return collapseSpaces(replaced) to removed
    }

    private fun replacePhrases(text: String, phrases: List<String>, replacement: String): String {
        var current = text
        for (phrase in phrases) {
            var index = current.indexOf(phrase)
            while (index >= 0) {
                val end = index + phrase.length
                val beforeOk = index == 0 || current[index - 1] == ' '
                val afterOk = end == current.length || current[end] == ' '
                if (beforeOk && afterOk) {
                    current = current.substring(0, index) + replacement + current.substring(end)
                    index = current.indexOf(phrase, index + replacement.length)
                } else {
                    index = current.indexOf(phrase, index + 1)
                }
            }
        }
        return current
    }

    private fun normalize(raw: String): String = collapseSpaces(fold(raw, keepDash = true))

    private fun foldPlain(raw: String): String = collapseSpaces(fold(raw, keepDash = false))

    /**
     * Folds case (including Turkish İ/ı), removes Arabic diacritics/tatwil and invisible bidi/format
     * characters, converts all Unicode digits to ASCII 0-9, normalizes Latin accents, Russian ё,
     * Arabic alef/ta-marbuta, Bengali composed forms, and turns punctuation into spaces.
     */
    private fun fold(raw: String, keepDash: Boolean): String {
        val nfc = Normalizer.normalize(raw, Normalizer.Form.NFC)
        val out = StringBuilder(nfc.length)
        var idx = 0
        while (idx < nfc.length) {
            val cp = nfc.codePointAt(idx)
            val step = Character.charCount(cp)
            idx += step
            if (step > 1) {
                if (isSymbolOrEmoji(cp)) {
                    out.append(' ')
                } else {
                    out.appendCodePoint(cp)
                }
                continue
            }
            val char = cp.toChar()
            when {
                // Invisible format / bidi / BOM / variation selectors
                char in '\u200B'..'\u200F' || char in '\u202A'..'\u202E' ||
                    char in '\u2060'..'\u2069' || char == '\uFEFF' || char == '\u061C' ||
                    char in '\uFE00'..'\uFE0F' -> Unit
                // Arabic tatwil & harakat (diacritics) and Latin combining marks
                char == '\u0640' || char in '\u064B'..'\u065F' || char == '\u0670' ||
                    char in '\u06D6'..'\u06ED' || char in '\u0300'..'\u036F' -> Unit
                // Turkish dotted/dotless I
                char == '\u0130' || char == '\u0131' -> out.append('i')
                // Arabic alef forms & ta marbuta
                char == '\u0622' || char == '\u0623' || char == '\u0625' -> out.append('\u0627')
                char == '\u0629' -> out.append('\u0647')
                // Russian ё -> е
                char == '\u0451' || char == '\u0401' -> out.append('\u0435')
                // All script digits -> ASCII 0-9
                Character.isDigit(char) -> out.append('0' + Character.digit(char, 10))
                // Dashes kept transiently so grouped codes like 839-066 can be stripped, else space
                char == '-' || char in '\u2010'..'\u2015' -> out.append(if (keepDash) '-' else ' ')
                char.isWhitespace() || isPunctuation(char) -> out.append(' ')
                // Latin accented letters -> base lowercase ASCII
                char in '\u00C0'..'\u024F' || char in '\u1E00'..'\u1EFF' -> {
                    val base = Normalizer.normalize(char.toString(), Normalizer.Form.NFD)[0]
                    out.append(base.lowercaseChar())
                }
                else -> out.append(char.lowercaseChar())
            }
        }
        val folded = out.toString()
        if (!keepDash) return folded
        // Only keep '-' when directly between digits (e.g. 839-066); elsewhere turn into space.
        val cleaned = StringBuilder(folded.length)
        for (i in folded.indices) {
            val c = folded[i]
            if (c == '-') {
                val prevDigit = i > 0 && folded[i - 1] in '0'..'9'
                val nextDigit = i + 1 < folded.length && folded[i + 1] in '0'..'9'
                cleaned.append(if (prevDigit && nextDigit) '-' else ' ')
            } else {
                cleaned.append(c)
            }
        }
        return cleaned.toString()
    }

    private fun isSymbolOrEmoji(cp: Int): Boolean {
        val type = Character.getType(cp)
        return type == Character.OTHER_SYMBOL.toInt() ||
            type == Character.MODIFIER_SYMBOL.toInt() ||
            type == Character.MATH_SYMBOL.toInt() ||
            type == Character.CURRENCY_SYMBOL.toInt() ||
            cp in 0xE0100..0xE01EF
    }

    private fun isPunctuation(c: Char): Boolean {
        if (c == '_') return true
        val type = Character.getType(c)
        return type == Character.DASH_PUNCTUATION.toInt() ||
            type == Character.START_PUNCTUATION.toInt() ||
            type == Character.END_PUNCTUATION.toInt() ||
            type == Character.CONNECTOR_PUNCTUATION.toInt() ||
            type == Character.OTHER_PUNCTUATION.toInt() ||
            type == Character.INITIAL_QUOTE_PUNCTUATION.toInt() ||
            type == Character.FINAL_QUOTE_PUNCTUATION.toInt() ||
            type == Character.MATH_SYMBOL.toInt() ||
            type == Character.OTHER_SYMBOL.toInt()
    }

    private fun isCjk(c: Char): Boolean =
        c in '\u3040'..'\u30FF' ||
            c in '\u3400'..'\u4DBF' ||
            c in '\u4E00'..'\u9FFF' ||
            c in '\uF900'..'\uFAFF'

    private fun collapseSpaces(text: String): String {
        val sb = StringBuilder(text.length)
        var pendingSpace = false
        for (c in text) {
            if (c == ' ') {
                if (sb.isNotEmpty()) pendingSpace = true
            } else {
                if (pendingSpace) {
                    sb.append(' ')
                    pendingSpace = false
                }
                sb.append(c)
            }
        }
        return sb.toString()
    }
}
