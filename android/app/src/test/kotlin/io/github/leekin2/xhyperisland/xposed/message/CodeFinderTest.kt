package io.github.leekin2.xhyperisland.xposed.message

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CodeFinderTest {

    private fun check(vararg cases: Triple<String, String, String?>) {
        val wrong = cases.mapNotNull { (title, body, expected) ->
            val found = CodeFinder.find(title, body)
            if (found == expected) null else "\n  [$title] $body -> $found, expected $expected"
        }
        assertEquals("", wrong.joinToString(""))
    }

    private fun code(expected: String, body: String, title: String = "Sender") = Triple(title, body, expected as String?)
    private fun none(body: String, title: String = "Sender") = Triple(title, body, null as String?)

    @Test
    fun findsCodesInEveryLanguage() = check(
        code("482910", "Your verification code is 482910."),
        code("482910", "482910 is your Facebook confirmation code"),
        code("8492", "Your Uber code is 8492. Never share this code."),
        code("482910", "Use 482910 to verify your Instagram account."),
        code("739204", "Giriş onay kodunuz: 739204"),
        code("8492", "Tek kullanımlık şifreniz 8492"),
        code("482910", "482910 şifresi ile 1.250,00 TL tutarındaki alışverişinizi onaylayabilirsiniz."),
        code("518293", "Ваш код подтверждения: 518293"),
        code("4821", "Пароль 4821 никому не сообщайте"),
        code("604812", "رمز التحقق الخاص بك هو 604812"),
        code("604812", "رمز التحقق الخاص بك هو ٦٠٤٨١٢"),
        code("4821", "الرمز: 4821"),
        code("918273", "認証コードは 918273 です。"),
        code("918273", "確認番号918273を入力してください"),
        code("384756", "Seu código de verificação é 384756"),
        code("4821", "Sua senha: 4821"),
        code("294857", "Tu código de verificación es 294857"),
        code("4821", "Tu clave es 4821"),
        code("746352", "Ihr Bestätigungscode lautet 746352"),
        code("482910", "Ihre mTAN: 482910"),
        code("482910", "482910 ist Ihr Einmalpasswort"),
        code("615243", "Votre code de vérification est 615243"),
        code("4821", "Mot de passe à usage unique : 4821"),
        code("827364", "Il tuo codice di verifica è 827364"),
        code("495867", "Kode verifikasi Anda adalah 495867"),
        code("4821", "Kode OTP: 4821. JANGAN BERIKAN KODE INI"),
        code("314159", "आपका सत्यापन कोड 314159 है"),
        code("4821", "ओटीपी 4821 किसी से साझा न करें"),
        code("882914", "您的验证码是882914，请勿泄露"),
        code("882914", "【淘宝】验证码882914。请勿告诉他人"),
        code("482910", "[482910] 인증번호를 입력해주세요"),
        code("482910", "รหัส OTP ของคุณคือ 482910"),
    )

    @Test
    fun acceptsTheWaysCodesAreWritten() = check(
        code("123456", "Use passcode 123 456 to continue"),
        code("123456", "Your WhatsApp code: 123-456\nDon't share this code with others"),
        code("654321", "G-654321 is your Google verification code."),
        code("12345678", "Security code: 1234-5678"),
        code("482910", "Your code: 4 8 2 9 1 0"),
        code("4821", "Kodunuz:4821"),
        code("4821", "PIN:4821"),
        code("482910", "OTP482910 kimseyle paylaşmayın"),
        code("482910", "Kodunuz 482910'dur."),
        code("482910", "Onay kodunuz (482910)"),
        code("482910", "Verification code:\n482910"),
        code("482910", "Aşağıdaki kodu kullanın.\n\n482910\n\nBu kod 10 dakika geçerlidir."),
        code("482910", "Enter 482910 to finish signing in. This code expires in 10 minutes."),
        code("482910", "<#> 482910 is your code\nFA+9qCX9VSu"),
        code("482910", "482910 is your code.\n\n@example.com #482910"),
        // Plain SMS carries no Turkish letters.
        code("482910", "3D Secure sifreniz 482910. Sifrenizi kimseyle paylasmayin. B002"),
        code("482910", "DOGRULAMA KODUNUZ: 482910"),
        code("482910", "TEK KULLANIMLIK ŞİFRENİZ: 482910"),
    )

    @Test
    fun picksTheCodeAmongOtherNumbers() = check(
        code("482910", "Onay kodunuz 482910 10 dakika geçerlidir."),
        code("482910", "Onay kodunuz 482910 27.12.2026 13:45 tarihine kadar geçerlidir"),
        code("482910", "Kodunuz: 482910 1234 ile biten kartınız için"),
        code("849201", "****1234 ile biten kartınız için 1.250 TL tutarındaki işlem onay kodunuz: 849201"),
        code("629104", "Sipariş no 54321 teslimat doğrulama kodu 629104"),
        code("905128", "Ref 44120 - Use verification code 905128 within 5 min"),
        code("482910", "OTP is 482910 for txn of INR 5000.00 at AMAZON on card ending 1234"),
        code("482910", "Your OTP is 482910, $500 will be charged"),
        code("4821", "Kargonuzu teslim almak için 4821 kodunu kuryeye veriniz"),
        code("482910", "Siparişiniz için 482910 kodunu girin"),
        code("482910", "In order to log in, enter 482910. Do not share this code."),
        code("4821", "Kodunuz Telegram için: 4821"),
        code("482910", "482910 numaralı onay kodunuz ile işleme devam edin"),
        code("482910", "482910 is your Visa verification code"),
        code("4821", "Kart şifreniz: 4821"),
    )

    @Test
    fun numberInTheTitleIsNotTheCode() = check(
        // SMS from a short number: the sender is the title.
        code("482910", "Kodunuz: 482910", title = "3340"),
        code("482910", "Code: 482910", title = "22395"),
        none("Kodunuz hazır, uygulamadan bakabilirsiniz", title = "3340"),
        none("Şifre işlemleri tamamlandı", title = "+90 532 123 45 67"),
        // Mail and authenticator apps put the sentence into the title.
        code("482910", "Dokunun ve kopyalayın", title = "482910 is your Instagram code"),
        code("482910", "482910", title = "Doğrulama kodu"),
        code("4821", "4821", title = "Verification code"),
    )

    @Test
    fun ordinaryNumbersAreNotCodes() = check(
        none("Meet me at gate 482910"),
        // Amounts
        none("1.250 TL tutarında harcama onayı"),
        none("Payment of $5000 requires a code"),
        none("Kod için 1550 TL istedi"),
        none("Şifre yenileme ücreti ₺1550"),
        none("Amount €2550 confirmed by code"),
        // Dates, times, years, round numbers
        none("Verification code expired on 2026-12-27"),
        none("Şifreniz 27/12/2026 14:30 tarihinde değiştirildi"),
        none("Kod 2026 planı hazır"),
        none("Kodu 1500 kez denedim"),
        none("Şifre 27-12-26 tarihinde değişti"),
        // Telephone numbers
        none("Şifre için +90 532 123 45 67 arayın"),
        none("Şifre için 0532 123 45 67 arayın"),
        none("Call 05321234567 for your code"),
        none("Your code? Call 555-123-4567"),
        none("Şifre işlemleri için 444 2525'i arayın"),
        none("Şifre işlemleri için 4445 numaralı hattı arayın"),
        // Cards, orders, references
        none("Şifreniz 1234 ile biten kartınız için değiştirildi"),
        none("Password changed for card ending in 5678"),
        none("****4321 kartınızın şifresi değişti"),
        none("Sipariş no 54321 için kod gönderildi"),
        none("Order #98765: use the code from your mail"),
        none("Order 98765 needs a code"),
        none("注文番号48291034のコードを確認"),
        // Other kinds of codes
        none("Posta kodu 34718"),
        none("Hata kodu 50014"),
        none("Error code 50014 while syncing"),
        none("QRコード 48291034"),
        none("Código postal 28013"),
        none("Код ошибки 50014"),
        none("PLZ und QR-Code 48291"),
        // Chat
        none("The code has 4512 lines"),
        none("kod 4512 satır oldu"),
        none("код на 4512 строк"),
        none("Dün 4512 adım attım, kodu yarın yazarım"),
        // Advertising with a number to unsubscribe
        none("İndirim kodunuz YAZ25! SMS iptal için RET yazıp 4609'a gönderin"),
        // Links
        none("Şifrenizi yenileyin: https://example.com/reset/482913"),
        none(""),
        none("Kodunuz"),
        none("482"),
    )

    @Test
    fun orderConfirmationsAreNotCodes() {
        listOf(
            "Order confirmation: 592814 is being prepared.",
            "Your booking confirmation 482913",
            "Confirmation of your order 592814",
            "Confirmation de commande 592814",
            "Confirmación de tu pedido: 592814",
            "Sipariş onayı 615293",
        ).forEach { assertNull(it, CodeFinder.find("Amazon", it)) }
        // The account itself is confirmed: still codes.
        assertEquals("592814", CodeFinder.find("Amazon", "592814 is your Amazon OTP. Do not share it."))
        assertEquals("592814", CodeFinder.find("Amazon", "Confirmation: 592814"))
        assertEquals("592814", CodeFinder.find("Amazon", "Phone verification: 592814"))
        assertEquals("592814", CodeFinder.find("Trendyol", "Sipariş onay kodunuz: 592814"))
        assertEquals("592814", CodeFinder.find("Amazon", "Your order confirmation code is 592814"))
    }
}
