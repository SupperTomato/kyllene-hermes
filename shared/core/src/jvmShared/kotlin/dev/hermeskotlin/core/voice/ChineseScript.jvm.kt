package dev.hermeskotlin.core.voice

import java.lang.reflect.Method

/**
 * ICU's Traditional↔Simplified transliterators, found at run time: Android's own (`android.icu`, Android 10 and later),
 * else ICU4J where a desktop has it on its class path. Looked up once; none (an older phone, a desktop without ICU4J,
 * a test's stub Android) converts nothing.
 */
private object IcuTransliterators {
    private class Icu(val getInstance: Method, val transliterate: Method)

    private val icu: Icu? by lazy {
        listOf("android.icu.text.Transliterator", "com.ibm.icu.text.Transliterator").firstNotNullOfOrNull { name ->
            runCatching {
                val type = Class.forName(name)
                val icu = Icu(type.getMethod("getInstance", String::class.java), type.getMethod("transliterate", String::class.java))
                // A stub (a host test's android.jar) throws here; a real one answers.
                icu.transliterate.invoke(icu.getInstance.invoke(null, TO_SIMPLIFIED), "測") as String
                icu
            }.getOrNull()
        }
    }

    private val instances = mutableMapOf<String, Any?>()

    @Synchronized
    fun convert(text: String, id: String): String? {
        val icu = icu ?: return null
        val instance = instances.getOrPut(id) { runCatching { icu.getInstance.invoke(null, id) }.getOrNull() } ?: return null
        return runCatching { icu.transliterate.invoke(instance, text) as String }.getOrNull()
    }

    const val TO_SIMPLIFIED = "Traditional-Simplified"
    const val TO_TRADITIONAL = "Simplified-Traditional"
}

actual fun platformChineseConvert(text: String, toTraditional: Boolean): String? =
    IcuTransliterators.convert(text, if (toTraditional) IcuTransliterators.TO_TRADITIONAL else IcuTransliterators.TO_SIMPLIFIED)
