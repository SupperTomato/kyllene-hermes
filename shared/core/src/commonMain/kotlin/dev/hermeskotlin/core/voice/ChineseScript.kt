package dev.hermeskotlin.core.voice

import kotlinx.serialization.Serializable

/** The written script Chinese dictation comes out in (Settings › Voice › Chinese script). */
@Serializable
enum class ChineseScript {
    /** As the recognizer writes it. */
    AsSpoken,
    Simplified,
    Traditional,
}

/**
 * The language a recognizer listens for, given the dictation language [language] (a BCP 47 tag; null: the device's own)
 * and [script]: Mandarin asked for as zh-CN (Simplified) or zh-TW (Traditional), so it writes the script wanted from
 * the start. Cantonese (yue, zh-HK, zh-MO) stays as it is, since it's another language rather than another script, and
 * so does everything else.
 */
fun chineseScriptLanguage(language: String?, script: ChineseScript): String? {
    if (script == ChineseScript.AsSpoken || language == null) return language
    val parts = language.replace('_', '-').lowercase().split('-')
    if (parts.first() == "yue" || "hk" in parts || "mo" in parts) return language
    if (parts.first() != "zh" && parts.first() != "cmn") return language
    return if (script == ChineseScript.Simplified) "zh-CN" else "zh-TW"
}

/** Whether [text] has any Han characters (CJK ideographs) to convert. */
fun containsHan(text: String): Boolean = text.any { c ->
    c in '\u4E00'..'\u9FFF' || c in '\u3400'..'\u4DBF' || c in '\uF900'..'\uFAFF' || c.isHighSurrogate()
}

/**
 * [text] in [script], by [convert] (the platform's own Traditional↔Simplified conversion; true: to Traditional). As it
 * was when [script] keeps it as spoken, it has no Han characters, or the platform can't convert.
 */
fun chineseScriptOf(text: String, script: ChineseScript, convert: (String, Boolean) -> String? = ::platformChineseConvert): String {
    if (script == ChineseScript.AsSpoken || !containsHan(text)) return text
    return convert(text, script == ChineseScript.Traditional)?.takeIf { it.isNotBlank() } ?: text
}

/**
 * The platform's Traditional↔Simplified conversion of [text] (to Traditional when [toTraditional]): Android's ICU
 * Transliterator (Android 10 and later), ICU4J on a desktop that has it. Null where there's none.
 */
expect fun platformChineseConvert(text: String, toTraditional: Boolean): String?
