package io.github.girafic.viewerforpenpot.model

/**
 * A language Penpot's account picker offers: its account `lang` code (underscored, `pt_br`)
 * and the BCP 47 tag the app's own strings use (`pt-BR`).
 */
data class PenpotLanguage(val penpotCode: String, val tag: String, val nativeName: String) {
    companion object {
        /** All 34 languages of Penpot's account picker, in its order. */
        val all = listOf(
            PenpotLanguage("en", "en", "English"),
            PenpotLanguage("es", "es", "Español"),
            PenpotLanguage("de", "de", "Deutsch"),
            PenpotLanguage("fr", "fr", "Français"),
            PenpotLanguage("pt_br", "pt-BR", "Português (Brasil)"),
            PenpotLanguage("ru", "ru", "Русский"),
            PenpotLanguage("ca", "ca", "Català"),
            PenpotLanguage("nl", "nl", "Nederlands"),
            PenpotLanguage("eu", "eu", "Euskara"),
            PenpotLanguage("fr_ca", "fr-CA", "Français (Canada)"),
            PenpotLanguage("gl", "gl", "Galego"),
            PenpotLanguage("ha", "ha", "Hausa"),
            PenpotLanguage("hr", "hr", "Hrvatski"),
            PenpotLanguage("it", "it", "Italiano"),
            PenpotLanguage("nb_no", "nb", "Norsk Bokmål"),
            PenpotLanguage("pl", "pl", "Polski"),
            PenpotLanguage("pt_pt", "pt-PT", "Português (Portugal)"),
            PenpotLanguage("id", "id", "Bahasa Indonesia"),
            PenpotLanguage("ro", "ro", "Română"),
            PenpotLanguage("tr", "tr", "Türkçe"),
            PenpotLanguage("el", "el", "Ελληνικά"),
            PenpotLanguage("uk", "uk", "Українська"),
            PenpotLanguage("cs", "cs", "Čeština"),
            PenpotLanguage("lv", "lv", "Latviešu"),
            PenpotLanguage("sr", "sr", "Српски"),
            PenpotLanguage("fo", "fo", "Føroyskt"),
            PenpotLanguage("ko", "ko", "한국어"),
            PenpotLanguage("he", "he", "עברית"),
            PenpotLanguage("hi", "hi", "हिन्दी"),
            PenpotLanguage("ar", "ar", "العربية"),
            PenpotLanguage("fa", "fa", "فارسی"),
            PenpotLanguage("ja_jp", "ja", "日本語"),
            PenpotLanguage("zh_cn", "zh-Hans", "简体中文"),
            PenpotLanguage("zh_hant", "zh-Hant", "繁體中文"),
        )
    }
}
