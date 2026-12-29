package io.github.leekin2.xhyperisland.xposed.message

enum class ProgressState {
    DOWNLOADING,
    UPLOADING,
    COMPLETE,
    PAUSED,
    WAITING,
    FAILED,
}

/**
 * Detects transfer state from short notification status text across 13 languages without relying
 * on English/Chinese substrings that collide with filenames or chat messages.
 */
object ProgressWords {

    const val MAX_STATUS_LENGTH = 60
    private const val MAX_SCAN_LENGTH = 300

    private val FILE_EXTENSION_REGEX = Regex("""\.[\p{L}\p{N}]{2,5}$""")
    private val MULTI_SPACE_REGEX = Regex("""\s++""")

    private const val ARABIC_SIZE_UNITS =
        "[كمغجت]\\.?+\\s?+ب|(?:كيلو|ميغا|ميجا|غيغا|جيجا|کیلو|مگا|گیگا)?+\\s?+(?:بايت|بایت)"

    // The patterns below read folded text: small letters, plain digits, no direction marks.
    private val SIZE_RATIO_REGEX = Regex(
        """(?<!\d)\d{1,12}+(?:[.,]\d{1,12}+)?+\s*+(?:[kmgt]i?b|bayt|b|ko|mo|go|to|o|[кмгт]?б|$ARABIC_SIZE_UNITS)\s*+/\s*+\d{1,12}+(?:[.,]\d{1,12}+)?+\s*+(?:[kmgt]i?b|bayt|b|ko|mo|go|to|o|[кмгт]?б|$ARABIC_SIZE_UNITS)""",
        RegexOption.IGNORE_CASE,
    )
    private val SPEED_REGEX = Regex(
        """(?<!\d)\d{1,12}+(?:[.,]\d{1,12}+)?+\s*+(?:(?:[kmgt]i?b|bayt|b|ko|mo|go|[кмгт]?б|m|$ARABIC_SIZE_UNITS)\s*+/\s*+(?:sec|sn|sek|s|сек|с|秒|ث)|[kmg]bps|兆字节/秒|兆/秒)""",
        RegexOption.IGNORE_CASE,
    )
    private val PERCENT_REGEX = Regex("""(?:\d{1,3}\s*+%|%\s*+\d{1,3})""")
    private val TIME_LEFT_REGEX = Regex(
        """(?:(?<!\d)\d{1,12}+\s*+(?:hrs|hr|h|mins|min|m|secs|sec|s|saat|sa|dakika|dk|sn|ч|мин|сек|時間|時|分|秒|س|د|ث|Std|Min|Sek|j|mnt|dtk|घं|मि|से)\s*+(?:left|remaining|kald[ıi]|осталось|متبقي|残り|restantes?+|verbleibend|restant|rimast[ioa]|tersisa|बाकी|剩余|还有)|(?:remaining|осталось|متبقي|残り|剩余时间|剩余|还有)\s*+\d{1,12}+)""",
        RegexOption.IGNORE_CASE,
    )

    private val NOISE_EXTRA_WORDS = listOf(
        "connecting", "preparing", "remaining",
        "bağlanıyor", "hazırlanıyor", "kaldı",
        "подключение", "подготовка", "осталось",
        "جاري الاتصال", "جاري التحضير", "متبقي",
        "接続中", "準備中", "残り",
        "conectando", "preparando", "restante",
        "verbinden", "wird vorbereitet", "verbleibend",
        "connexion", "préparation", "restant",
        "connessione", "preparazione", "rimanente",
        "menghubungkan", "menyiapkan", "tersisa",
        "कनेक्ट हो रहा", "तैयारी", "बाकी",
        "সংযোগ হচ্ছে", "প্রস্তুত হচ্ছে", "বাকি",
        "连接中", "准备中", "获取中", "准备下载", "开始下载", "剩余时间",
    ).map(::fold)

    // Phrases match as complete text, at the start/end, or (for FAILED) anywhere in a short status.
    private val FAILED_PHRASES = listOf(
        // English
        "download failed", "upload failed", "failed to download", "failed to upload",
        "download error", "upload error", "download unsuccessful", "upload unsuccessful",
        "not complete", "not completed", "not finished", "not downloaded", "not uploaded",
        "couldn't download", "could not download", "cannot download", "unable to download",
        "couldn't upload", "could not upload", "cannot upload", "unable to upload",
        "couldn't install", "could not install", "can't install", "cannot install",
        "failed to install", "install failed", "installation failed",
        "couldn't update", "could not update", "can't update", "cannot update",
        "failed to update", "update failed",
        // Turkish
        "indirme başarısız", "yükleme başarısız", "indirme hatası", "yükleme hatası",
        "indirme tamamlanamadı", "yükleme tamamlanamadı", "tamamlanamadı",
        "indirilemedi", "yüklenemedi", "yüklenemiyor", "indirme iptal",
        "güncellenemedi", "güncellenemiyor", "kurulum başarısız", "güncelleme başarısız",
        // Russian
        "ошибка загрузки", "ошибка скачивания", "ошибка отправки",
        "не удалось загрузить", "не удалось скачать", "не удалось отправить",
        "загрузка не удалась", "загрузка не завершена", "сбой загрузки",
        "не удалось установить", "не удается установить", "не удаётся установить", "ошибка установки",
        "не удалось обновить", "не удается обновить", "не удаётся обновить", "ошибка обновления",
        // Arabic
        "فشل التنزيل", "فشل التحميل", "فشل الرفع", "خطأ في التنزيل", "تعذر التنزيل",
        "لم يكتمل التنزيل", "لم يكتمل",
        "تعذر التثبيت", "تعذر تثبيت", "فشل التثبيت", "لا يمكن تثبيت",
        "تعذر التحديث", "تعذر تحديث", "فشل التحديث", "لا يمكن تحديث",
        // Japanese
        "ダウンロードに失敗", "ダウンロード失敗", "ダウンロードエラー", "ダウンロードできませんでした",
        "アップロードに失敗", "アップロード失敗", "完了できませんでした",
        "インストールできませんでした", "インストールできません", "インストールに失敗", "インストール失敗",
        "アップデートできませんでした", "アップデートできません", "アップデートに失敗",
        "更新できませんでした", "更新に失敗",
        // Portuguese
        "falha no download", "falha ao baixar", "erro no download", "falha no envio",
        "não foi possível baixar", "não concluído", "download não concluído", "download falhou",
        "não foi possível instalar", "não é possível instalar", "falha ao instalar", "falha na instalação", "erro ao instalar",
        "não foi possível atualizar", "não é possível atualizar", "falha ao atualizar", "erro ao atualizar",
        // Spanish
        "error al descargar", "error de descarga", "descarga fallida", "no se pudo descargar",
        "error al subir", "no completado", "descarga no completada", "fallo en la descarga",
        "no se pudo instalar", "no se puede instalar", "error al instalar", "fallo al instalar",
        "no se pudo actualizar", "no se puede actualizar", "error al actualizar", "fallo al actualizar",
        // German
        "download fehlgeschlagen", "upload fehlgeschlagen", "herunterladen fehlgeschlagen",
        "fehler beim herunterladen", "nicht abgeschlossen", "konnte nicht heruntergeladen werden",
        "konnte nicht installiert werden", "kann nicht installiert werden", "installation fehlgeschlagen", "fehler beim installieren",
        "konnte nicht aktualisiert werden", "kann nicht aktualisiert werden", "aktualisierung fehlgeschlagen", "fehler beim aktualisieren",
        // French
        "échec du téléchargement", "téléchargement échoué", "erreur de téléchargement",
        "échec du téléversement", "impossible de télécharger", "non terminé", "téléchargement non terminé",
        "impossible d'installer", "échec de l'installation", "erreur d'installation",
        "impossible de mettre à jour", "échec de la mise à jour", "erreur de mise à jour",
        // Italian
        "download non riuscito", "errore di download", "caricamento non riuscito",
        "impossibile scaricare", "non completato", "download fallito",
        "impossibile installare", "installazione non riuscita",
        "impossibile aggiornare", "aggiornamento non riuscito",
        // Indonesian
        "gagal mengunduh", "unduhan gagal", "gagal mengunggah", "kesalahan unduhan",
        "tidak dapat mengunduh", "tidak selesai", "unduhan tidak selesai",
        "tidak dapat menginstal", "gagal menginstal", "gagal diinstal",
        "tidak dapat mengupdate", "tidak dapat memperbarui", "gagal mengupdate", "gagal memperbarui",
        // Hindi
        "डाउनलोड विफल", "डाउनलोड असफल", "डाउनलोड त्रुटि", "अपलोड विफल",
        "डाउनलोड नहीं हो सका", "पूरा नहीं हुआ",
        "इंस्टॉल नहीं हो सका", "इंस्टॉल नहीं किया जा सका", "इंस्टॉल करने में विफल", "इंस्टॉल विफल",
        "अपडेट नहीं हो सका", "अपडेट नहीं किया जा सका", "अपडेट करने में विफल", "अपडेट विफल",
        // Bengali
        "ডাউনলোড ব্যর্থ", "ডাউনলোড ব্যর্থ হয়েছে", "ডাউনলোড ব্যর্থ হয়েছে", "আপলোড ব্যর্থ",
        "ডাউনলোড ত্রুটি", "ডাউনলোড করা যায়নি", "ডাউনলোড করা যায়নি", "সম্পন্ন হয়নি", "সম্পন্ন হয়নি",
        "ইনস্টল করা যায়নি", "ইনস্টল করা যায়নি", "ইনস্টল ব্যর্থ",
        "আপডেট করা যায়নি", "আপডেট করা যায়নি", "আপডেট ব্যর্থ",
        // Chinese
        "下载失败", "下载错误", "下载出错", "上传失败", "上传错误", "无法下载", "未能下载", "未完成",
        "安装失败", "无法安装", "未能安装", "更新失败", "无法更新", "未能更新",
    ).map(::fold)

    // Phrases that only indicate failure as complete text or at the end (avoids "Not installed yet, call me").
    private val FAILED_SUFFIX_PHRASES = listOf(
        "not installed", "not updated",
        "не установлено", "не обновлено",
        "لم يتم التثبيت", "لم يتم التحديث",
        "não instalado", "não atualizado",
        "no instalado", "no instalada", "no actualizado", "no actualizada",
        "nicht installiert", "nicht aktualisiert",
        "non installée", "non installé", "non mis à jour",
        "non installata", "non installato",
        "tidak terinstal", "tidak diinstal",
        "ইনস্টল হয়নি", "ইনস্টল হয়নি", "আপডেট হয়নি", "আপডেট হয়নি",
        "未安装", "未更新",
    ).map(::fold)

    private val FAILED_EDGE_WORDS = listOf(
        "failed", "error", "unsuccessful",
        "başarısız", "hata", "hatalı",
        "ошибка", "сбой",
        "فشل", "خطأ",
        "失敗", "エラー",
        "falha", "falhou", "erro",
        "fallido", "fallida", "falló",
        "fehlgeschlagen", "fehler",
        "échec", "échoué", "erreur",
        "fallito", "errore",
        "gagal", "kesalahan",
        "विफल", "असफल", "त्रुटि",
        "ব্যর্থ", "ত্রুটি",
        "失败", "出错", "错误",
    ).map(::fold)

    private val PAUSED_PHRASES = listOf(
        "download paused", "upload paused", "paused by", "paused in",
        "indirme duraklatıldı", "yükleme duraklatıldı",
        "загрузка приостановлена", "скачивание приостановлено", "на паузе",
        "تم إيقاف التنزيل مؤقتا", "تم الإيقاف المؤقت", "متوقف مؤقتا", "إيقاف مؤقت",
        "ダウンロード一時停止", "一時停止中", "一時停止",
        "download pausado", "envio pausado", "em pausa",
        "descarga pausada", "descarga en pausa", "en pausa",
        "download pausiert", "download angehalten",
        "téléchargement en pause", "mis en pause", "en pause",
        "download in pausa", "in pausa",
        "unduhan dijeda", "dihentikan sementara",
        "डाउनलोड रोका गया", "रोका गया", "रुका हुआ",
        "ডাউনলোড বিরতিতে", "বিরতিতে আছে", "সাময়িকভাবে থামানো হয়েছে", "সাময়িকভাবে থামানো হয়েছে",
        "下载已暂停", "已暂停", "暂停中",
    ).map(::fold)

    private val PAUSED_EDGE_WORDS = listOf(
        "paused",
        "duraklatıldı", "duraklatılmış",
        "приостановлено", "пауза",
        "موقوف",
        "一時停止",
        "pausado", "pausada",
        "pausiert", "angehalten",
        "suspendu",
        "sospeso",
        "dijeda", "jeda",
        "বিরতিতে", "থামানো",
        "暂停",
    ).map(::fold)

    private val WAITING_PHRASES = listOf(
        "waiting for", "waiting to", "queued for", "download queued", "download pending", "preparing download",
        "sıraya alındı", "wi-fi bekleniyor", "ağ bekleniyor", "bağlantı bekleniyor", "sırada bekliyor", "indirme bekleniyor",
        "ожидание сети", "ожидание wi-fi", "в очереди", "подготовка к загрузке",
        "في انتظار", "قيد الانتظار", "في قائمة الانتظار",
        "待機中", "ダウンロード待機中", "wi-fi待機中", "順番待ち",
        "aguardando wi-fi", "aguardando rede", "na fila", "download na fila",
        "esperando wi-fi", "esperando red", "en cola", "descarga en cola",
        "wartet auf", "in warteschlange", "wird vorbereitet",
        "en attente", "en file", "mise en file",
        "in attesa", "in coda",
        "menunggu wi-fi", "menunggu jaringan", "dalam antrean", "dalam antrian",
        "प्रतीक्षा में", "कतार में", "वाई-फाई की प्रतीक्षा",
        "অপেক্ষা করছে", "অপেক্ষায় আছে", "অপেক্ষায় আছে", "সারিতে আছে", "wi-fi এর জন্য অপেক্ষা", "নেটওয়ার্কের জন্য অপেক্ষা",
        "等待下载", "等待中", "排队中", "队列中", "准备中", "等待网络", "等待wi-fi",
    ).map(::fold)

    private val WAITING_EDGE_WORDS = listOf(
        "waiting", "queued", "pending",
        "bekleniyor", "bekliyor", "sırada", "kuyrukta",
        "ожидание",
        "بانتظار",
        "待機",
        "aguardando", "pendente",
        "esperando", "pendiente",
        "wartend", "wartet", "ausstehend",
        "attente",
        "attesa",
        "menunggu", "tertunda",
        "प्रतीक्षा",
        "অপেক্ষমাণ", "সারিবদ্ধ",
        "等待", "排队", "队列",
    ).map(::fold)

    private val COMPLETE_PHRASES = listOf(
        "download complete", "download completed", "download finished", "download successful",
        "upload complete", "upload completed", "upload finished",
        "successfully downloaded", "successfully uploaded",
        "successfully installed", "successfully updated", "is installed", "app installed", "app updated",
        "installation complete", "update complete",
        "indirme tamamlandı", "indirme bitti", "yükleme tamamlandı", "başarıyla indirildi",
        "başarıyla yüklendi", "başarıyla güncellendi", "yükleme başarılı", "güncelleme başarılı",
        "uygulama yüklendi", "uygulama güncellendi",
        "загрузка завершена", "скачивание завершено", "отправка завершена", "успешно загружено",
        "успешно установлено", "успешно обновлено", "приложение установлено", "приложение обновлено",
        "установка завершена", "обновление завершено",
        "اكتمل التنزيل", "تم التنزيل", "اكتمل التحميل", "تم الرفع", "اكتمل الرفع",
        "تم التثبيت بنجاح", "تم التحديث بنجاح", "تم تثبيت التطبيق", "تم تحديث التطبيق", "اكتمل التثبيت", "تم التثبيت", "تم التحديث",
        "ダウンロード完了", "ダウンロードが完了しました", "完了しました", "アップロード完了",
        "インストールしました", "インストールが完了", "インストール完了", "アップデートしました", "アップデートが完了", "更新しました", "更新完了",
        "download concluído", "download completo", "baixado com sucesso", "envio concluído",
        "instalado com sucesso", "atualizado com sucesso", "app instalado", "app atualizado",
        "aplicativo instalado", "aplicativo atualizado", "instalação concluída", "atualização concluída",
        "descarga completada", "descarga completa", "descarga finalizada", "descargado",
        "se instaló correctamente", "instalado correctamente", "instalada correctamente",
        "se actualizó correctamente", "actualizado correctamente", "actualizada correctamente",
        "app instalada", "aplicación instalada", "app actualizada", "aplicación actualizada", "instalación completada",
        "download abgeschlossen", "download fertig", "erfolgreich heruntergeladen", "upload abgeschlossen",
        "erfolgreich installiert", "erfolgreich aktualisiert", "app installiert", "app aktualisiert",
        "wurde installiert", "wurde aktualisiert", "installation abgeschlossen",
        "téléchargement terminé", "téléchargement réussi", "téléversement terminé",
        "installée avec succès", "installé avec succès", "mise à jour réussie", "mis à jour avec succès",
        "application installée", "appli installée", "application mise à jour", "installation terminée",
        "download completato", "download terminato", "caricamento completato",
        "installazione riuscita", "aggiornamento riuscito", "app installata", "app aggiornata",
        "unduhan selesai", "berhasil diunduh", "unggahan selesai",
        "berhasil diinstal", "berhasil diupdate", "berhasil diperbarui",
        "aplikasi terinstal", "aplikasi diinstal", "aplikasi diperbarui", "penginstalan selesai",
        "डाउनलोड पूरा", "डाउनलोड पूर्ण", "डाउनलोड हो गया", "अपलोड पूरा",
        "सफलतापूर्वक इंस्टॉल हो गया", "सफलतापूर्वक इंस्टॉल किया गया", "इंस्टॉल हो गया",
        "सफलतापूर्वक अपडेट हो गया", "अपडेट हो गया", "ऐप इंस्टॉल हो गया", "ऐप अपडेट हो गया",
        "ডাউনলোড সম্পন্ন", "ডাউনলোড সম্পূর্ণ", "ডাউনলোড শেষ", "সফলভাবে ডাউনলোড হয়েছে", "সফলভাবে ডাউনলোড হয়েছে", "আপলোড সম্পন্ন",
        "সফলভাবে ইনস্টল হয়েছে", "সফলভাবে ইনস্টল হয়েছে", "সফলভাবে আপডেট হয়েছে", "সফলভাবে আপডেট হয়েছে",
        "অ্যাপ ইনস্টল হয়েছে", "অ্যাপ ইনস্টল হয়েছে", "অ্যাপ আপডেট হয়েছে", "অ্যাপ আপডেট হয়েছে", "ইনস্টল সম্পন্ন", "আপডেট সম্পন্ন",
        "下载完成", "完成下载", "下载成功", "已下载", "上传完成", "上传成功", "已完成",
        "安装成功", "已安装", "安装完成", "更新成功", "已更新", "更新完成",
    ).map(::fold)

    private val COMPLETE_EDGE_WORDS = listOf(
        "complete", "completed", "finished", "done", "downloaded", "uploaded",
        "tamamlandı", "bitti", "indirildi", "yüklendi",
        "завершено", "завершена", "готово", "скачано", "загружено",
        "اكتمل", "مكتمل", "تم",
        "完了",
        "concluído", "concluido", "finalizado", "baixado",
        "completado", "completada", "terminado",
        "abgeschlossen", "fertig", "heruntergeladen",
        "terminé", "termine", "téléchargé",
        "completato", "terminato", "scaricato",
        "selesai", "diunduh",
        "पूर्ण", "पूरा",
        "সম্পন্ন", "সম্পূর্ণ",
        "完成", "成功",
    ).map(::fold)

    // Continuous action words may lead directly into a filename ("Downloading file.zip").
    private val UPLOADING_LEADING = listOf(
        "uploading",
        "yükleniyor",
        "отправка", "выгрузка",
        "جاري الرفع", "جار الرفع",
        "アップロード中", "アップロードしています",
        "enviando", "fazendo upload", "carregando",
        "subiendo", "cargando",
        "wird hochgeladen", "hochladen",
        "téléversement", "mise en ligne", "envoi en cours",
        "caricamento in corso",
        "mengunggah",
        "अपलोड हो रहा", "अपलोड किया जा रहा",
        "আপলোড হচ্ছে", "আপলোড করা হচ্ছে",
        "正在上传", "上传中",
    ).map(::fold)

    private val UPLOADING_EDGE_WORDS = listOf(
        "uploading",
        "yükleniyor",
        "отправка", "выгрузка",
        "الرفع",
        "アップロード",
        "enviando",
        "subiendo",
        "hochladen",
        "téléversement",
        "mengunggah",
        "अपलोड",
        "আপলোড হচ্ছে",
        "上传",
    ).map(::fold)

    private val DOWNLOADING_LEADING = listOf(
        "downloading",
        "indiriliyor",
        "скачивание", "скачивается", "загрузка", "загружается",
        "جاري التنزيل", "جار التنزيل", "جاري التحميل", "جار التحميل",
        "ダウンロード中", "ダウンロードしています",
        "baixando", "fazendo download", "transferindo",
        "descargando",
        "wird heruntergeladen", "herunterladen",
        "téléchargement en cours", "téléchargement",
        "scaricamento in corso", "scaricamento", "download in corso",
        "mengunduh",
        "डाउनलोड हो रहा", "डाउनलोड किया जा रहा",
        "ডাউনলোড হচ্ছে", "ডাউনলোড করা হচ্ছে",
        "正在下载", "下载中",
    ).map(::fold)

    private val DOWNLOADING_EDGE_WORDS = listOf(
        "downloading",
        "indiriliyor",
        "скачивание", "скачивается", "загрузка", "загружается",
        "التنزيل",
        "ダウンロード",
        "baixando",
        "descargando",
        "herunterladen",
        "téléchargement",
        "scaricamento",
        "mengunduh",
        "डाउनलोड",
        "ডাউনলোড হচ্ছে",
        "下载",
    ).map(::fold)

    private val TRANSFER_PREFIXES = listOf(
        "正在下载", "下载中", "正在上传", "上传中", "下载", "上传",
        "downloading", "uploading", "download", "upload",
        "indiriliyor", "yükleniyor", "indirme", "yükleme",
        "скачивание", "загрузка", "отправка",
        "جاري التنزيل", "جارٍ التنزيل", "جاري التحميل", "جارٍ التحميل", "جاري الرفع", "جارٍ الرفع",
        "ダウンロード中", "アップロード中", "ダウンロード", "アップロード",
        "baixando", "enviando", "descargando", "subiendo",
        "wird heruntergeladen", "wird hochgeladen", "herunterladen", "hochladen",
        "téléchargement en cours", "téléchargement", "téléversement",
        "scaricamento in corso", "scaricamento", "caricamento in corso",
        "mengunduh", "mengunggah",
        "डाउनलोड हो रहा है", "अपलोड हो रहा है", "डाउनलोड", "अपलोड",
        "ডাউনলোড হচ্ছে", "আপলোড হচ্ছে", "ডাউনলোড", "আপলোড",
    ).sortedByDescending { it.length }

    private val TRANSFER_SUFFIXES = listOf(
        "下载中...", "下载中", "下载...", "下载",
        "上传中...", "上传中", "上传...", "上传",
        "downloading...", "downloading", "uploading...", "uploading", "download", "upload",
        "indiriliyor...", "indiriliyor", "yükleniyor...", "yükleniyor",
        "ダウンロード中...", "ダウンロード中", "アップロード中...", "アップロード中",
    ).sortedByDescending { it.length }

    fun detect(text: String): ProgressState? {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_STATUS_LENGTH) return null
        val folded = fold(trimmed)
        if (folded.isEmpty()) return null

        val core = stripDecorativeMetrics(folded)
        val looksLikeFile = FILE_EXTENSION_REGEX.containsMatchIn(folded)

        // Negation and failure always take precedence so "download not complete" never becomes COMPLETE.
        if (matchesAnyPhrase(folded, FAILED_PHRASES, anywhere = true) ||
            matchesSuffixPhrases(core, FAILED_SUFFIX_PHRASES) ||
            matchesEdgeWords(core, FAILED_EDGE_WORDS, allowLeadingSpace = false, looksLikeFile = looksLikeFile)
        ) {
            return ProgressState.FAILED
        }
        if (matchesAnyPhrase(folded, PAUSED_PHRASES, anywhere = !looksLikeFile) ||
            matchesEdgeWords(core, PAUSED_EDGE_WORDS, allowLeadingSpace = false, looksLikeFile = looksLikeFile)
        ) {
            return ProgressState.PAUSED
        }
        if (matchesAnyPhrase(folded, WAITING_PHRASES, anywhere = !looksLikeFile) ||
            matchesEdgeWords(core, WAITING_EDGE_WORDS, allowLeadingSpace = false, looksLikeFile = looksLikeFile)
        ) {
            return ProgressState.WAITING
        }
        if (matchesAnyPhrase(folded, COMPLETE_PHRASES, anywhere = !looksLikeFile) ||
            matchesEdgeWords(core, COMPLETE_EDGE_WORDS, allowLeadingSpace = false, looksLikeFile = looksLikeFile)
        ) {
            return ProgressState.COMPLETE
        }
        if (matchesAnyPhrase(folded, UPLOADING_LEADING, anywhere = false) ||
            matchesEdgeWords(core, UPLOADING_LEADING, allowLeadingSpace = true, looksLikeFile = looksLikeFile) ||
            matchesEdgeWords(core, UPLOADING_EDGE_WORDS, allowLeadingSpace = false, looksLikeFile = looksLikeFile)
        ) {
            return ProgressState.UPLOADING
        }
        if (matchesAnyPhrase(folded, DOWNLOADING_LEADING, anywhere = false) ||
            matchesEdgeWords(core, DOWNLOADING_LEADING, allowLeadingSpace = true, looksLikeFile = looksLikeFile) ||
            matchesEdgeWords(core, DOWNLOADING_EDGE_WORDS, allowLeadingSpace = false, looksLikeFile = looksLikeFile)
        ) {
            return ProgressState.DOWNLOADING
        }
        return null
    }

    fun isStatusNoise(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return false
        val bounded = trimmed.take(MAX_SCAN_LENGTH)
        val folded = fold(bounded)
        if (SIZE_RATIO_REGEX.containsMatchIn(folded) ||
            SPEED_REGEX.containsMatchIn(folded) ||
            PERCENT_REGEX.containsMatchIn(folded) ||
            TIME_LEFT_REGEX.containsMatchIn(folded)
        ) {
            return true
        }
        if (detect(bounded) != null) return true
        return trimmed.length <= MAX_STATUS_LENGTH && NOISE_EXTRA_WORDS.any { hasBoundedMatch(folded, it) >= 0 }
    }

    fun stripTransferPrefix(text: String): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return ""
        val folded = fold(trimmed)
        for (rawPrefix in TRANSFER_PREFIXES) {
            val prefixFolded = fold(rawPrefix)
            if (!folded.startsWith(prefixFolded)) continue
            if (!isCjk(prefixFolded) &&
                folded.length > prefixFolded.length &&
                isWordChar(folded[prefixFolded.length])
            ) {
                continue
            }
            val cut = mapFoldedEndToOriginal(trimmed, prefixFolded.length)
            return trimmed.substring(cut).trimStart(':', '：', ' ', '-', '–', '—', '·', '•', '|').trim()
        }
        return trimmed
    }

    fun stripTransferAffixes(text: String): String {
        var s = stripTransferPrefix(text)
        if (s.isEmpty()) return ""
        val folded = fold(s)
        for (rawSuffix in TRANSFER_SUFFIXES) {
            val suffixFolded = fold(rawSuffix)
            if (!folded.endsWith(suffixFolded)) continue
            val startIdx = folded.length - suffixFolded.length
            if (!isCjk(suffixFolded) && startIdx > 0 && isWordChar(folded[startIdx - 1])) {
                continue
            }
            val cut = mapFoldedEndToOriginal(s, startIdx)
            s = s.substring(0, cut).trimEnd(':', '：', ' ', '-', '–', '—', '·', '•', '|', '.').trim()
            break
        }
        return s
    }

    /**
     * Case-folds text with Turkish İ/ı and Arabic diacritics handled uniformly so upper/lower
     * Turkish status text matches without locale dependence. Digits and percent signs of other
     * scripts become plain ones; the invisible direction marks around them are left out.
     */
    internal fun fold(text: String): String {
        val sb = StringBuilder(text.length)
        var lastWasSpace = false
        for (ch in text) {
            if (isLeftOut(ch)) continue
            if (Character.isWhitespace(ch) || ch == '\u00A0') {
                if (sb.isNotEmpty() && !lastWasSpace) {
                    sb.append(' ')
                    lastWasSpace = true
                }
                continue
            }
            lastWasSpace = false
            val mapped = when (ch) {
                '\u0130', '\u0131', 'I' -> 'i'
                '\u2019', '\u2018', '\u02BC' -> '\''
                '\u066A', '\uFF05' -> '%'
                '\u066B' -> '.'
                '\u066C' -> ','
                else -> if (Character.isDigit(ch)) '0' + Character.digit(ch, 10) else ch.lowercaseChar()
            }
            sb.append(mapped)
        }
        if (sb.isNotEmpty() && sb[sb.length - 1] == ' ') {
            sb.setLength(sb.length - 1)
        }
        return sb.toString()
    }

    private fun stripDecorativeMetrics(folded: String): String {
        var s = folded
            .replace(PERCENT_REGEX, " ")
            .replace(SIZE_RATIO_REGEX, " ")
            .replace(SPEED_REGEX, " ")
        s = s.trim { it.isWhitespace() || it in ".,!…·•|-–—:：()[]" }
        return s.replace(MULTI_SPACE_REGEX, " ")
    }

    private fun matchesSuffixPhrases(core: String, phrases: List<String>): Boolean {
        if (core.isEmpty()) return false
        for (phrase in phrases) {
            if (core == phrase) return true
            if (!core.endsWith(phrase)) continue
            val startIdx = core.length - phrase.length
            if (startIdx == 0 || isCjk(phrase) || !isWordChar(core[startIdx - 1])) return true
        }
        return false
    }

    private fun matchesAnyPhrase(folded: String, phrases: List<String>, anywhere: Boolean): Boolean {
        for (phrase in phrases) {
            val idx = hasBoundedMatch(folded, phrase)
            if (idx < 0) continue
            if (anywhere) return true
            if (isAtEdge(folded, idx, idx + phrase.length)) return true
        }
        return false
    }

    private fun matchesEdgeWords(
        core: String,
        words: List<String>,
        allowLeadingSpace: Boolean,
        looksLikeFile: Boolean,
    ): Boolean {
        if (core.isEmpty()) return false
        for (word in words) {
            if (core == word) return true
            val cjk = isCjk(word)
            // Start of status text
            if (core.startsWith(word)) {
                val rest = core.substring(word.length)
                if (rest.isEmpty()) return true
                val firstAfter = rest[0]
                if (!cjk && isWordChar(firstAfter)) continue
                val restTrimmed = rest.trimStart()
                if (restTrimmed.isEmpty() || restTrimmed.all { it in ".,!…·•-–—" }) return true
                // "Paused: movie.mp4" is a status, "Complete - Season 1.mkv" is a name.
                val separators = if (looksLikeFile && !allowLeadingSpace) ":：" else ":：-–—·•|"
                if (restTrimmed[0] in separators) return true
                if (allowLeadingSpace && (firstAfter == ' ' || cjk)) {
                    return true
                }
            }
            // End of status text (not inside a filename extension)
            if (!looksLikeFile && core.endsWith(word)) {
                val startIdx = core.length - word.length
                if (startIdx == 0) return true
                val before = core[startIdx - 1]
                if (cjk || !isWordChar(before)) return true
            }
        }
        return false
    }

    private fun isAtEdge(text: String, start: Int, end: Int): Boolean {
        val before = text.substring(0, start).trim { it.isWhitespace() || it in ".,!…·•|-–—:：()[]" }
        val after = text.substring(end).trim { it.isWhitespace() || it in ".,!…·•|-–—:：()[]" }
        if (before.isEmpty() || after.isEmpty()) return true
        return false
    }

    private fun hasBoundedMatch(text: String, needle: String): Int {
        if (needle.isEmpty()) return -1
        val cjk = isCjk(needle)
        var from = 0
        while (from <= text.length - needle.length) {
            val idx = text.indexOf(needle, from)
            if (idx < 0) return -1
            if (cjk) return idx
            val leftOk = idx == 0 || !isWordChar(text[idx - 1])
            val end = idx + needle.length
            val rightOk = end == text.length || !isWordChar(text[end])
            if (leftOk && rightOk) return idx
            from = idx + 1
        }
        return -1
    }

    private fun isWordChar(c: Char): Boolean {
        if (Character.isLetterOrDigit(c)) return true
        val type = Character.getType(c)
        return type == Character.NON_SPACING_MARK.toInt() ||
            type == Character.COMBINING_SPACING_MARK.toInt()
    }

    private fun isCjk(s: String): Boolean = s.any { ch ->
        ch in '\u3040'..'\u30FF' || ch in '\u3400'..'\u9FFF' || ch in '\uF900'..'\uFAFF'
    }

    private fun isLeftOut(ch: Char): Boolean =
        ch == '\u0307' || ch == '\u0640' || ch in '\u064B'..'\u065F' || ch == '\u0670' ||
            ch == '\u061C' || ch in '\u200B'..'\u200F' || ch in '\u202A'..'\u202E' || ch in '\u2066'..'\u2069'

    private fun mapFoldedEndToOriginal(original: String, foldedLen: Int): Int {
        var f = 0
        var lastWasSpace = false
        var started = false
        for (i in original.indices) {
            if (f >= foldedLen) return i
            val ch = original[i]
            if (isLeftOut(ch)) continue
            if (Character.isWhitespace(ch) || ch == '\u00A0') {
                if (started && !lastWasSpace) {
                    f++
                    lastWasSpace = true
                }
                continue
            }
            started = true
            lastWasSpace = false
            f++
        }
        return original.length
    }
}
