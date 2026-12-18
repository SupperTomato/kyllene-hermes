package dev.hermeskotlin.ui.magpie

import dev.hermeskotlin.core.magpie.MagpieApi
import dev.hermeskotlin.core.magpie.MagpieVoiceReply
import dev.hermeskotlin.core.magpie.decodeMagpie
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/** The Voice tab drawn from a synthetic reply, phone light and dark and a desktop window. */
@OptIn(ExperimentalTime::class)
class MagpieVoiceSnapshotTest {

    private val now = Instant.parse("2026-12-10T12:00:00Z")

    private val reply = MagpieApi.parseReply(
        """
        {"schema":4,"fetched_at":"2026-12-10T11:58:00+00:00","errors":[],
         "providers":[
           {"id":"acme-voice","name":"Acme Voice","services":["speech","transcription"],"models":6,"accounts":2,"accounts_failing":1,
            "plan":"Creator","used":82000,"total":100000,"left":18000,"unit":"credits","pct":82.0,"resets_at":"2026-12-25T00:00:00+00:00",
            "notes":[],"error":"","status":"warn"},
           {"id":"bright-agent","name":"Bright Agent","services":["agent"],"models":2,"plan":"Free · ${'$'}50 per month","used":12,"total":50,
            "left":38,"unit":"","pct":24.0,"resets_at":"2026-12-28T00:00:00+00:00","status":"ok"},
           {"id":"beta-tts","name":"Beta TTS","services":["speech","transcription"],"models":3,"status":"empty",
            "notes":[{"label":"Credit","text":"0","value":0}]},
           {"id":"gamma-live","name":"Gamma Live","services":["realtime"],"models":1,"status":"info",
            "notes":[{"label":"Note","text":"Usage is billed per minute in the provider console."},{"label":"Minutes used","text":"1,240","value":1240},
                     {"label":"Sessions","text":"88","value":88},{"label":"Region","text":"eu-west"}]},
           {"id":"delta-rt","name":"Delta Realtime","services":["realtime","speech"],"models":2,"status":"info",
            "notes":[{"label":"Note","text":"Pay as you go"}]},
           {"id":"free-tts","name":"Free TTS","services":["speech"],"models":4,"status":"none"},
           {"id":"quiet-rt","name":"Quiet RT","services":["realtime"],"models":1,"status":"none","off":true},
           {"id":"echo-stt","name":"Echo STT","services":["transcription"],"models":2,"status":"none"}
         ],
         "models":{"speech":[{"id":"free-tts/voice-a","name":"Voice A","owner":"free-tts"},{"id":"acme-voice/multilingual-2","name":"Multilingual 2","owner":"acme-voice"},
                             {"id":"beta-tts/narrator","name":"Narrator","owner":"beta-tts"},{"id":"acme-voice/flash","name":"Flash","owner":"acme-voice"}],
                   "transcription":[{"id":"acme-voice-stt/scribe","name":"Scribe","owner":"acme-voice-stt"},{"id":"echo-stt/listen-1","name":"Listen 1","owner":"echo-stt"}],
                   "realtime":[{"id":"gamma-live/rt-1","name":"RT 1","owner":"gamma-live"}]},
         "requests":{"calls":96,"errors":2,"by_provider":[{"id":"free-tts","name":"Free TTS","calls":70,"errors":0,"cost":0.0},
                                                          {"id":"acme-voice","name":"Acme Voice","calls":26,"errors":2,"cost":0.42}],"scope_exact":false},
         "hermes":{"stt":{"provider":"acme","model":"scribe-1","streaming_model":"scribe-rt","via_magpie":true,"voice_set":false,"enabled":true},
                   "tts":{"provider":"free","model":"voice-a","via_magpie":true,"voice_set":true,"enabled":true},
                   "live":[{"id":"gpt_live","name":"GPT Live","model":"model-live-1","via_magpie":true}],
                   "mode":"push_to_talk","auto_tts":false,"streaming_stt":"acme"},
         "usage":{"days":["2026-11-11","2026-11-12","2026-11-13","2026-11-14","2026-11-15","2026-11-16","2026-11-17","2026-11-18","2026-11-19","2026-11-20",
                          "2026-11-21","2026-11-22","2026-11-23","2026-11-24","2026-11-25","2026-11-26","2026-11-27","2026-11-28","2026-11-29","2026-11-30",
                          "2026-12-01","2026-12-02","2026-12-03","2026-12-04","2026-12-05","2026-12-06","2026-12-07","2026-12-08","2026-12-09","2026-12-10"],
                  "gateway":{"free-tts":{"calls":[0,0,0,0,0,0,0,0,0,0,4,6,2,0,8,9,3,1,0,5,7,2,0,0,6,9,12,4,3,5],"cost":0.0},
                             "acme-voice":{"calls":[0,0,0,0,0,0,0,0,0,0,1,0,2,3,0,1,4,2,2,0,1,0,3,2,1,0,2,5,1,2],"cost":1.37},
                             "gamma-live":{"calls":[0,0,0,0,0,0,0,0,0,0,0,0,0,1,0,0,0,0,2,0,0,0,0,1,0,0,0,0,0,1],"cost":0.2}},
                  "hermes":{"free-tts":{"calls":[0,0,0,0,0,0,0,0,0,0,2,3,1,0,4,5,2,1,0,3,4,1,0,0,3,5,8,2,2,3],"cost":0.0}}}}
        """.trimIndent(),
    ).decodeMagpie<MagpieVoiceReply>()

    @Test
    fun phoneLight() {
        val file = magpieLunaSnapshot("voice-phone-light", heightDp = 3000, page = MagpieTab.Voice) { MagpieVoiceView(reply, fetchedAt = "2026-12-10T11:58:00+00:00", now = now) }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun phoneDark() {
        val file = magpieLunaSnapshot("voice-phone-dark", heightDp = 3000, dark = true, page = MagpieTab.Voice) { MagpieVoiceView(reply, now = now) }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun desktop() {
        val file = magpieLunaSnapshot("voice-desktop", widthDp = 1100, heightDp = 1900) { MagpieVoiceView(reply, now = now) }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun nothingYet() {
        val empty = MagpieApi.parseReply("""{"errors":["voice: timed out"]}""").decodeMagpie<MagpieVoiceReply>()
        val file = magpieLunaSnapshot("voice-empty", heightDp = 900) { MagpieVoiceView(empty, notes = listOf("voice: timed out"), now = now) }
        assertTrue(file.length() > 1000)
    }
}
