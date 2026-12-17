package dev.hermeskotlin.core.voice

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ChineseScriptTest {

    @Test
    fun mandarinIsAskedForInTheScriptWanted() {
        assertEquals("zh-TW", chineseScriptLanguage("zh-CN", ChineseScript.Traditional))
        assertEquals("zh-CN", chineseScriptLanguage("zh-TW", ChineseScript.Simplified))
        assertEquals("zh-CN", chineseScriptLanguage("zh", ChineseScript.Simplified))
        assertEquals("zh-TW", chineseScriptLanguage("cmn-Hans-CN", ChineseScript.Traditional))
        assertEquals("zh-CN", chineseScriptLanguage("zh_TW", ChineseScript.Simplified))
    }

    @Test
    fun cantoneseAndOtherLanguagesStayAsTheyAre() {
        assertEquals("zh-HK", chineseScriptLanguage("zh-HK", ChineseScript.Simplified))
        assertEquals("yue-Hant-HK", chineseScriptLanguage("yue-Hant-HK", ChineseScript.Simplified))
        assertEquals("zh-MO", chineseScriptLanguage("zh-MO", ChineseScript.Simplified))
        assertEquals("en-GB", chineseScriptLanguage("en-GB", ChineseScript.Traditional))
        assertEquals(null, chineseScriptLanguage(null, ChineseScript.Traditional))
        assertEquals("zh-CN", chineseScriptLanguage("zh-CN", ChineseScript.AsSpoken))
    }

    @Test
    fun onlyTextWithHanCharactersIsConverted() {
        assertTrue(containsHan("Remind me 明天"))
        assertTrue(containsHan("㐀"))
        assertFalse(containsHan("Remind me tomorrow"))
        val asked = mutableListOf<Pair<String, Boolean>>()
        val fake = { text: String, toTraditional: Boolean -> asked += text to toTraditional; if (toTraditional) "說話" else "说话" }
        assertEquals("說話", chineseScriptOf("说话", ChineseScript.Traditional, fake))
        assertEquals("说话", chineseScriptOf("說話", ChineseScript.Simplified, fake))
        assertEquals("hello", chineseScriptOf("hello", ChineseScript.Simplified, fake))
        assertEquals("說話", chineseScriptOf("說話", ChineseScript.AsSpoken, fake))
        assertEquals(listOf("说话" to true, "說話" to false), asked)
    }

    @Test
    fun withoutAConverterTheWordsStayAsHeard() {
        assertEquals("說話", chineseScriptOf("說話", ChineseScript.Simplified) { _, _ -> null })
    }
}
