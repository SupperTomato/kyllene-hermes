package dev.hermeskotlin.core.voice

/**
 * A language the phone's own speech recognizer can be told to listen for: its BCP 47 [tag], as the recognizer takes
 * it (`RecognizerIntent.EXTRA_LANGUAGE`), and its name in itself ([endonym]), which the picker shows untranslated
 * so anyone finds their own language whatever the app is in.
 */
data class DictationLanguage(val tag: String, val endonym: String)

/**
 * The languages Settings › Voice › Dictation language offers, in the picker's order. Without one picked, the
 * recognizer listens for the phone's own language, which is wrong for anyone who talks to Hermes in another one
 * (English on a phone set to Chinese comes out as Chinese). The gateway's speech-to-text doesn't use this: it has
 * the profile's own `stt.language`.
 */
val DictationLanguages: List<DictationLanguage> = listOf(
    DictationLanguage("en-US", "English (US)"),
    DictationLanguage("en-GB", "English (UK)"),
    DictationLanguage("zh-CN", "普通话（中国大陆）"),
    DictationLanguage("zh-TW", "國語（台灣）"),
    DictationLanguage("yue-Hant-HK", "粵語（香港）"),
    DictationLanguage("ja-JP", "日本語"),
    DictationLanguage("ko-KR", "한국어"),
    DictationLanguage("de-DE", "Deutsch"),
    DictationLanguage("fr-FR", "Français"),
    DictationLanguage("es-ES", "Español"),
    DictationLanguage("pt-BR", "Português (Brasil)"),
    DictationLanguage("hu-HU", "Magyar"),
)

/**
 * The listed language [tag] names, or null: for no tag (the phone's own language), and for a tag no longer listed,
 * which then listens for the phone's language too. Case and `_` for `-` don't matter.
 */
fun dictationLanguageFor(tag: String?): DictationLanguage? {
    val wanted = tag?.trim()?.replace('_', '-')?.takeIf { it.isNotEmpty() } ?: return null
    return DictationLanguages.firstOrNull { it.tag.equals(wanted, ignoreCase = true) }
}
