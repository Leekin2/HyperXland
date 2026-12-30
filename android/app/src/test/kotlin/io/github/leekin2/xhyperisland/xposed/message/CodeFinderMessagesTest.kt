package io.github.leekin2.xhyperisland.xposed.message

import org.junit.Assert.assertEquals
import org.junit.Test

/** Whole messages as banks, shops and apps really word them: "sender|text" to the code, or null. */
class CodeFinderMessagesTest {
    @Test
    fun findsTheCodeAndNothingElse() {
        val cases = listOf(
            // code expected
            "Banka|3D Secure şifreniz: 482913. 1.250,00 TL tutarındaki işlem için kullanınız." to "482913",
            "Banka|1234 ile biten kartınızla 250,00 TL harcama için şifre: 739201" to "739201",
            "Banka|Şifreniz 739201. Kimseyle paylaşmayınız. Mersis 0123456789012345" to "739201",
            "e-Devlet|e-Devlet Kapisi dogrulama kodunuz: 583920. B001" to "583920",
            "Trendyol|Doğrulama kodun: 4821. Bu kodu kimseyle paylaşma." to "4821",
            "Getir|<#> Getir kodunuz: 5719 fA3kL9x" to "5719",
            "WhatsApp|WhatsApp kodunuz: 392-481. Bu kodu paylaşmayın" to "392481",
            "Google|G-482913 is your Google verification code." to "482913",
            "Apple|Your Apple Account code is: 739204. Don't share it with anyone. @apple.com #739204 %apple.com" to "739204",
            "Telegram|Login code: 48213. Do not give this code to anyone, even if they say they are from Telegram!" to "48213",
            "Amazon|582913 is your Amazon OTP. Do not share it with anyone." to "582913",
            "Steam|Your Steam Guard code is 48213" to "48213",
            "Uber|Your Uber code is 4821. Never share this code. Reply STOP ALL to +90 850 1234567 to unsubscribe" to "4821",
            "Microsoft|Use 5829 as Microsoft account security code" to "5829",
            "Discord|Your Discord verification code is: 482 913" to "482913",
            "PayPal|PayPal: 482913 is your security code. It expires in 10 minutes. Don't share it." to "482913",
            "Instagram|482 913 is your Instagram code. Don't share it." to "482913",
            "TikTok|[TikTok] 4829 is your verification code, valid for 5 minutes." to "4829",
            "Bank|OTP for txn of INR 1,250.00 at AMAZON on card ending 4821 is 739201. Valid till 14:32" to "739201",
            "Bank|739201 is the OTP for your transaction of Rs. 5000 on your card XX4821" to "739201",
            "Bank|Your one-time passcode is 739201 for a payment of £45.00 to TESCO" to "739201",
            "Банк|Код: 4821. Никому не говорите код! Покупка 1500 RUB" to "4821",
            "Госуслуги|Ваш код подтверждения: 482913" to "482913",
            "Bank|Votre code de sécurité est 482913 pour un achat de 45,00 EUR" to "482913",
            "Bank|482913 est votre code de vérification" to "482913",
            "Bank|Ihre TAN 482913 für Überweisung über 45,00 EUR an DE89..." to "482913",
            "Bank|Su código de verificación es 482913. No lo comparta." to "482913",
            "Bank|Il tuo codice di verifica è 482913" to "482913",
            "Banco|Seu código de verificação é: 482-913" to "482913",
            "Bank|Kode OTP Anda adalah 482913. JANGAN berikan kode ini kepada siapapun" to "482913",
            "Bank|आपका OTP 482913 है। इसे किसी के साथ साझा न करें" to "482913",
            "Bank|আপনার OTP কোড 482913। কাউকে জানাবেন না" to "482913",
            "بنك|رمز التحقق الخاص بك هو 482913" to "482913",
            "بنك|رمز التحقق: ٤٨٢٩١٣" to "482913",
            "淘宝|【淘宝】验证码482913，您正在登录，5分钟内有效" to "482913",
            "银行|您尾号4821的卡验证码为739201，消费1500元" to "739201",
            "LINE|認証番号「482913」をLINEで入力して下さい。" to "482913",
            "카카오|[카카오] 인증번호 [482913]를 입력해주세요." to "482913",
            "Epic Games|Güvenlik kodunuz 482913. Kod 10 dakika geçerlidir." to "482913",
            "Outlook|Your single-use code\nYour single-use code is: 482913" to "482913",
            "Garanti BBVA|İnternet şifreniz 739201'dir. Referans no: 48213377" to "739201",
            "Turkcell|Tek kullanimlik sifreniz 4829 dir." to "4829",
            "Kurye|Teslimat kodunuz 4829. Kuryenize veriniz." to "4829",
            "Bank|Do not share this code: 482913. Call 08001234567 if this wasn't you" to "482913",
            // nothing expected
            "Yurtiçi Kargo|48291377 takip numaralı gönderiniz dağıtıma çıkmıştır." to null,
            "Amazon|Your order 482913 has shipped. Track with code in the app" to null,
            "Banka|4821 ile biten kartınızdan 1.250 TL harcama yapıldı." to null,
            "Banka|Hesabınıza 15000 TL geldi. Şifrenizi kimseyle paylaşmayın." to null,
            "Ege|kod 3 gündür çalışmıyor 12500 satır oldu" to null,
            "Ege|Şifreyi 2024'te değiştirmiştim" to null,
            "Ege|Kapı kodu değişmiş, bana 1500 at" to null,
            "Ege|My zip code is 90210" to null,
            "Ege|Posta kodu 34710" to null,
            "Trendyol|YAZ2025 koduyla 5000 TL üzeri 250 TL indirim" to null,
            "Mağaza|İndirim kodunuz ile 1000 TL üzeri alışverişte 150 TL kazanın. B024" to null,
            "Operatör|İnternet paketiniz yenilendi. 10240 MB. Şifre işlemleri için 5555'i arayın" to null,
            "Clash|Your verification is pending. 482913 players online" to null,
            "GitHub|Build #482913 failed with exit code 1" to null,
            "GitHub|Process exited with code 1073" to null,
            "Banka|Kredi kartı borcunuz 14250 TL, son ödeme 12.01.2027. Mobil şifre ile ödeyin" to null,
            "Operatör|Şifre almak için 3344'e SMS gönderin" to null,
            "Operatör|Şifre için 4440'ı arayabilirsiniz" to null,
            "Banka|4829'u ekrana yazın, onay kodunuz budur" to "4829",
            "Ege|kod 482913'ü gir" to "482913",
            "Banka|Şifreniz 739201'i kimseye vermeyin, sorun olursa 4440'ı arayın" to "739201",
            "GitHub|API response code 4041" to null,
            "Spor|Canlı: 3-2, 48213 seyirci" to null,
        )
        val wrong = cases.mapNotNull { (message, expected) ->
            val (sender, text) = message.split("|", limit = 2)
            val found = CodeFinder.find(sender, text)
            if (found == expected) null else "\n  $message -> $found, expected $expected"
        }
        assertEquals("", wrong.joinToString(""))
    }
}
