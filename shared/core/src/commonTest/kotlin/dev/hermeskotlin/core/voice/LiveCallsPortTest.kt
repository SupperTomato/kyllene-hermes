package dev.hermeskotlin.core.voice

import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.phone.CallClock
import dev.hermeskotlin.core.phone.CallOpenerPrefetch
import dev.hermeskotlin.core.phone.CallReason
import dev.hermeskotlin.core.phone.spokenOpener
import dev.hermeskotlin.core.profiles.ProfileStore
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import dev.hermeskotlin.wearlink.LiveSilence
import dev.hermeskotlin.wearlink.liveSilenceSeconds
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The live-call pieces ported in port/live-calls that need no device: gateway fields, routing rules, silence. */
class LiveCallsPortTest {
    private val url = GatewayUrl.parse("https://hermes.example.ts.net")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    @Test
    fun theSessionAnswerCarriesTheGreetingTheSessionToReleaseAndAFallback() = runTest {
        val api = AudioApi(createHttpClient(MockEngine {
            respond(
                """{"ok":true,"engine":"gpt-live","release_id":"rel-1","greeting":" Hi there. ",
                   "auth_fallback":{"from":"subscription","to":"api_key","reason":"quota","detail":"limit"},
                   "transport":{"type":"webrtc","sdp":"v=0\r\n"}}""",
                headers = json,
            )
        }))
        val answer = assertIs<ApiResult.Success<LiveAnswer>>(api.startVoiceLive(url, "offer", emptyList(), null)).value
        assertEquals("rel-1", answer.releaseId)
        assertEquals("Hi there.", answer.greeting)
        assertEquals(LiveAuthFallback(LiveCredentialKind.Subscription, LiveCredentialKind.ApiKey, quota = true, detail = "limit"), answer.authFallback)
    }

    @Test
    fun anOlderGatewaysAnswerHasNoneOfThem() = runTest {
        val api = AudioApi(createHttpClient(MockEngine { respond("""{"ok":true,"transport":{"sdp":"v=0\r\n"}}""", headers = json) }))
        val answer = assertIs<ApiResult.Success<LiveAnswer>>(api.startVoiceLive(url, "offer", emptyList(), null)).value
        assertNull(answer.releaseId)
        assertEquals("", answer.greeting)
        assertNull(answer.authFallback)
        assertEquals("gpt-live", answer.engine)
    }

    @Test
    fun aRefusedKeySaysWhichKeyInsteadOfTheBareStatus() = runTest {
        val api = AudioApi(createHttpClient(MockEngine {
            respond(
                """{"detail":{"kind":"api_key_rejected","message":"OpenAI refused the API key.","key":"OPENAI_API_KEY"}}""",
                HttpStatusCode.BadGateway, json,
            )
        }))
        val failed = assertIs<ApiResult.Failed>(api.startVoiceLive(url, "offer", emptyList(), null))
        assertEquals("OpenAI refused the API key. (OPENAI_API_KEY)", failed.message)
    }

    @Test
    fun keyRejectionsAreReadOnlyFromTheirOwnShape() {
        assertNull(liveKeyRejection("""{"detail":"Voice live session failed"}"""))
        assertNull(liveKeyRejection("""{"detail":{"kind":"other","message":"x"}}"""))
        assertNull(liveKeyRejection("not json"))
        // A key name that isn't one (spaces, quotes) isn't repeated; one the sentence names isn't either.
        assertEquals("Bad key", liveKeyRejection("""{"detail":{"kind":"api_key_rejected","message":"Bad key","key":"rm -rf"}}"""))
        assertEquals(
            "The voice.gpt_live.api_key key was refused",
            liveKeyRejection("""{"detail":{"kind":"api_key_rejected","message":"The voice.gpt_live.api_key key was refused","key":"voice.gpt_live.api_key"}}"""),
        )
    }

    @Test
    fun aFallbackIsSaidOnlyOnAnEngineWithASignIn() {
        fun fallback(from: LiveCredentialKind, to: LiveCredentialKind, quota: Boolean) = LiveAuthFallback(from, to, quota)
        assertEquals(LiveAuthFallbackNotice.Quota, liveAuthFallbackNotice(fallback(LiveCredentialKind.Subscription, LiveCredentialKind.ApiKey, true), "gpt-live"))
        assertEquals(LiveAuthFallbackNotice.Refused, liveAuthFallbackNotice(fallback(LiveCredentialKind.Subscription, LiveCredentialKind.ApiKey, false), "gpt-live"))
        assertEquals(LiveAuthFallbackNotice.ToNousFromKey, liveAuthFallbackNotice(fallback(LiveCredentialKind.ApiKey, LiveCredentialKind.Nous, false), "gpt-live"))
        assertEquals(LiveAuthFallbackNotice.ToNousFromPlan, liveAuthFallbackNotice(fallback(LiveCredentialKind.Subscription, LiveCredentialKind.Nous, true), "gpt-live"))
        assertNull(liveAuthFallbackNotice(fallback(LiveCredentialKind.Subscription, LiveCredentialKind.ApiKey, true), "grok-live"))
        // Unknown kinds read as Desktop reads them.
        val parsed = assertNotNull(parseLiveAuthFallback(Json.parseToJsonElement("""{"from":"??","to":"??"}""")))
        assertEquals(LiveCredentialKind.Subscription, parsed.from)
        assertEquals(LiveCredentialKind.ApiKey, parsed.to)
        assertFalse(parsed.quota)
    }

    @Test
    fun releaseAndSttLeaseGoWhereTheGatewayTakesThem() = runTest {
        val bodies = mutableMapOf<String, String>()
        val api = AudioApi(createHttpClient(MockEngine { request ->
            bodies[request.url.encodedPath + "?" + request.url.encodedQuery] = request.body.toByteArray().decodeToString()
            respond("""{"ok":true,"outcome":"released"}""", headers = json)
        }))
        assertIs<ApiResult.Success<Unit>>(api.releaseVoiceLive(url, "gpt-live", "rel-1", "work"))
        assertIs<ApiResult.Success<Unit>>(api.sttLease(url, null))
        val release = Json.parseToJsonElement(bodies.getValue("/api/audio/voice-live/release?profile=work")).jsonObject
        assertEquals("gpt-live", release["engine"]!!.jsonPrimitive.content)
        assertEquals("rel-1", release["release_id"]!!.jsonPrimitive.content)
        val lease = Json.parseToJsonElement(bodies.getValue("/api/audio/stt-lease?")).jsonObject
        assertEquals("true", lease["active"]!!.jsonPrimitive.content)
        assertTrue(lease["lease"]!!.jsonPrimitive.content.isNotBlank())
    }

    @Test
    fun autoResolvedToGptLiveIsALiveCallAndTheGreetingIsRead() {
        val status = Json { ignoreUnknownKeys = true }.decodeFromString(
            VoiceLiveStatus.serializer(),
            """{"ok":true,"selected":"auto","mode":"gpt-live","available":true,"greeting":true,"engines":{"gpt-live":{"available":true}}}""",
        )
        assertTrue(status.live)
        assertTrue(status.greeting)
        assertEquals("auto", status.selected)
    }

    @Test
    fun aLiveCallTakesAnyHeadphonesBeforeTheSpeaker() {
        assertEquals(LiveOutput.Headset, LiveHeadphones.output(LivePorts(callHeadset = true, privateOutput = true)))
        // Music-only earbuds or glasses: played as media in them, not on the speaker.
        assertEquals(LiveOutput.Earphones, LiveHeadphones.output(LivePorts(callHeadset = false, privateOutput = true)))
        assertEquals(LiveOutput.Speaker, LiveHeadphones.output(LivePorts(callHeadset = false, privateOutput = false)))
        // Earphones gone: hung up, never on to the speaker. Another private output left: not lost.
        assertTrue(LiveHeadphones.lost(LiveOutput.Earphones, LivePorts(callHeadset = false, privateOutput = false)))
        assertFalse(LiveHeadphones.lost(LiveOutput.Earphones, LivePorts(callHeadset = false, privateOutput = true)))
        // A headset or the speaker is left to Android's call routing.
        assertFalse(LiveHeadphones.lost(LiveOutput.Headset, LivePorts(callHeadset = false, privateOutput = false)))
        assertFalse(LiveHeadphones.lost(LiveOutput.Speaker, LivePorts(callHeadset = false, privateOutput = false)))
    }

    @Test
    fun silenceRunsFromTheStartResetsOnSoundAndHoldsWhileHermesWorks() {
        var now = 0L
        val silence = LiveSilence(5, { now })
        // Not before the session is ready.
        now = 60_000
        assertFalse(silence.sample(playing = false, micLevel = 0f, muted = false, working = false, linked = true))
        silence.start()
        now += 4_000
        assertFalse(silence.sample(playing = false, micLevel = 0f, muted = false, working = false, linked = true))
        // The voice playing resets it.
        assertFalse(silence.sample(playing = true, micLevel = 0f, muted = false, working = false, linked = true))
        now += 4_999
        assertFalse(silence.sample(playing = false, micLevel = 0f, muted = false, working = false, linked = true))
        // Hermes working holds it, however long, and it starts over after.
        now += 60_000
        assertFalse(silence.sample(playing = false, micLevel = 0f, muted = false, working = true, linked = true))
        now += 1
        assertFalse(silence.sample(playing = false, micLevel = 0f, muted = false, working = false, linked = true))
        // Muted, a loud microphone isn't the person: the silence runs out.
        now += 5_000
        assertTrue(silence.sample(playing = false, micLevel = 0.9f, muted = true, working = false, linked = true))
    }

    @Test
    fun silenceSettingsReadOffOrWholeSecondsInRange() {
        assertNull(liveSilenceSeconds(null))
        assertNull(liveSilenceSeconds(0))
        assertNull(liveSilenceSeconds(-3))
        assertEquals(1, liveSilenceSeconds(1))
        assertEquals(60, liveSilenceSeconds(600))
    }

    @Test
    fun aRingingCallPreparesItsFirstWordsOnceAndALiveOneNone() = runTest {
        var speaks = 0
        var live = false
        val client = createHttpClient(MockEngine { request ->
            when (request.url.encodedPath) {
                "/api/audio/voice-live/status" -> respond("""{"ok":true,"mode":"${if (live) "gpt-live" else "chained"}","available":$live}""", headers = json)
                "/api/audio/speak" -> {
                    speaks++
                    respond("""{"ok":true,"data_url":"data:audio/mpeg;base64,AAAA","mime_type":"audio/mpeg"}""", headers = json)
                }
                else -> respond("{}", headers = json)
            }
        })
        val gateways = GatewayRepository(InMemoryKeyValueStore()).apply { save(SavedGateway(url.value)) }
        val profiles = ProfileStore(InMemoryKeyValueStore())
        // Real time: the test's virtual clock would run the opener's two-minute expiry while the request is out.
        val real = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
        val prefetch = CallOpenerPrefetch(AudioApi(client), gateways, profiles, real)
        val reason = CallReason("The deploy failed")

        val prepared = assertNotNull(prefetch.prepare(reason))
        val text = reason.spokenOpener()
        assertTrue(prepared.matches(url, null, text))
        assertFalse(prepared.matches(url, "other", text))
        val chunk = speechChunks(text).first()
        assertNotNull(prepared.takeFirst(chunk))
        // Once only: a second take asks the gateway itself.
        assertNull(prepared.takeFirst(chunk))
        assertEquals(1, speaks)
        assertEquals(false, prepared.status?.live)

        live = true
        val forLive = assertNotNull(prefetch.prepare(reason))
        assertNull(forLive.takeFirst(chunk))
        assertEquals(true, forLive.status?.live)
        // A live call opens in the voice's own words: nothing synthesized for it.
        assertEquals(1, speaks)
        real.coroutineContext[kotlinx.coroutines.Job]?.cancel()
    }

    @Test
    fun theCallClockTimesFromTheTapToTheFirstWords() {
        val clock = CallClock()
        assertNull(clock.answerToAudioMs())
        clock.mark(CallClock.TAP)
        clock.mark(CallClock.CHAT_READY)
        clock.played()
        assertNotNull(clock.answerToAudioMs())
        assertTrue(clock.summary().startsWith("answer to first words"), clock.summary())
        assertTrue("chatReady" in clock.summary())
    }
}
