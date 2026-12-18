package dev.hermeskotlin.core.wear

import dev.hermeskotlin.core.auth.AuthApi
import dev.hermeskotlin.core.auth.NativeSession
import dev.hermeskotlin.core.auth.NativeTokens
import dev.hermeskotlin.core.auth.PersistentCookiesStorage
import dev.hermeskotlin.core.bots.BotChats
import dev.hermeskotlin.core.bots.BotsApi
import dev.hermeskotlin.core.chat.ChatHost
import dev.hermeskotlin.core.gateway.*
import dev.hermeskotlin.core.profiles.*
import dev.hermeskotlin.core.rpc.FakeGateway
import dev.hermeskotlin.core.rpc.event
import dev.hermeskotlin.core.rpc.json
import dev.hermeskotlin.core.sessions.SessionsApi
import dev.hermeskotlin.core.settings.*
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import dev.hermeskotlin.core.voice.AudioApi
import dev.hermeskotlin.core.voice.PhoneVoiceClips
import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.core.voice.SpokenAudio
import dev.hermeskotlin.core.voice.engines.KokoroState
import dev.hermeskotlin.core.voice.engines.KokoroVoice
import dev.hermeskotlin.core.voice.engines.OnDeviceSpeechUnsupported
import dev.hermeskotlin.core.voice.engines.SpeechEngines
import dev.hermeskotlin.wearlink.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * With This phone picked and Kokoro not downloaded yet, a watch's reply is still voiced, by the phone's own voice
 * (voicefix4): as clips sent to the watch, and read on the phone when Read replies where your earphones are picks it.
 * The gateway's text-to-speech is never asked. Through the real relay and chat over a fake gateway; all invented.
 */
class Voicefix4WatchVoiceTest {
    private class Outbox : WatchOutbox {
        val messages = mutableListOf<Pair<String, JsonObject>>()
        val streamed = mutableListOf<Pair<String, ByteArray>>()
        override suspend fun send(node: String, path: String, data: ByteArray): Boolean {
            synchronized(messages) { messages += path to WearJson.decode<JsonObject>(data)!! }
            return true
        }
        override suspend fun stream(node: String, path: String, data: ByteArray): Boolean {
            synchronized(streamed) { streamed += path to data }
            return true
        }
        fun replies(askId: String) = synchronized(messages) {
            messages.filter { it.first == WearPaths.REPLY && it.second["askId"]?.jsonPrimitive?.content == askId }.map { it.second }
        }
        fun speech() = synchronized(streamed) { streamed.filter { "/speech/" in it.first } }
    }

    private class NotDownloaded : KokoroVoice {
        override val state: StateFlow<KokoroState> = MutableStateFlow(KokoroState.NotInstalled)
        override fun unsupported(): OnDeviceSpeechUnsupported? = null
        override fun metered() = false
        override fun freeBytes() = 0L
        override fun download() = Unit
        override fun cancel() = Unit
        override suspend fun delete() = Unit
        override suspend fun speak(phrases: List<Pair<String, String>>, player: SpeechPlayer, speed: Float, speakerFor: (String) -> Int) = false
    }

    private class Clips : PhoneVoiceClips {
        val asked = mutableListOf<String>()
        override suspend fun clip(text: String): SpokenAudio {
            synchronized(asked) { asked += text }
            return SpokenAudio(CLIP, "audio/wav")
        }
    }

    /** The phone, with earphones in and no voice chat on. */
    private class Phone : PhoneReplyOutput {
        val played = mutableListOf<SpokenAudio>()
        override fun earphones() = true
        override fun free() = true
        override suspend fun play(earphonesOnly: Boolean, next: suspend (index: Int) -> SpokenAudio?): Boolean {
            var index = 0
            while (true) {
                val clip = next(index++) ?: break
                synchronized(played) { played += clip }
            }
            return true
        }
    }

    private class Setup(val relay: WatchRelay, val gateway: FakeGateway, val outbox: Outbox, val gatewaySpeaks: () -> Int)

    private suspend fun TestScope.setup(clips: PhoneVoiceClips?, phone: PhoneReplyOutput? = null, byEarphones: Boolean = false): Setup {
        var speaks = 0
        val gateway = FakeGateway(backgroundScope).apply {
            ready = { FakeGateway.QUIET_READY }
            http = { request ->
                when (request.url.encodedPath) {
                    "/api/audio/transcribe" -> json("""{"transcript":"Is the build green?"}""")
                    "/api/audio/speak" -> {
                        speaks++
                        json("""{"data_url":"data:audio/mpeg;base64,AQID","mime_type":"audio/mpeg"}""")
                    }
                    else -> json("""{"session_id":"ordinary","messages":[]}""")
                }
            }
            answer = { call ->
                when (call.method) {
                    "session.resume" -> """{"session_id":"runtime","running":false}"""
                    "prompt.submit" -> """{"status":"streaming"}"""
                    else -> "{}"
                }
            }
        }
        gateway.start()
        val store = InMemoryKeyValueStore()
        val tokens = NativeTokens(store).apply { set(FakeGateway.URL, NativeSession("test-access", "test-refresh")) }
        val auth = AuthApi(gateway.client, PersistentCookiesStorage(store), tokens)
        val gateways = GatewayRepository(store).apply { save(SavedGateway(FakeGateway.URL.value)) }
        val sessions = SessionsApi(gateway.client)
        val bots = BotsApi(gateway.connection)
        val settings = SettingsStore(store, backgroundScope)
        settings.settings.filterNotNull().first()
        settings.update { it.copy(speechOutputSource = SpeechOutputSource.OnPhone, readRepliesByEarphones = byEarphones) }
        val engines = SpeechEngines(prefs = { settings.settings.value ?: AppSettings() }, phoneKokoro = { NotDownloaded() }, phoneLanguages = { t -> t.map { null } })
        val outbox = Outbox()
        val relay = WatchRelay(gateways, auth, ProfileStore(store), gateway.connection, sessions, AudioApi(gateway.client, engines),
            ChatHost(gateway.connection, sessions, backgroundScope), backgroundScope, outbox, bots, BotChats(bots), settings, ProfilesApi(gateway.client),
            phoneOutput = phone, phoneVoiceClips = clips)
        return Setup(relay, gateway, outbox) { speaks }
    }

    private suspend fun until(condition: () -> Boolean) = withTimeout(10_000) { while (!condition()) delay(10) }

    private fun JsonObject.str(name: String) = this[name]?.jsonPrimitive?.contentOrNull

    private suspend fun Setup.answer(askId: String, earphones: Boolean? = null) {
        relay.ask("watch", WatchAsk(askId, chatId = "ordinary", speak = true, earphones = earphones), ByteArray(32))
        until { gateway.sent("prompt.submit").isNotEmpty() }
        gateway.socket.push(event("message.start", "runtime"))
        gateway.socket.push(event("message.complete", "runtime", """{"text":"Guten Morgen, der Build ist grün.","status":"complete"}"""))
        until { outbox.replies(askId).any { it.str("phase") == "Done" } }
    }

    @Test
    fun theWatchGetsClipsInThePhonesOwnVoice() = runTest {
        val clips = Clips()
        val s = setup(clips)
        s.answer("ask")
        until { s.outbox.speech().isNotEmpty() }
        val (path, bytes) = s.outbox.speech().single()
        assertEquals(WearPaths.speechPath("ask", 0, 1, "audio/wav"), path)
        assertContentEquals(CLIP, bytes)
        assertEquals(listOf("Guten Morgen, der Build ist grün."), clips.asked)
        // The watch was told a voice is coming, and never to read it itself.
        assertEquals("Coming", s.outbox.replies("ask").last { it.str("phase") == "Done" }.str("speech"))
        delay(200)
        assertTrue(s.outbox.replies("ask").none { it.str("speech") == "Unavailable" })
        assertEquals(0, s.gatewaySpeaks())
    }

    @Test
    fun withoutThePhonesVoiceTheWatchReadsItItselfAsBefore() = runTest {
        val s = setup(clips = null)
        s.answer("own")
        until { s.outbox.replies("own").any { it.str("speech") == "Unavailable" } }
        assertTrue(s.outbox.speech().isEmpty())
        assertEquals(0, s.gatewaySpeaks())
    }

    @Test
    fun aReplyReadOnThePhoneIsVoicedByThePhonesOwnVoice() = runTest {
        val clips = Clips()
        val phone = Phone()
        val s = setup(clips, phone, byEarphones = true)
        // The watch has no earphones, the phone has: the phone reads it.
        s.answer("phone", earphones = false)
        until { synchronized(phone.played) { phone.played.isNotEmpty() } }
        assertContentEquals(CLIP, phone.played.single().bytes)
        assertEquals(listOf("Guten Morgen, der Build ist grün."), clips.asked)
        assertTrue(s.outbox.speech().isEmpty())
        assertEquals(0, s.gatewaySpeaks())
    }

    private companion object {
        val CLIP = "RIFF".encodeToByteArray() + ByteArray(60)
    }
}
