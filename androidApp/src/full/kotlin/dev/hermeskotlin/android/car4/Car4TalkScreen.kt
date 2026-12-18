package dev.hermeskotlin.android.car4

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.media.CarAudioRecord
import androidx.car.app.model.Action
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.Template
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import dev.hermeskotlin.android.R
import dev.hermeskotlin.core.voice.readAloudText
import dev.hermeskotlin.wearlink.ReplyPhase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/**
 * Talk in the car (car4): the car's microphone hears a request (Car App API 5), which ends by itself after a pause;
 * the gateway writes it down, it goes to [chat] (the car's chat, or a new one when null) as a request spoken on the watch
 * does, and the reply is read aloud, short, through the car. Nothing has to be tapped; Send ends listening early.
 */
class Car4TalkScreen(carContext: CarContext, private val hermes: Car4Hermes, private val chat: Car4Chat?) : Screen(carContext) {
    private enum class Mic { Idle, NoCarMic, NeedsPermission, Listening, NothingHeard, Failed, Sent }

    @Volatile private var mic = Mic.Idle
    @Volatile private var askId: String? = null
    @Volatile private var sendNow = false
    private var recording: Job? = null

    init {
        car4Follow(this, hermes.turn.map { turn -> turn?.takeIf { it.askId == askId }?.let { listOf(it.askId, it.phase, it.heard, it.error) } })
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onCreate(owner: LifecycleOwner) = listen()
            override fun onDestroy(owner: LifecycleOwner) {
                recording?.cancel()
            }
        })
    }

    private fun set(state: Mic) {
        mic = state
        runCatching { invalidate() }
    }

    private fun listen() {
        recording?.cancel()
        askId = null
        sendNow = false
        if (carContext.car4Api() < 5) return set(Mic.NoCarMic)
        if (ContextCompat.checkSelfPermission(carContext, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return set(Mic.NeedsPermission)
        }
        set(Mic.Listening)
        recording = lifecycleScope.launch {
            val heard = withContext(Dispatchers.IO) { record() }
            when (heard) {
                null -> set(Mic.Failed)
                Car4Heard.Nothing -> set(Mic.NothingHeard)
                is Car4Heard.Speech -> {
                    hermes.askSpoken(heard.wav, chat)
                    askId = hermes.turn.value?.askId
                    set(Mic.Sent)
                }
            }
        }
    }

    /** Reads the car's microphone until the request ends; null when it couldn't be used. */
    @SuppressLint("MissingPermission") // listen() checks it first.
    private suspend fun record(): Car4Heard? {
        val audio = carContext.getSystemService(AudioManager::class.java) ?: return null
        val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
            )
            .setOnAudioFocusChangeListener { if (it == AudioManager.AUDIOFOCUS_LOSS) sendNow = true }
            .build()
        // Taken first, so the car's music pauses and isn't recorded with the request.
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return null
        val record = runCatching { CarAudioRecord.create(carContext) }.getOrNull() ?: run {
            audio.abandonAudioFocusRequest(focus)
            return null
        }
        val pcm = ByteArrayOutputStream()
        val buffer = ByteArray(CarAudioRecord.AUDIO_CONTENT_BUFFER_SIZE)
        val ends = Car4Endpointer()
        var state = Car4Endpointer.State.Waiting
        try {
            record.startRecording()
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = record.read(buffer, 0, buffer.size)
                if (read < 0) break
                if (read == 0) continue
                pcm.write(buffer, 0, read)
                val ms = read / 2 * 1000L / CarAudioRecord.AUDIO_CONTENT_SAMPLING_RATE
                state = ends.feed(Car4Wav.rms(buffer, read), ms)
                if (state == Car4Endpointer.State.Ended || state == Car4Endpointer.State.NothingHeard) break
                if (sendNow) break
            }
        } catch (_: IllegalStateException) {
            return null
        } finally {
            runCatching { record.stopRecording() }
            audio.abandonAudioFocusRequest(focus)
        }
        val heard = state == Car4Endpointer.State.Ended || sendNow && state == Car4Endpointer.State.Hearing
        return if (heard && pcm.size() > 0) Car4Heard.Speech(Car4Wav.of(pcm.toByteArray(), CarAudioRecord.AUDIO_CONTENT_SAMPLING_RATE)) else Car4Heard.Nothing
    }

    @Suppress("DEPRECATION") // setTitle / setHeaderAction: the header Car App API level 1 hosts have.
    override fun onGetTemplate(): Template {
        val c = carContext
        val (message, loading, actions) = content(c)
        return MessageTemplate.Builder(message).setTitle(c.getString(R.string.car4_talk)).setHeaderAction(Action.BACK)
            .setLoading(loading)
            .apply { actions.forEach(::addAction) }
            .build()
    }

    private fun action(title: Int, onClick: () -> Unit): Action =
        Action.Builder().setTitle(carContext.getString(title)).setOnClickListener { onClick() }.build()

    private fun content(c: CarContext): Triple<String, Boolean, List<Action>> = when (mic) {
        Mic.Idle -> Triple(c.getString(R.string.car4_listening), true, emptyList())
        Mic.NoCarMic -> Triple(c.getString(R.string.car4_no_car_mic), false, emptyList())
        Mic.NeedsPermission -> Triple(c.getString(R.string.car4_mic_permission), false, listOf(action(R.string.car4_allow) {
            c.requestPermissions(listOf(Manifest.permission.RECORD_AUDIO)) { granted, _ ->
                if (Manifest.permission.RECORD_AUDIO in granted) listen() else set(Mic.NeedsPermission)
            }
        }))
        Mic.Listening -> Triple(c.getString(R.string.car4_listening), false, listOf(
            action(R.string.car4_send) { sendNow = true },
            action(R.string.car4_cancel) {
                recording?.cancel()
                screenManager.pop()
            },
        ))
        Mic.NothingHeard -> Triple(c.getString(R.string.car4_nothing_heard), false, listOf(action(R.string.car4_try_again, ::listen)))
        Mic.Failed -> Triple(c.getString(R.string.car4_mic_failed), false, listOf(action(R.string.car4_try_again, ::listen)))
        Mic.Sent -> turnContent(c)
    }

    private fun turnContent(c: CarContext): Triple<String, Boolean, List<Action>> {
        val turn = hermes.turn.value?.takeIf { it.askId == askId }
        val heard = turn?.heard?.takeIf { it.isNotBlank() }?.let { c.getString(R.string.car4_heard, Car4Text.cut(it, HEARD_CHARS)) }
        return when (turn?.phase) {
            null, ReplyPhase.Transcribing -> Triple(c.getString(R.string.car4_transcribing), true, emptyList())
            ReplyPhase.Sending, ReplyPhase.Working ->
                Triple(listOfNotNull(heard, c.getString(R.string.car4_working)).joinToString("\n"), true, emptyList())
            ReplyPhase.WaitingOnPhone -> Triple(c.getString(R.string.car4_waiting_on_phone), false, listOf(action(R.string.car4_stop) { hermes.stop() }))
            ReplyPhase.Done -> {
                val reply = readAloudText(turn.text).ifBlank { c.getString(R.string.car4_no_reply_text) }
                Triple(Car4Text.cut(reply, REPLY_CHARS), false, listOf(action(R.string.car4_ask_again, ::listen), action(R.string.car4_stop) { hermes.stop() }))
            }
            ReplyPhase.Failed -> Triple(turn.error?.takeIf { it.isNotBlank() } ?: c.getString(R.string.car4_failed), false, listOf(action(R.string.car4_try_again, ::listen)))
        }
    }

    private companion object {
        const val HEARD_CHARS = 120
        const val REPLY_CHARS = 300
    }
}

/** What the car's microphone heard: a request as a WAV, or nothing at all. */
internal sealed interface Car4Heard {
    data object Nothing : Car4Heard
    class Speech(val wav: ByteArray) : Car4Heard
}
