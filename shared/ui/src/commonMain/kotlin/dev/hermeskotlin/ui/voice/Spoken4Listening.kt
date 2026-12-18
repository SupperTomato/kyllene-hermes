package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.voice.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.dsl.module
import org.koin.mp.KoinPlatform

internal val spoken4ListeningModule = module {
    single { Spoken4Queue(get()) }
    single { Spoken4Listening(get(), get(), get(), get(), get(), get(), get(), getOrNull(), getOrNull()) }
}

internal fun spoken4Listening(): Spoken4Listening? = KoinPlatform.getKoinOrNull()?.getOrNull()

internal class Spoken4Listening(
    val queue: Spoken4Queue,
    private val connection: GatewayConnection,
    private val settings: SettingsStore,
    appScope: CoroutineScope,
    audio: AudioApi,
    recorder: VoiceRecorder,
    player: SpeechPlayer,
    keepAlive: ReadAloudKeepAlive?,
    voices: ReadAloudVoices?,
) {
    private val scope = CoroutineScope(appScope.coroutineContext + Dispatchers.Main.immediate)
    private val voice = VoiceController(
        audio, recorder, player, scope, appScope,
        readAloudVoices = voices ?: InMemoryReadAloudVoices(),
        readAloudKeepAlive = keepAlive,
    )
    val reading = voice.reading
    private val current = MutableStateFlow<Spoken4QueueEntry?>(null)
    val playing = current.asStateFlow()

    private var playingGateway: GatewayUrl? = null

    init {
        voice.followOptions(settings.settings, scope)
        scope.launch {
            connection.state.collect { state ->
                playingGateway?.let { if ((state as? ConnectionState.Connected)?.gateway != it) voice.stopReading(user = false) }
            }
        }
    }

    val connectionState = connection.state

    suspend fun add(key: String, reply: String, gateway: GatewayUrl, profile: String?): Boolean =
        queue.add(Spoken4QueueEntry(gateway.value, profile, key, spoken4Paragraphs(reply)))

    fun play(gateway: GatewayUrl) {
        if ((connection.state.value as? ConnectionState.Connected)?.gateway != gateway || reading.value.key != null) return
        val first = queue.entries.value.firstOrNull { it.gateway == gateway.value } ?: return
        voice.readQueued(first, gateway, this)
    }

    fun pause() = voice.pauseReading()
    fun resume() = voice.resumeReading()
    fun stop() = voice.stopReading()

    suspend fun remove(entry: Spoken4QueueEntry) {
        if (current.value?.sameReply(entry) == true) stop()
        queue.remove(entry)
    }

    /** False leaves the current checkpoint in place. The same player and media session span the list. */
    suspend fun read(gateway: GatewayUrl, read: suspend (Spoken4QueueEntry, Float) -> Boolean): Boolean {
        playingGateway = gateway
        try {
            while ((connection.state.value as? ConnectionState.Connected)?.gateway == gateway) {
                val entry = queue.entries.value.firstOrNull { it.gateway == gateway.value } ?: return true
                current.value = entry
                val prefs = settings.settings.value
                val speed = prefs?.spoken4?.listenSpeeds?.get(spoken4SpeedKey(gateway.value, entry.profile))
                    ?.takeIf { it in 0.75f..2f } ?: prefs?.voiceOutput3?.readAloudSpeed ?: 1f
                if (!read(entry, speed)) return false
                withContext(NonCancellable) { queue.complete(entry) }
            }
            return false
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return false
        } finally {
            playingGateway = null
            current.value = null
        }
    }
}

internal fun spoken4SpeedKey(gateway: String, profile: String?) = "$gateway\n${profile.orEmpty()}"
