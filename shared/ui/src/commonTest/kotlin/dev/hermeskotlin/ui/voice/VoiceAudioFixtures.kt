package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.auth.AuthApi
import dev.hermeskotlin.core.auth.PersistentCookiesStorage
import dev.hermeskotlin.core.chat.ChatSession
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.sessions.SessionsApi
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import dev.hermeskotlin.core.voice.AudioApi
import dev.hermeskotlin.core.voice.Recording
import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.core.voice.SpokenAudio
import dev.hermeskotlin.core.voice.VoiceActivity
import dev.hermeskotlin.core.voice.VoiceCue
import dev.hermeskotlin.core.voice.VoiceRecorder
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.test.TestScope
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/** A list added to from other threads (the fake gateway's) while a test reads it whole. */
@OptIn(ExperimentalAtomicApi::class)
internal class SharedLog {
    private val seen = AtomicReference(emptyList<String>())

    fun add(entry: String) {
        while (true) {
            val now = seen.load()
            if (seen.compareAndSet(now, now + entry)) return
        }
    }

    val all: List<String> get() = seen.load()
}

/** Fakes for the voice-audio port's controller tests: a gateway, a chat that never connects, scripted microphones. */
internal object VoiceAudioFixtures {
    val gateway = GatewayUrl.parse("https://hermes.example.ts.net")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    /**
     * A gateway that writes every recording down as [transcript] and voices any text as audio holding the text itself.
     * [speakFails]: `/api/audio/speak` answers with an error instead. [spoken] gets each text it was asked to voice.
     */
    fun audio(transcript: String, speakFails: Boolean = false, spoken: SharedLog = SharedLog()) = AudioApi(
        createHttpClient(
            MockEngine { request ->
                when (request.url.encodedPath) {
                    "/api/audio/transcribe" -> respond("""{"ok":true,"transcript":"$transcript"}""", HttpStatusCode.OK, json)
                    "/api/audio/speak" -> {
                        if (speakFails) return@MockEngine respond("""{"detail":"No voice is set up."}""", HttpStatusCode.BadRequest, json)
                        val text = request.body.toByteArray().decodeToString().substringAfter("\"text\":\"").substringBefore('"')
                        spoken.add(text)
                        @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
                        val data = kotlin.io.encoding.Base64.encode(text.encodeToByteArray())
                        respond("""{"data_url":"data:audio/mpeg;base64,$data","mime_type":"audio/mpeg"}""", HttpStatusCode.OK, json)
                    }
                    else -> respond("""{"ok":true}""", HttpStatusCode.OK, json)
                }
            },
            PersistentCookiesStorage(InMemoryKeyValueStore()),
        ),
    )

    /** A chat that never connects: nothing said in it is ever sent. */
    fun TestScope.offlineSession(): ChatSession {
        val cookies = PersistentCookiesStorage(InMemoryKeyValueStore())
        val http = createHttpClient(MockEngine { error("no REST in this test") }, cookies)
        val connection = GatewayConnection(AuthApi(http, cookies), { _, _ -> error("not connecting") }, backgroundScope)
        return ChatSession(gateway, null, null, connection, SessionsApi(http), backgroundScope)
    }
}

/** Hears speech or nothing, listen by listen as [heard] says, then waits for good. Keeps each listen's [VoiceActivity]. */
internal class ScriptedMicrophone(private vararg val heard: Boolean) : VoiceRecorder {
    var recordings = 0
    val activities = mutableListOf<VoiceActivity>()
    /** Every scripted listen is done. */
    val waiting = CompletableDeferred<Unit>()
    override suspend fun record(activity: VoiceActivity, onLevel: (Float) -> Unit, onSpeech: () -> Unit): Recording {
        val speech = heard.getOrNull(recordings) ?: run {
            waiting.complete(Unit)
            awaitCancellation()
        }
        activities += activity
        recordings++
        if (speech) onSpeech()
        return Recording(byteArrayOf(1, 2, 3), "audio/wav", speech)
    }

    override fun finish() = Unit
}

/** Records until told to [finish], however long the pauses: push to talk's and Talk's microphone. */
internal class HeldMicrophone : VoiceRecorder {
    var recordings = 0
    var finishes = 0
    val activities = mutableListOf<VoiceActivity>()
    /** Each recording as it starts. */
    val started = Channel<Int>(Channel.UNLIMITED)
    private var finished = CompletableDeferred<Unit>()
    override suspend fun record(activity: VoiceActivity, onLevel: (Float) -> Unit, onSpeech: () -> Unit): Recording {
        activities += activity
        recordings++
        finished = CompletableDeferred()
        started.trySend(recordings)
        onLevel(0.3f)
        finished.await()
        return Recording(byteArrayOf(1, 2, 3), "audio/wav", heardSpeech = true)
    }

    override fun finish() {
        finishes++
        finished.complete(Unit)
    }
}

/** Says what it played, in order: a clip by its text, a sound by its [VoiceCue], other PCM as "pcm". */
internal class LoggingPlayer : SpeechPlayer {
    val log = SharedLog()
    override suspend fun play(audio: SpokenAudio) {
        log.add(audio.bytes.decodeToString())
    }

    override suspend fun playPcm(sampleRate: Int, channels: Int, chunks: ReceiveChannel<ByteArray>, onSound: (Boolean) -> Unit) {
        val all = mutableListOf<ByteArray>()
        for (chunk in chunks) all += chunk
        val bytes = all.fold(ByteArray(0)) { a, b -> a + b }
        val name = VoiceCue.entries.firstOrNull { it.pcm.contentEquals(bytes) }?.name ?: "pcm"
        log.add(name)
    }
}
