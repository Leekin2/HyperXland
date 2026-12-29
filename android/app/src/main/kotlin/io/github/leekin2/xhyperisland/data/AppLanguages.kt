package io.github.leekin2.xhyperisland.data

/** The languages the app is translated into. `res/xml/locales_config.xml` lists the same ones. */
internal object AppLanguages {

    /** [name] is written in its own language and never translated. */
    data class Language(val tag: String, val name: String)

    const val PREF_KEY = "pref_locale"

    val all = listOf(
        Language("en", "English"),
        Language("tr", "Türkçe"),
        Language("zh", "中文"),
        Language("ar", "العربية"),
        Language("ja", "日本語"),
        Language("pt-BR", "Português (Brasil)"),
        Language("ru", "Русский"),
        Language("es", "Español"),
        Language("hi", "हिन्दी"),
        Language("bn", "বাংলা"),
        Language("id", "Bahasa Indonesia"),
        Language("de", "Deutsch"),
        Language("fr", "Français"),
    )

    /** The translation Android would pick for [tag], null when there is none and English is shown. */
    fun match(tag: String): Language? {
        val parts = tag.split('-', '_').filter(String::isNotBlank)
        val language = when (val code = parts.firstOrNull()?.lowercase()) {
            "in" -> "id"
            else -> code ?: return null
        }
        // Our Chinese is the simplified one; readers of the traditional script get English.
        if (language == "zh" && parts.drop(1).any { it.lowercase() in TRADITIONAL }) return null
        return all.firstOrNull { it.tag.substringBefore('-') == language }
    }

    private val TRADITIONAL = setOf("hant", "tw", "hk", "mo")
}
