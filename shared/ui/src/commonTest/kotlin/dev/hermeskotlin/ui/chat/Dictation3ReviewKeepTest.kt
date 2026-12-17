package dev.hermeskotlin.ui.chat

import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.Dictation3Settings
import dev.hermeskotlin.core.settings.InMemoryBlobFile
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import dev.hermeskotlin.core.voice.DictationReviewStore
import dev.hermeskotlin.ui.voice.Dictation3ReviewKeep
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class Dictation3ReviewKeepTest {
    private val store = DictationReviewStore({ InMemoryBlobFile() }, InMemoryKeyValueStore())

    @AfterTest fun tearDown() {
        Dictation3ReviewKeep.store = null
    }

    @Test
    fun keptOnlyWhenTheSettingIsOn() = runTest {
        Dictation3ReviewKeep.store = store
        Dictation3ReviewKeep.keep(dictation3TestWav(1_000), "audio/wav", "first", AppSettings())
        assertTrue(store.items.value.isEmpty())
        val on = AppSettings(dictation3 = Dictation3Settings(keepForReview = true))
        Dictation3ReviewKeep.keep(dictation3TestWav(1_000), "audio/wav", "   ", on)
        assertTrue(store.items.value.isEmpty())
        Dictation3ReviewKeep.keep(dictation3TestWav(2_000), "audio/wav", "second", on)
        val kept = store.items.value.single()
        assertEquals("second", kept.heard)
        assertEquals(2_000L, kept.millis)
    }
}
