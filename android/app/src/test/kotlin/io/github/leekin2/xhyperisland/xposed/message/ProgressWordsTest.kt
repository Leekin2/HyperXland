package io.github.leekin2.xhyperisland.xposed.message

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgressWordsTest {

    @Test
    fun detectsStatesAcrossAllSupportedLanguages() {
        // English
        assertEquals(ProgressState.DOWNLOADING, ProgressWords.detect("Downloading file.zip"))
        assertEquals(ProgressState.UPLOADING, ProgressWords.detect("Uploading photo.jpg"))
        assertEquals(ProgressState.COMPLETE, ProgressWords.detect("Download complete"))
        assertEquals(ProgressState.PAUSED, ProgressWords.detect("Paused"))
        assertEquals(ProgressState.WAITING, ProgressWords.detect("Waiting for Wi-Fi"))
        assertEquals(ProgressState.FAILED, ProgressWords.detect("Download failed"))

        // Turkish
        assertEquals(ProgressState.DOWNLOADING, ProgressWords.detect("İndiriliyor..."))
        assertEquals(ProgressState.UPLOADING, ProgressWords.detect("Yükleniyor"))
        assertEquals(ProgressState.COMPLETE, ProgressWords.detect("İndirme tamamlandı"))
        assertEquals(ProgressState.PAUSED, ProgressWords.detect("Duraklatıldı"))
        assertEquals(ProgressState.WAITING, ProgressWords.detect("Wi-Fi bekleniyor"))
        assertEquals(ProgressState.FAILED, ProgressWords.detect("İndirme başarısız"))

        // Russian
        assertEquals(ProgressState.COMPLETE, ProgressWords.detect("Загрузка завершена"))
        assertEquals(ProgressState.PAUSED, ProgressWords.detect("Загрузка приостановлена"))
        assertEquals(ProgressState.FAILED, ProgressWords.detect("Ошибка загрузки"))

        // Arabic
        assertEquals(ProgressState.DOWNLOADING, ProgressWords.detect("جارٍ التنزيل"))
        assertEquals(ProgressState.COMPLETE, ProgressWords.detect("اكتمل التنزيل"))
        assertEquals(ProgressState.FAILED, ProgressWords.detect("فشل التنزيل"))

        // Japanese
        assertEquals(ProgressState.DOWNLOADING, ProgressWords.detect("ダウンロード中"))
        assertEquals(ProgressState.COMPLETE, ProgressWords.detect("ダウンロード完了"))
        assertEquals(ProgressState.PAUSED, ProgressWords.detect("一時停止中"))

        // Portuguese
        assertEquals(ProgressState.DOWNLOADING, ProgressWords.detect("Baixando arquivo.apk"))
        assertEquals(ProgressState.COMPLETE, ProgressWords.detect("Download concluído"))

        // Spanish
        assertEquals(ProgressState.DOWNLOADING, ProgressWords.detect("Descargando"))
        assertEquals(ProgressState.COMPLETE, ProgressWords.detect("Descarga completada"))

        // German
        assertEquals(ProgressState.COMPLETE, ProgressWords.detect("Download abgeschlossen"))
        assertEquals(ProgressState.WAITING, ProgressWords.detect("Wartet auf WLAN"))

        // French
        assertEquals(ProgressState.COMPLETE, ProgressWords.detect("Téléchargement terminé"))
        assertEquals(ProgressState.PAUSED, ProgressWords.detect("Téléchargement en pause"))

        // Italian
        assertEquals(ProgressState.COMPLETE, ProgressWords.detect("Download completato"))
        assertEquals(ProgressState.WAITING, ProgressWords.detect("In attesa"))

        // Indonesian
        assertEquals(ProgressState.DOWNLOADING, ProgressWords.detect("Mengunduh"))
        assertEquals(ProgressState.COMPLETE, ProgressWords.detect("Unduhan selesai"))

        // Hindi
        assertEquals(ProgressState.COMPLETE, ProgressWords.detect("डाउनलोड पूरा हुआ"))
        assertEquals(ProgressState.FAILED, ProgressWords.detect("डाउनलोड विफल"))

        // Chinese
        assertEquals(ProgressState.DOWNLOADING, ProgressWords.detect("正在下载"))
        assertEquals(ProgressState.UPLOADING, ProgressWords.detect("正在上传"))
        assertEquals(ProgressState.COMPLETE, ProgressWords.detect("下载完成"))
        assertEquals(ProgressState.PAUSED, ProgressWords.detect("已暂停"))
        assertEquals(ProgressState.WAITING, ProgressWords.detect("等待中"))
    }

    @Test
    fun negatedCompletionsAreDetectedAsFailed() {
        assertEquals(ProgressState.FAILED, ProgressWords.detect("İndirme tamamlanamadı"))
        assertEquals(ProgressState.FAILED, ProgressWords.detect("Download not complete"))
        assertEquals(ProgressState.FAILED, ProgressWords.detect("Download not finished"))
        assertEquals(ProgressState.FAILED, ProgressWords.detect("Загрузка не завершена"))
        assertEquals(ProgressState.FAILED, ProgressWords.detect("لم يكتمل التنزيل"))
        assertEquals(ProgressState.FAILED, ProgressWords.detect("Download nicht abgeschlossen"))
        assertEquals(ProgressState.FAILED, ProgressWords.detect("Téléchargement non terminé"))
        assertEquals(ProgressState.FAILED, ProgressWords.detect("Unduhan tidak selesai"))
    }

    @Test
    fun handlesTurkishUpperAndLowerCase() {
        assertEquals(ProgressState.DOWNLOADING, ProgressWords.detect("İNDİRİLİYOR"))
        assertEquals(ProgressState.COMPLETE, ProgressWords.detect("TAMAMLANDI"))
        assertEquals(ProgressState.FAILED, ProgressWords.detect("İNDİRME TAMAMLANAMADI"))
        assertEquals(ProgressState.PAUSED, ProgressWords.detect("DURAKLATILDI"))
        assertEquals(ProgressState.UPLOADING, ProgressWords.detect("YÜKLENİYOR"))
    }

    @Test
    fun understandsTheSystemDownloaderInEnglishAndTurkish() {
        assertEquals(ProgressState.COMPLETE, ProgressWords.detect("Download complete."))
        assertEquals(ProgressState.FAILED, ProgressWords.detect("Download unsuccessful."))
        assertEquals(ProgressState.PAUSED, ProgressWords.detect("Paused in background."))
        assertEquals(ProgressState.WAITING, ProgressWords.detect("Waiting to download"))
        assertEquals(ProgressState.WAITING, ProgressWords.detect("Queued"))
        assertEquals(ProgressState.COMPLETE, ProgressWords.detect("İndirme tamamlandı."))
        assertEquals(ProgressState.FAILED, ProgressWords.detect("İndirme başarısız."))
        assertEquals(ProgressState.PAUSED, ProgressWords.detect("Arka planda duraklatıldı."))
        assertEquals(ProgressState.WAITING, ProgressWords.detect("Sıraya alındı"))
        assertEquals(ProgressState.WAITING, ProgressWords.detect("Kablosuz bağlantı bekleniyor"))
        assertEquals(ProgressState.DOWNLOADING, ProgressWords.detect("Güncelleme indiriliyor"))
        assertEquals(ProgressState.DOWNLOADING, ProgressWords.detect("42% · Downloading"))
        assertEquals(ProgressState.PAUSED, ProgressWords.detect("Paused: movie.mp4"))
    }

    @Test
    fun rejectsSubstringsFilenamesAndLongMessages() {
        assertNull(ProgressWords.detect("Complete - Season 1.mkv"))
        assertNull(ProgressWords.detect("error_log.txt"))
        assertNull(ProgressWords.detect("done.zip"))
        assertNull(ProgressWords.detect("Siparişiniz hazırlanıyor"))
        assertNull(ProgressWords.detect("Your driver is 3 minutes away"))
        assertNull(ProgressWords.detect("abandoned"))
        assertNull(ProgressWords.detect("Downloads.zip"))
        assertNull(ProgressWords.detect("Complete Guide.pdf"))
        assertNull(ProgressWords.detect("vacation_photo.jpg"))
        assertNull(
            ProgressWords.detect(
                "Hey, download complete for the big presentation? Please send it over before our meeting starts!",
            ),
        )
    }

    @Test
    fun recognizesLocalizedStatusNoiseAndStripsPrefixes() {
        assertTrue(ProgressWords.isStatusNoise("1,2 GB / 4 GB"))
        assertTrue(ProgressWords.isStatusNoise("12 MB/sn"))
        assertTrue(ProgressWords.isStatusNoise("%42"))
        assertTrue(ProgressWords.isStatusNoise("42 %"))
        assertTrue(ProgressWords.isStatusNoise("3 dk kaldı"))
        assertTrue(ProgressWords.isStatusNoise("5 min left"))
        assertTrue(ProgressWords.isStatusNoise("12 МБ/с"))
        assertTrue(ProgressWords.isStatusNoise("1,2 ГБ / 4 ГБ"))
        assertFalse(ProgressWords.isStatusNoise("rapor_2026.pdf"))
        assertFalse(ProgressWords.isStatusNoise("Downloads.zip"))

        assertEquals("rapor.pdf", ProgressWords.stripTransferPrefix("İndiriliyor: rapor.pdf"))
        assertEquals("movie.mp4", ProgressWords.stripTransferPrefix("Downloading movie.mp4"))
        assertEquals("dosya.zip", ProgressWords.stripTransferAffixes("dosya.zip indiriliyor"))
    }

    @Test
    fun numbersOfOtherScriptsAreUnderstood() {
        for (text in listOf(
            "\u0664\u0665\u066A\u061C", // 45 % as Arabic phones write it
            "45\u200E%\u200E",
            "\u2068\u0661\u0662 م.ب\u2069 / \u2068\u0663\u0660 م.ب\u2069",
            "12 ميغابايت/ث",
            "\u06F1\u06F2 مگابایت / \u06F3\u06F0 مگابایت",
            "\u096A\u096B%",
            "\u09EA\u09EB%",
            "\uFF14\uFF15\uFF05",
        )) {
            assertTrue("Expected noise: $text", ProgressWords.isStatusNoise(text))
        }
        assertEquals(ProgressState.DOWNLOADING, ProgressWords.detect("\u0664\u0665\u066A\u061C جارٍ التنزيل"))
        assertEquals(ProgressState.DOWNLOADING, ProgressWords.detect("جارٍ التنزيل \u200F\u0664\u0665\u066A"))
        assertFalse(ProgressWords.isStatusNoise("\u200Fتقرير \u0662\u0660\u0662\u0666.pdf"))
        assertFalse(ProgressWords.isStatusNoise("واتساب"))
        assertEquals("rapor.pdf\u200F", ProgressWords.stripTransferAffixes("rapor.pdf\u200F indiriliyor"))
    }

    @Test
    fun recognizesAll13ModuleDownloadStatePausedStrings() {
        val pausedLabels = listOf(
            "Paused",
            "Duraklatıldı",
            "已暂停",
            "متوقف مؤقتًا",
            "বিরতিতে",
            "Pausiert",
            "En pausa",
            "En pause",
            "रुका हुआ",
            "Dijeda",
            "一時停止中",
            "Pausado",
            "Приостановлено",
        )
        for (label in pausedLabels) {
            assertEquals("Expected PAUSED for $label", ProgressState.PAUSED, ProgressWords.detect(label))
        }
    }

    @Test
    fun detectsAllSixStatesInBengali() {
        assertEquals(ProgressState.DOWNLOADING, ProgressWords.detect("ডাউনলোড হচ্ছে"))
        assertEquals(ProgressState.UPLOADING, ProgressWords.detect("আপলোড হচ্ছে"))
        assertEquals(ProgressState.COMPLETE, ProgressWords.detect("ডাউনলোড সম্পন্ন"))
        assertEquals(ProgressState.PAUSED, ProgressWords.detect("ডাউনলোড বিরতিতে"))
        assertEquals(ProgressState.WAITING, ProgressWords.detect("অপেক্ষা করছে"))
        assertEquals(ProgressState.FAILED, ProgressWords.detect("ডাউনলোড ব্যর্থ হয়েছে"))
    }

    @Test
    fun detectsPlayStoreInstallAndUpdateResultsAcrossLanguages() {
        // English Play Store completions
        for (text in listOf(
            "Successfully installed",
            "Successfully installed \"WhatsApp\"",
            "Successfully installed. Tap to open.",
            "Successfully updated \"Telegram\"",
            "WhatsApp is installed.",
            "App installed",
            "App updated",
        )) {
            assertEquals("Expected COMPLETE for: $text", ProgressState.COMPLETE, ProgressWords.detect(text))
        }

        // Turkish Play Store completions
        for (text in listOf(
            "Başarıyla yüklendi",
            "\"WhatsApp\" başarıyla yüklendi",
            "Yükleme başarılı. Açmak için dokunun.",
            "\"Telegram\" başarıyla güncellendi",
            "WhatsApp yüklendi.",
            "Uygulama güncellendi",
        )) {
            assertEquals("Expected COMPLETE for: $text", ProgressState.COMPLETE, ProgressWords.detect(text))
        }

        // English Play Store failures (straight and curly apostrophes)
        for (text in listOf(
            "Couldn't install",
            "Couldn’t install. Try again.",
            "Can’t install \"WhatsApp\".",
            "Can't update Telegram",
            "Couldn’t update",
            "WhatsApp failed to install",
            "WhatsApp not installed.",
        )) {
            assertEquals("Expected FAILED for: $text", ProgressState.FAILED, ProgressWords.detect(text))
        }

        // Turkish Play Store failures
        for (text in listOf(
            "Yüklenemedi",
            "Yüklenemedi. Tekrar deneyin.",
            "\"WhatsApp\" yüklenemiyor.",
            "Telegram güncellenemiyor",
            "Güncellenemedi",
        )) {
            assertEquals("Expected FAILED for: $text", ProgressState.FAILED, ProgressWords.detect(text))
        }

        // Other 11 languages spot checks
        assertEquals(ProgressState.COMPLETE, ProgressWords.detect("Приложение установлено"))
        assertEquals(ProgressState.FAILED, ProgressWords.detect("Не удалось установить"))
        assertEquals(ProgressState.COMPLETE, ProgressWords.detect("تم التثبيت بنجاح"))
        assertEquals(ProgressState.FAILED, ProgressWords.detect("تعذر تثبيت التطبيق"))
        assertEquals(ProgressState.COMPLETE, ProgressWords.detect("インストールしました"))
        assertEquals(ProgressState.FAILED, ProgressWords.detect("インストールできませんでした"))
        assertEquals(ProgressState.COMPLETE, ProgressWords.detect("App atualizado"))
        assertEquals(ProgressState.FAILED, ProgressWords.detect("Não foi possível instalar"))
        assertEquals(ProgressState.COMPLETE, ProgressWords.detect("Se instaló correctamente"))
        assertEquals(ProgressState.FAILED, ProgressWords.detect("No se pudo actualizar"))
        assertEquals(ProgressState.COMPLETE, ProgressWords.detect("Erfolgreich installiert"))
        assertEquals(ProgressState.FAILED, ProgressWords.detect("Installation fehlgeschlagen"))
        assertEquals(ProgressState.COMPLETE, ProgressWords.detect("Application installée"))
        assertEquals(ProgressState.FAILED, ProgressWords.detect("Impossible d’installer"))
        assertEquals(ProgressState.COMPLETE, ProgressWords.detect("Berhasil diinstal"))
        assertEquals(ProgressState.FAILED, ProgressWords.detect("Gagal memperbarui"))
        assertEquals(ProgressState.COMPLETE, ProgressWords.detect("ऐप इंस्टॉल हो गया"))
        assertEquals(ProgressState.FAILED, ProgressWords.detect("इंस्टॉल नहीं हो सका"))
        assertEquals(ProgressState.COMPLETE, ProgressWords.detect("সফলভাবে ইনস্টল হয়েছে"))
        assertEquals(ProgressState.FAILED, ProgressWords.detect("আপডেট করা যায়নি"))
        assertEquals(ProgressState.COMPLETE, ProgressWords.detect("安装成功"))
        assertEquals(ProgressState.FAILED, ProgressWords.detect("无法安装"))

        // Counter-examples must stay null
        for (nonStatus in listOf(
            "Recently updated",
            "Similar app already installed",
            "Not installed yet, call me",
            "update.zip",
        )) {
            assertNull("Expected null for: $nonStatus", ProgressWords.detect(nonStatus))
        }
    }
}
