package dev.hermeskotlin.core.voice

import dev.hermeskotlin.core.chat.extractReplyMedia
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.deviceSpeechTuning
import dev.hermeskotlin.core.settings.withVoiceMoodHint
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VoiceOutputRulesTest {

    @Test
    fun aLineNotHeardToItsEndIsNotedWithHowMuchWasHeard() {
        val cut = SpokenLineFacts("Here is the long answer.", SpokenLineEnd.Cut, audioMs = 9_000, playedMs = 2_100)
        assertTrue(cut.unfinished)
        assertEquals(
            "Your last spoken line was not played to the end (they heard about 2 of 9 s). If it mattered, say it again, shorter.",
            spokenLineNote(cut),
        )
        assertEquals("", spokenLineNote(SpokenLineFacts("Fine.", SpokenLineEnd.Played, audioMs = 1_000, playedMs = 1_000)))
        assertEquals("they heard none of it", heardText(200, 4_000))
        assertEquals("they heard nearly all of it", heardText(4_000, 4_000))
    }

    @Test
    fun aVeryLowVolumeIsToldOnceAndAReplayAlways() {
        val quiet = SpokenLineFacts("Hi.", SpokenLineEnd.Played, audioMs = 1_000, playedMs = 1_000, volume = 0.06f)
        assertTrue(quiet.lowVolume)
        assertTrue("volume was very low" in spokenLineNote(quiet))
        assertEquals("", spokenLineNote(quiet, volumeTold = true))
        assertEquals(REPLAYED_NOTE, spokenLineNote(null, replayed = true))
    }

    @Test
    fun aLineHungUpOnIsOfferedOnTheNextCall() {
        val note = missedLineNote(SpokenLineFacts("The   train leaves at nine.", SpokenLineEnd.HungUp, audioMs = 3_000, playedMs = 1_000))
        assertTrue(note.startsWith("On the last voice call in this conversation the user did not hear all of this: \"The train leaves at nine.\""), note)
        assertTrue("they heard about 1 of 3 s" in note)
    }

    @Test
    fun theMoodIsTheLastTagOrWhatTheWordsLeanTo() {
        assertEquals(VoiceMood.Surprised, replyMood("[MOOD:happy] Oh! [mood: surprised] Look at that."))
        assertEquals(VoiceMood.Neutral, replyMood("[MOOD:grumpy] Fine."))
        assertEquals(VoiceMood.Sad, replyMood("I'm sorry, unfortunately the build failed."))
        assertEquals(VoiceMood.Neutral, replyMood("The file is in your home folder."))
        assertNull(replyMood(" "))
        assertEquals("Great news!", withoutMoodTags("[MOOD:happy] Great news!"))
    }

    @Test
    fun theChatNeverShowsAMoodTag() {
        assertEquals("Great news!", extractReplyMedia("[MOOD:happy] Great news!").first)
        assertEquals("Look [at this] here", extractReplyMedia("Look [at this] here").first)
    }

    @Test
    fun theMoodHintGoesAfterTheStartInstruction() {
        assertNull(withVoiceMoodHint("  ", moodTags = false))
        assertEquals("Be brief.", withVoiceMoodHint(" Be brief. ", moodTags = false))
        assertEquals(VOICE_MOOD_HINT, withVoiceMoodHint("", moodTags = true))
        assertEquals("Be brief.\n\n$VOICE_MOOD_HINT", withVoiceMoodHint("Be brief.", moodTags = true))
    }

    @Test
    fun theStillWorkingToneWaitsThenRepeats() {
        val schedule = StillWorkingSchedule(firstMs = 4_000, everyMs = 10_000)
        assertFalse(schedule.due(quiet = true, nowMs = 0))
        assertFalse(schedule.due(quiet = true, nowMs = 3_999))
        assertTrue(schedule.due(quiet = true, nowMs = 4_000))
        assertFalse(schedule.due(quiet = true, nowMs = 9_000))
        assertTrue(schedule.due(quiet = true, nowMs = 14_000))
        // Sound (a narration line, the reply) starts the wait over.
        assertFalse(schedule.due(quiet = false, nowMs = 15_000))
        assertFalse(schedule.due(quiet = true, nowMs = 16_000))
        assertTrue(schedule.due(quiet = true, nowMs = 20_000))
        assertEquals(VOICE_CUE_SAMPLE_RATE * STILL_WORKING_TONE_MS / 1000 * 2, stillWorkingTonePcm.size)
    }

    @Test
    fun aDefaultEngineLeftOutOfTheOfferedOnesIsWithheld() {
        val offered = listOf(DeviceSpeechEngine("com.open.tts", "Open TTS"), DeviceSpeechEngine("com.google.tts", "Google"))
        val labels = mapOf("com.maker.tts" to "Maker TTS")
        val withheld = deviceSpeechEngines(offered, "com.maker.tts", labels::get) { it == "com.google.tts" }
        assertEquals("Maker TTS", withheld.withheldDefault)
        assertEquals("Google", withheld.standIn)
        // Offered, or not installed at all: nothing to say.
        assertEquals("", deviceSpeechEngines(offered, "com.open.tts", labels::get) { false }.withheldDefault)
        assertEquals("", deviceSpeechEngines(offered, "com.gone.tts", labels::get) { false }.withheldDefault)
    }

    @Test
    fun theTuningIsReadFromSettingsWithinItsRange() {
        val tuning = AppSettings(deviceSpeechEngine = "com.open.tts", deviceSpeechRate = 9f, deviceSpeechPitch = 0.75f).deviceSpeechTuning
        assertEquals(DeviceSpeechTuning("com.open.tts", DeviceSpeechTuning.MAX, 0.75f), tuning)
        assertNull(AppSettings().deviceSpeechTuning.engine)
    }
}
