package io.github.leekin2.xhyperisland.xposed.message

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeCopyButtonFilterTest {

    private val code = "839066"

    @Test
    fun matchesCopyAndCopyCodeAcrossAll13Languages() {
        val shouldDrop = listOf(
            // en
            "Copy", "COPY", "Copy code", "Copy OTP", "Copy PIN", "Copy passcode",
            "Copy verification code", "Copy security code", "Copy login code",
            "Copy one-time code", "Copy one-time password", "Copy the code", "Copy your code",
            // tr (including Turkish dotted/dotless I)
            "Kopyala", "KOPYALA", "Kodu kopyala", "KODU KOPYALA", "Kod kopyala",
            "Doğrulama kodunu kopyala", "DOĞRULAMA KODUNU KOPYALA", "Onay kodunu kopyala",
            "Giriş kodunu kopyala", "Güvenlik kodunu kopyala", "Şifreyi kopyala", "ŞİFREYİ KOPYALA",
            "Parolayı kopyala", "OTP kopyala", "OTP'yi kopyala", "PIN'i kopyala",
            // zh simplified + traditional
            "复制", "複製", "复制验证码", "複製驗證碼", "复制代码", "複製代碼",
            "复制密码", "複製密碼", "复制安全码", "複製安全碼", "复制动态码", "复制OTP", "複製 OTP",
            // ar (with and without diacritics / harakat)
            "نسخ", "انسخ", "نسخ الرمز", "انسخ الرمز", "نسخ الكود",
            "نسخ رمز التحقق", "نسخ رمز التأكيد", "نسخ كود التفعيل",
            "نسخ كلمة المرور", "نسخ كلمة السر", "نسخ الرقم السري",
            "نَسْخُ الرَّمْزِ", "نَسْخُ رَمْزِ التَّحَقُّقِ",
            // ja
            "コピー", "コピーする", "コードをコピー", "コードをコピーする",
            "認証コードをコピー", "確認コードをコピー", "パスワードをコピー",
            "ワンタイムパスワードをコピー", "暗証番号をコピー", "OTPをコピー",
            // pt-BR
            "Copiar", "Copiar código", "Copiar o código", "Copiar código de verificação",
            "Copiar código de segurança", "Copiar senha", "Copiar OTP", "Copiar PIN",
            // ru
            "Копировать", "Скопировать", "Копировать код", "Скопировать код",
            "Копировать код подтверждения", "Скопировать код безопасности",
            "Копировать пароль", "Скопировать одноразовый пароль", "Копировать OTP",
            // es
            "Copiar", "Copiar código", "Copiar el código", "Copiar código de verificación",
            "Copiar código de seguridad", "Copiar contraseña", "Copiar clave", "Copiar OTP",
            // hi
            "कॉपी", "कॉपी करें", "कोड कॉपी करें", "कोड कॉपी", "सत्यापन कोड कॉपी करें",
            "ओटीपी कॉपी करें", "OTP कॉपी करें", "पासवर्ड कॉपी करें", "पिन कॉपी करें",
            // bn
            "কপি", "কপি করুন", "কোড কপি করুন", "কোডটি কপি করুন", "কোড কপি",
            "যাচাইকরণ কোড কপি করুন", "ভেরিফিকেশন কোড কপি করুন", "ওটিপি কপি করুন",
            "OTP কপি করুন", "পাসওয়ার্ড কপি করুন", "পাসওয়ার্ড কপি করুন", "পিন কপি করুন",
            // id
            "Salin", "Salin kode", "Salin kode verifikasi", "Salin kode keamanan",
            "Salin kode masuk", "Salin OTP", "Salin kode OTP", "Salin PIN",
            "Salin kata sandi", "Salin sandi",
            // de
            "Kopieren", "Code kopieren", "Bestätigungscode kopieren",
            "Verifizierungscode kopieren", "Sicherheitscode kopieren", "Einmalcode kopieren",
            "Passwort kopieren", "OTP kopieren", "PIN kopieren", "TAN kopieren",
            // fr
            "Copier", "Copier le code", "Copier code", "Copier le code de vérification",
            "Copier le code de sécurité", "Copier le code de connexion",
            "Copier le mot de passe", "Copier le mot de passe à usage unique",
            "Copier l'OTP", "Copier le PIN",
        )
        for (label in shouldDrop) {
            assertTrue("Expected duplicate copy button to be filtered: '$label'", CodeCopyButtonFilter.isCodeCopyTitle(label, code))
        }
    }

    @Test
    fun matchesButtonsEmbeddingTheDetectedCodeAndHandlesWhitespaceOrPunctuation() {
        val embedded = listOf(
            "Copy code \"839066\"",
            "  Copy   code:  839066! ",
            "Copy \"839-066\"",
            "Copy 839 066",
            "839066 kodunu kopyala",
            "复制 \"839066\"",
            "复制验证码 839066",
            "「839066」をコピー",
            "コード「839066」をコピーする",
            "نسخ الرمز 839066",
            "نسخ ٨٣٩٠٦٦",
            "Copiar código «839066»",
            "Копировать код «839066»",
            "कोड \"839066\" कॉपी करें",
            "কোড \"839066\" কপি করুন",
            "Salin kode \"839066\"",
            "Code „839066“ kopieren",
            "Copier le code « 839066 »",
        )
        for (label in embedded) {
            assertTrue("Expected embedded-code copy button to be filtered: '$label'", CodeCopyButtonFilter.isCodeCopyTitle(label, code))
        }
    }

    @Test
    fun keepsNonCodeCopyButtonsAndOtherActionsInEveryLanguage() {
        val shouldKeep = listOf(
            // English broader copy buttons & non-copy actions
            "Copy link", "Copy address", "Copy message", "Copy text", "Copy URL",
            "Copy number", "Copy phone number", "Copy email", "Copy order code",
            "Copy tracking code", "Copy promo code", "Copy coupon code", "Copy error code",
            "Copy postal code", "Copy invite code", "Copy message 839066", "Copy 123456",
            "Copy code and open", "Copy verification", "Copy the",
            "Delete", "Mark as read", "Reply", "Open", "839066", "Code", "", "   ",
            // Turkish
            "Bağlantıyı kopyala", "Adresi kopyala", "Mesajı kopyala", "Metni kopyala",
            "Numarayı kopyala", "Sil", "Okundu olarak işaretle", "Yanıtla",
            // Chinese
            "复制链接", "複製連結", "复制地址", "复制消息", "复制文本", "复制内容", "复制订单号", "删除",
            // Arabic
            "نسخ الرابط", "نسخ العنوان", "نسخ الرسالة", "نسخ النص", "نسخ الرقم", "نسخ كلمة", "حذف",
            // Japanese
            "リンクをコピー", "住所をコピー", "メッセージをコピー", "テキストをコピー", "番号をコピー", "をコピー", "削除",
            // Portuguese / Spanish
            "Copiar link", "Copiar endereço", "Copiar mensagem", "Copiar texto",
            "Copiar enlace", "Copiar dirección", "Copiar mensaje", "Eliminar",
            // Russian
            "Копировать ссылку", "Копировать адрес", "Копировать сообщение", "Копировать текст", "Удалить",
            // Hindi
            "लिंक कॉपी करें", "पता कॉपी करें", "संदेश कॉपी करें", "टेक्स्ट कॉपी करें", "हटाएं",
            // Bengali
            "লিঙ্ক কপি করুন", "ঠিকানা কপি করুন", "বার্তা কপি করুন", "টেক্সট কপি করুন", "মুছুন",
            // Indonesian
            "Salin tautan", "Salin alamat", "Salin pesan", "Salin teks", "Hapus",
            // German
            "Link kopieren", "Adresse kopieren", "Nachricht kopieren", "Text kopieren",
            "Gutscheincode kopieren", "Bestellcode kopieren", "Löschen",
            // French
            "Copier le lien", "Copier l'adresse", "Copier le message", "Copier le texte",
            "Copier le mot", "Copier le code promo", "Supprimer",
        )
        for (label in shouldKeep) {
            assertFalse("Expected button to be kept: '$label'", CodeCopyButtonFilter.isCodeCopyTitle(label, code))
        }
        assertFalse(CodeCopyButtonFilter.isCodeCopyTitle(null, code))
    }

    @Test
    fun selectSecondaryActionPromotesNextNonCopyActionOrReturnsNull() {
        assertEquals(
            "Mark as read",
            CodeCopyButtonFilter.selectSecondaryAction(listOf("Copy code", "Mark as read"), code) { it },
        )
        assertNull(
            CodeCopyButtonFilter.selectSecondaryAction(listOf("Copy code"), code) { it },
        )
        assertNull(
            CodeCopyButtonFilter.selectSecondaryAction(listOf("Copy code \"839066\"", "Kopyala"), code) { it },
        )
        assertEquals(
            "Delete",
            CodeCopyButtonFilter.selectSecondaryAction(listOf("Delete"), code) { it },
        )
        assertEquals(
            "Sil",
            CodeCopyButtonFilter.selectSecondaryAction(listOf("Kodu kopyala", "Sil"), code) { it },
        )
        assertEquals(
            "Copy link",
            CodeCopyButtonFilter.selectSecondaryAction(listOf("Copy link", "Delete"), code) { it },
        )
    }

    @Test
    fun ignoresLeadingEmojiWithoutFalsePositives() {
        assertTrue(CodeCopyButtonFilter.isCodeCopyTitle("📋 Kopyala", code))
        assertTrue(CodeCopyButtonFilter.isCodeCopyTitle("📋 Copy code", code))
        assertTrue(CodeCopyButtonFilter.isCodeCopyTitle("📋 Copy 839066", code))
        assertTrue(CodeCopyButtonFilter.isCodeCopyTitle("✂️ Copy", code))

        // Must never falsely drop non-code buttons with emojis or emoji-only buttons.
        assertFalse(CodeCopyButtonFilter.isCodeCopyTitle("📋 Copy link", code))
        assertFalse(CodeCopyButtonFilter.isCodeCopyTitle("📋 Bağlantıyı kopyala", code))
        assertFalse(CodeCopyButtonFilter.isCodeCopyTitle("📋 Sil", code))
        assertFalse(CodeCopyButtonFilter.isCodeCopyTitle("📋", code))
        assertFalse(CodeCopyButtonFilter.isCodeCopyTitle("📋 839066", code))
        assertFalse(CodeCopyButtonFilter.isCodeCopyTitle("1".repeat(4000), code))
    }
}
