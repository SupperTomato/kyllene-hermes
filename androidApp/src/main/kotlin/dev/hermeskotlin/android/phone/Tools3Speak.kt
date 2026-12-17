package dev.hermeskotlin.android.phone

import android.app.NotificationManager
import android.content.Context
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.phone.quietNow
import dev.hermeskotlin.core.phone.tools3.parseSpeakArgs
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.voice.InMemoryReadAloudVoices
import dev.hermeskotlin.core.voice.ReadAloudVoices
import dev.hermeskotlin.ui.voice.VoiceController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.koin.core.Koin
import org.koin.core.context.GlobalContext
import java.time.LocalTime
import java.util.concurrent.atomic.AtomicInteger

/**
 * The read-aloud path, for the agent's `phone_speak`: a voice of its own (a [VoiceController] no screen drives, as Read
 * background results aloud has), reading a line with the gateway's voice, or the phone's when that's the voice chosen,
 * through earphones when they're in. A small hook: the reading itself is Read aloud's, unchanged.
 */
class Tools3Speaker(private val koin: Koin) {
    private val main = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val ids = AtomicInteger(0)

    private val voice: VoiceController by lazy {
        VoiceController(
            koin.get(), koin.get(), koin.get(), main, koin.get(),
            readAloudVoices = koin.getOrNull<ReadAloudVoices>() ?: InMemoryReadAloudVoices(),
            readAloudKeepAlive = koin.getOrNull(),
        )
    }

    /** Says [text]; false when it didn't start (a voice chat or dictation has the speaker, or nothing to say). */
    suspend fun say(text: String, interrupt: Boolean): Boolean = withContext(Dispatchers.Main.immediate) {
        val gateway = (koin.get<GatewayConnection>().state.value as? ConnectionState.Connected)?.gateway
            ?: throw PhoneToolException("The phone isn't connected to the gateway, whose voice it speaks with.")
        if (!interrupt) {
            // Queued: after what this tool says now, within the agent's wait.
            withTimeoutOrNull(QUEUE_WAIT_MS) { voice.reading.first { it.key == null } }
                ?: throw PhoneToolException("The phone is still saying the last line; try again or interrupt it.")
        }
        val key = "phone-speak-" + ids.incrementAndGet()
        voice.readAloud(key, text, gateway, null)
        withTimeoutOrNull(START_WAIT_MS) { voice.reading.first { it.key == key || it.error != null } }?.key == key
    }

    suspend fun stop() = withContext(Dispatchers.Main.immediate) { voice.stopReading() }

    private companion object {
        const val QUEUE_WAIT_MS = 60_000L
        const val START_WAIT_MS = 15_000L
    }
}

/**
 * `phone_speak`: says a short line aloud on the phone, without a call or an open chat, queued after the last one or
 * cutting it off, or stops it. Never in quiet hours or while Do Not Disturb is on: nothing is said then. Behaviour after
 * hermes-android's android_speak / android_speak_stop (TtsExecutor, MIT), spoken with Kyllene's own read-aloud voice.
 */
internal class Tools3Speak(private val context: Context) {
    private val speaker: Tools3Speaker? get() = GlobalContext.getOrNull()?.getOrNull()

    suspend fun run(args: JsonObject): JsonObject {
        val request = parseSpeakArgs(args)
        val speaker = speaker ?: throw PhoneToolException("The phone can't speak right now.")
        if (request.stop) {
            speaker.stop()
            return buildJsonObject { put("stopped", true) }
        }
        val settings = GlobalContext.getOrNull()?.getOrNull<SettingsStore>()?.settings?.value
        val now = LocalTime.now()
        if (settings?.quietNow(now.hour * 60 + now.minute) == true) {
            throw PhoneToolException("It's the user's quiet hours on the phone, so nothing is said aloud; send a message instead.")
        }
        val filter = context.getSystemService(NotificationManager::class.java)?.currentInterruptionFilter
        if (filter != null && filter != NotificationManager.INTERRUPTION_FILTER_ALL && filter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN) {
            throw PhoneToolException("Do Not Disturb is on on the phone, so nothing is said aloud; send a message instead.")
        }
        val text = request.text ?: throw PhoneToolException("text is what to say.")
        val started = speaker.say(text, request.interrupt)
        if (!started) throw PhoneToolException("The phone didn't speak: a voice chat or dictation has the speaker, or the voice failed.")
        return buildJsonObject {
            put("speaking", true)
            put("characters", text.length)
            put("note", "Said with the voice replies are read aloud in, through earphones when they're in.")
        }
    }
}
