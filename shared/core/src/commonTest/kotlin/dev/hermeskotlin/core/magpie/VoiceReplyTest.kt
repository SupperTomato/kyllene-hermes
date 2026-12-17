package dev.hermeskotlin.core.magpie

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

@OptIn(ExperimentalTime::class)
class VoiceReplyTest {

    private val sample = """
        {"schema":4,"fetched_at":"2026-12-10T12:00:00+00:00","errors":[],
         "providers":[
           {"id":"acme-voice","name":"Acme Voice","services":["speech","transcription"],"models":4,"off":false,
            "accounts":2,"accounts_failing":1,"read_at":"2026-12-10T11:58:00+00:00","plan":"Starter","used":"420",
            "total":1000,"left":580,"unit":"credits","pct":42.0,"resets_at":"2026-12-25T00:00:00+00:00",
            "notes":[],"error":"","status":"ok","surprise":true},
           {"id":"beta-tts","name":"Beta TTS","services":["speech"],"models":2,"off":false,"accounts":1,
            "accounts_failing":0,"read_at":null,"plan":"","used":null,"total":null,"left":null,"unit":"","pct":null,
            "resets_at":null,"notes":[{"label":"Credit","text":"0","value":0}],"error":"","status":"empty"},
           {"id":"gamma-live","name":"Gamma Live","services":["agent"],"models":0,"status":"info",
            "notes":[{"label":"Note","text":"see the console"}]},
           {"id":"free-tts","name":"Free TTS","services":["speech"],"models":3,"status":"none"},
           {"id":"delta-rt","name":"Delta RT","services":["realtime"],"models":1,"status":"none","off":true}
         ],
         "models":{"speech":[{"id":"free-tts/voice-a","name":"voice-a","owner":"free-tts"}],
                   "transcription":[{"id":"acme-voice-stt/scribe","name":"scribe","owner":"acme-voice-stt"}],
                   "realtime":[]},
         "requests":{"calls":12,"errors":1,"by_provider":[{"id":"free-tts","name":"Free TTS","calls":12,"errors":1,"cost":0.0}],
                     "scope_exact":false},
         "hermes":{"stt":{"provider":"acme","model":"scribe-1","streaming_model":"","via_magpie":true,"voice_set":false,"enabled":true},
                   "tts":{"provider":"free","model":"voice-a","via_magpie":false,"voice_set":true,"enabled":false},
                   "live":[{"id":"gpt_live","name":"GPT Live","model":"model-live","via_magpie":true}],
                   "mode":"push","auto_tts":true,"streaming_stt":""},
         "usage":{"days":["2026-12-01","2026-12-02","2026-12-03","2026-12-04","2026-12-05","2026-12-06","2026-12-07","2026-12-08","2026-12-09","2026-12-10"],
                  "gateway":{},
                  "hermes":{"free-tts":{"calls":[0,0,0,0,0,2,0,3,0,1],"cost":0.0},
                            "acme-voice":{"calls":[0,0,0,0,0,0,0,0,9,0],"cost":0.42}}}}
    """.trimIndent()

    private fun reply() = MagpieApi.parseReply(sample).decodeMagpie<MagpieVoiceReply>()

    @Test
    fun decodesTheReplyShape() {
        val r = reply()
        assertEquals(5, r.providers.size)
        val acme = r.providers[0]
        assertEquals(420.0, acme.used)
        assertEquals(42.0, acme.pct)
        assertEquals(MagpieVoiceStatus.Ok, acme.state)
        assertTrue(acme.hasMeter)
        assertEquals(MagpieVoiceStatus.Empty, r.providers[1].state)
        assertEquals(0.0, r.providers[1].notes.single().value)
        assertEquals(2, r.models.total)
        assertEquals(false, r.requests?.scopeExact)
        assertEquals("scribe-1", r.hermes?.stt?.model)
        assertEquals(false, r.hermes?.tts?.enabled)
        assertEquals(1, r.hermes?.live?.size)
        assertEquals(listOf(0L, 0, 0, 0, 0, 0, 0, 0, 9, 0), r.usage.hermes["acme-voice"]?.calls)
    }

    @Test
    fun anEmptyOrOddReplyStillDecodes() {
        val r = MagpieApi.parseReply("""{"errors":["voice: timed out"],"providers":null,"usage":{}}""").decodeMagpie<MagpieVoiceReply>()
        assertTrue(r.providers.isEmpty())
        assertNull(r.hermes)
        assertTrue(!r.usage.magpieVoiceAny)
        assertEquals(MagpieVoiceStatus.Unknown, MagpieVoiceStatus.of("weird"))
    }

    @Test
    fun filtersAndGroupsProviders() {
        val providers = reply().providers
        assertEquals(listOf("acme-voice", "beta-tts", "free-tts"), providers.magpieVoiceMatching(MagpieVoiceFilter.Speech).map { it.id })
        // Live counts voice agents too.
        assertEquals(listOf("gamma-live", "delta-rt"), providers.magpieVoiceMatching(MagpieVoiceFilter.Realtime).map { it.id })
        val groups = providers.magpieVoiceGroups()
        assertEquals(listOf("acme-voice"), groups.gauges.map { it.id })
        // Problems first.
        assertEquals(listOf("beta-tts", "gamma-live"), groups.cards.map { it.id })
        assertEquals(listOf("free-tts", "delta-rt"), groups.quiet.map { it.id })
        assertTrue(providers[1].state.needsAttention)
    }

    @Test
    fun findsTheNextResetAndThePace() {
        val providers = reply().providers
        val now = Instant.parse("2026-12-10T00:00:00Z").toEpochMilliseconds()
        val next = assertNotNull(providers.magpieVoiceNextReset(now))
        assertEquals("acme-voice", next.first.id)

        // Reset Dec 25 → month from Nov 25; Dec 10 is 15 of 30 days gone, 42% used → about 84% by the reset.
        val burn = assertNotNull(providers[0].magpieVoiceBurn(now))
        assertEquals(0.5, burn.elapsed, 1e-9)
        assertEquals(84.0, burn.projected, 1e-9)
        assertNull(burn.runsOutMs)

        val hot = providers[0].copy(pct = 80.0)
        val runsOut = assertNotNull(assertNotNull(hot.magpieVoiceBurn(now)).runsOutMs)
        assertTrue(runsOut in now..Instant.parse("2026-12-25T00:00:00Z").toEpochMilliseconds())
        assertNull(providers[0].magpieVoiceBurn(Instant.parse("2026-12-26T00:00:00Z").toEpochMilliseconds()))
    }

    @Test
    fun aMonthBeforeKeepsTheDayWithinTheShorterMonth() {
        assertEquals(Instant.parse("2026-02-28T09:30:00Z").toEpochMilliseconds(), magpieVoiceMonthBefore(Instant.parse("2026-03-31T09:30:00Z").toEpochMilliseconds()))
        assertEquals(Instant.parse("2025-12-15T00:00:00Z").toEpochMilliseconds(), magpieVoiceMonthBefore(Instant.parse("2026-01-15T00:00:00Z").toEpochMilliseconds()))
        assertEquals(Instant.parse("2024-02-29T00:00:00Z").toEpochMilliseconds(), magpieVoiceMonthBefore(Instant.parse("2024-03-30T00:00:00Z").toEpochMilliseconds()))
    }

    @Test
    fun chartsFromTheFirstBusyDayBusiestFirst() {
        val usage = reply().usage
        assertEquals(MagpieVoiceWho.Hermes, usage.magpieVoiceDefaultWho())
        val chart = usage.magpieVoiceChart(MagpieVoiceWho.Hermes)
        // First requests on day 6 of 10; at least a week is shown, so it starts at day 4 (index 3).
        assertEquals(3, chart.skipped)
        assertEquals(7, chart.days.size)
        assertEquals(listOf("acme-voice", "free-tts"), chart.series.map { it.first })
        assertEquals(15L, chart.total)
        assertEquals(0.42, chart.cost, 1e-9)
        assertEquals(0L, usage.magpieVoiceChart(MagpieVoiceWho.Gateway).total)
    }
}
