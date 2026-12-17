package dev.hermeskotlin.core.voice

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Spoken controls of the voice chat ("stop talking", "cancel that task") and the profile's own stop phrases. */
class VoiceControlPhrasesTest {

    @AfterTest
    fun builtInsAgain() = VoiceStopPhrases.configure(null)

    @Test
    fun stopTalkingAndCancelThatTaskCountOnlyAsAWholeUtterance() {
        assertEquals(VoiceControlPhrase.StopTalking, voiceControlPhrase("Stop talking."))
        assertEquals(VoiceControlPhrase.StopTalking, voiceControlPhrase("okay, be quiet please"))
        assertEquals(VoiceControlPhrase.StopTalking, voiceControlPhrase("That’s enough!"))
        assertEquals(VoiceControlPhrase.CancelTask, voiceControlPhrase("Cancel that task"))
        assertEquals(VoiceControlPhrase.CancelTask, voiceControlPhrase("Hermes, forget it."))
        // Part of a longer sentence: a request for Hermes.
        assertNull(voiceControlPhrase("stop talking about the weather and check my calendar"))
        assertNull(voiceControlPhrase("cancel that task on the build server tomorrow"))
        assertNull(voiceControlPhrase(""))
    }

    @Test
    fun theAppsOtherLanguagesHaveThemToo() {
        assertEquals(VoiceControlPhrase.StopTalking, voiceControlPhrase("Hör auf zu reden!"))
        assertEquals(VoiceControlPhrase.StopTalking, voiceControlPhrase("别说了。"))
        assertEquals(VoiceControlPhrase.CancelTask, voiceControlPhrase("Annule la tâche"))
        assertEquals(VoiceControlPhrase.CancelTask, voiceControlPhrase("取消任务"))
    }

    @Test
    fun theWordsThatEndTheChatStillDo() {
        // "Stop" and "cancel" end the chat; neither is a control that keeps it.
        assertNull(voiceControlPhrase("Stop."))
        assertNull(voiceControlPhrase("cancel"))
        assertTrue(isVoiceStopCommand("Stop."))
        assertFalse(isVoiceStopCommand("stop talking"))
    }

    @Test
    fun theProfilesStopPhrasesCountBesideTheBuiltInOnes() {
        assertFalse(isVoiceStopCommand("Отбой!"))
        VoiceStopPhrases.configure(listOf("Отбой", "  Fertig "))
        assertTrue(isVoiceStopCommand("Отбой!"))
        assertTrue(isVoiceStopCommand("hermes, fertig."))
        // The English ones still end it, and a longer sentence still doesn't.
        assertTrue(isVoiceStopCommand("goodbye"))
        assertFalse(isVoiceStopCommand("Отбой тревоги на сервере"))
    }

    @Test
    fun anEmptyListTurnsSpokenStopOff() {
        VoiceStopPhrases.configure(emptyList())
        assertFalse(isVoiceStopCommand("stop"))
        assertFalse(isVoiceStopCommand("goodbye"))
        VoiceStopPhrases.configure(null)
        assertTrue(isVoiceStopCommand("stop"))
    }

    private fun config(json: String) = Json.parseToJsonElement(json) as JsonObject

    @Test
    fun theProfilesVoiceSettingsAreReadAsHermesReadsThem() {
        val set = VoiceGatewaySettings.fromConfig(
            config("""{"voice":{"stop_phrases":["отбой", 7, null, "  "],"submit_mode":" Draft ","max_recording_seconds":45}}"""),
        )
        assertEquals(listOf("отбой", "7"), set.stopPhrases)
        assertFalse(set.submitDirect)
        assertEquals(45_000L, set.maxRecordingMs)

        // One string is one phrase; an empty list turns them off; a mapping is not set.
        assertEquals(listOf("halt"), VoiceGatewaySettings.fromConfig(config("""{"voice":{"stop_phrases":"halt"}}""")).stopPhrases)
        assertEquals(emptyList(), VoiceGatewaySettings.fromConfig(config("""{"voice":{"stop_phrases":[]}}""")).stopPhrases)
        assertNull(VoiceGatewaySettings.fromConfig(config("""{"voice":{"stop_phrases":{"ru":"отбой"}}}""")).stopPhrases)

        // Hermes's defaults where nothing says otherwise: direct, no cap of its own, and the recording capped at 10 min.
        val none = VoiceGatewaySettings.fromConfig(config("""{"model":"x"}"""))
        assertTrue(none.submitDirect)
        assertNull(none.maxRecordingMs)
        assertNull(none.stopPhrases)
        assertEquals(600_000L, VoiceGatewaySettings.fromConfig(config("""{"voice":{"max_recording_seconds":9000}}""")).maxRecordingMs)
        assertNull(VoiceGatewaySettings.fromConfig(config("""{"voice":{"max_recording_seconds":"120"}}""")).maxRecordingMs)
    }
}
