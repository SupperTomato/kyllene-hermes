package dev.hermeskotlin.ui.voice

import java.util.Locale

internal actual fun voiceOutput3LanguageName(code: String): String =
    Locale.forLanguageTag(code).let { it.getDisplayLanguage(Locale.getDefault()).replaceFirstChar { c -> c.titlecase(Locale.getDefault()) } }.ifBlank { code }
