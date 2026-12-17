package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.wearlink.SpokenPhrase
import kotlin.test.Test
import kotlin.test.assertEquals

class KokoroRunsTest {
    @Test
    fun englishAndMandarinGoToKokoroTheRestToThePhone() {
        val phrases = listOf(
            SpokenPhrase("Hi.", "en"),
            SpokenPhrase("你好。", "zh"),
            SpokenPhrase("Hallo.", "de"),
            SpokenPhrase("Tschüss.", "de"),
            SpokenPhrase("Bye.", null),
        )
        assertEquals(
            listOf(true to listOf(phrases[0], phrases[1]), false to listOf(phrases[2], phrases[3]), true to listOf(phrases[4])),
            kokoroRuns(phrases),
        )
        assertEquals(emptyList(), kokoroRuns(emptyList()))
    }
}
