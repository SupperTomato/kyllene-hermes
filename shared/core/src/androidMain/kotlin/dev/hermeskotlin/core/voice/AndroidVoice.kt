package dev.hermeskotlin.core.voice

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AudioEffect
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.util.Log
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import dev.hermeskotlin.core.look4.Look4LipSync
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Records 16 kHz mono PCM with [AudioRecord] and hands it over as WAV, which every speech-to-text
 * provider takes. The level is Desktop's: RMS of the waveform, scaled so 1.0 is loud speech.
 */
class AndroidVoiceRecorder(
    /** How long a microphone may send nothing before the recording fails. */
    private val noAudioMs: Long = NO_AUDIO_MS,
    /** Whether a chained chat holds call routing, which changes the microphone [record] opens. */
    private val route: ChatAudioRoute? = null,
    /** For the audio focus the microphone holds while it's open ([MicAudioFocus]); none without it. */
    private val context: Context? = null,
    /** The neural end of speech for hands-free turns, when Settings › Voice has it on (handsfree/NeuralTurn.kt). */
    private val neuralTurns: dev.hermeskotlin.core.voice.handsfree.NeuralTurnSource? = null,
    /** Voice Match: only the enrolled voice cuts in over a reply, when Settings › Voice has it on. */
    private val voiceMatch: dev.hermeskotlin.core.voice.handsfree.VoiceMatchGate? = null,
    /** voice4: a headset microphone that sends only digital silence is left for the phone's (SilentHeadsetMic.kt). */
    private val silentMicFallback: () -> Boolean = { false },
) : VoiceRecorder, MicFallbackReport {

    /** Which headset microphone was found silent, and the phone's own was used instead ([SilentHeadsetMic]). */
    private val silentHeadset = SilentHeadsetMic(context)

    override fun takeSwitchedToPhoneMic(): Boolean = silentHeadset.takeSwitched()

    @Volatile private var finishRequested = false

    /** What the user's own voice sounds like on this phone, for the levels barge-in works in ([MicLevel]). */
    private val levels = MicLevel()

    override val speechLevel: Float get() = levels.speechLevel

    /**
     * What the phone gave the last barge-in microphone it opened: whether echo cancelling and noise suppression were
     * offered and switched on. Null until one has listened; logged under [EFFECTS_TAG].
     */
    @Volatile var lastEffects: VoiceEffects? = null
        private set

    override fun holdAudioFocus(): () -> Unit = MicAudioFocus.take(context)

    override suspend fun record(activity: VoiceActivity, onLevel: (Float) -> Unit, onSpeech: () -> Unit): Recording =
        recordLive(activity, onLevel, onSpeech) {}

    override suspend fun recordLive(
        activity: VoiceActivity,
        onLevel: (Float) -> Unit,
        onSpeech: () -> Unit,
        onAudio: (ByteArray) -> Unit,
    ): Recording = silentHeadset.record(silentMicFallback()) { phoneMic, watch -> recordOnce(activity, onLevel, onSpeech, onAudio, phoneMic, watch) }

    /** One recording; [phoneMic] asks for the phone's own microphone, [watch] watches a headset's for silence. */
    @SuppressLint("MissingPermission") // The UI asks for RECORD_AUDIO before starting.
    private suspend fun recordOnce(
        activity: VoiceActivity,
        onLevel: (Float) -> Unit,
        onSpeech: () -> Unit,
        onAudio: (ByteArray) -> Unit,
        phoneMic: Boolean,
        watch: Boolean,
    ): Recording = withContext(Dispatchers.IO) {
        finishRequested = false
        // Under a chained chat's call routing, a speech-recognition stream can be given another microphone (the back
        // one on Samsung's speakerphone route) that hears next to nothing until the idle wait ends it (#408). The call
        // microphone the reply is listened over with hears them, so the turn between replies uses it too.
        val callAudio = route?.callAudio() == true
        val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val record = AudioRecord(
            // The phone's own microphone, past a silent headset's: the call source would follow the headset (voice4).
            if (callAudio && !phoneMic) MediaRecorder.AudioSource.VOICE_COMMUNICATION else MediaRecorder.AudioSource.VOICE_RECOGNITION,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBuffer, FRAME_SAMPLES * 2 * 4),
        )
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            error("The microphone isn't available.")
        }
        // Noise suppression, and on the call microphone echo cancelling as over the reply. No automatic gain: it
        // lifts the room's hum in every pause until it reads as talking, and the end of speech is never found.
        val effects = ArrayList<AudioEffect>(2)
        val pcm = ByteArrayOutputStream()
        val frame = ShortArray(FRAME_SAMPLES)
        val bytes = ByteBuffer.allocate(FRAME_SAMPLES * 2).order(ByteOrder.LITTLE_ENDIAN)
        // A hands-free turn with the neural end of speech on: Silero (and Smart Turn) decide; null goes by loudness.
        val neural = if (activity.neuralEnd) runCatching { neuralTurns?.open() }.getOrNull()?.let { dev.hermeskotlin.core.voice.handsfree.NeuralTurnRun(it, this) } else null
        val endOfSpeech = EndOfSpeech(if (neural != null) activity.copy(neural = neural.turn) else activity)
        // The spectrum of each frame, so music, a TV or a fan's hiss don't pass for someone talking.
        val features = VoiceFrameFeatures(SAMPLE_RATE)
        var elapsed = 0L
        // Whatever was playing pauses while the microphone is open, and goes on once it's closed.
        val focus = MicAudioFocus.take(context)
        try {
            // Inside the try, so the recorder is let go whatever they do; one that won't switch on is done without.
            if (callAudio && AcousticEchoCanceler.isAvailable()) runCatching { AcousticEchoCanceler.create(record.audioSessionId) }.getOrNull()?.let(effects::add)
            if (NoiseSuppressor.isAvailable()) runCatching { NoiseSuppressor.create(record.audioSessionId) }.getOrNull()?.let(effects::add)
            effects.forEach { runCatching { it.enabled = true } }
            if (phoneMic) silentHeadset.preferPhoneMic(record)
            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) error("The microphone isn't available.")
            // A headset microphone's first seconds, watched for digital silence (voice4); null for any other.
            val silence = if (watch) silentHeadset.watchFor(record, callAudio) else null
            while (!finishRequested) {
                ensureActive()
                if (!silentHeadset.readWatched(silence) { record.readFrame(frame) { finishRequested } }) break
                silentHeadset.check(silence, frame, elapsed + FRAME_MS)
                bytes.clear()
                var sum = 0.0
                for (sample in frame) {
                    bytes.putShort(sample)
                    sum += sample.toDouble() * sample
                }
                pcm.write(bytes.array())
                // A copy: the frame's buffer is filled again with the next one.
                onAudio(bytes.array().copyOf())
                elapsed += FRAME_MS
                // Desktop measures 8-bit samples (±128) against 42; 16-bit samples are 256 times larger.
                val rms = sqrt(sum / frame.size).toFloat()
                val level = min(1.0, rms / 256.0 / 42.0).toFloat()
                onLevel(level)
                val heardBefore = endOfSpeech.heardSpeech
                val done = endOfSpeech.onFrame(features.of(frame, frame.size, level).let { f -> neural?.frame(frame)?.let { f.copy(speech = it) } ?: f }, elapsed)
                // What the user's own voice sounds like here, where barge-in's levels are measured from.
                if (endOfSpeech.speaking) levels.heard(rms)
                if (endOfSpeech.heardSpeech && !heardBefore) onSpeech()
                if (done) break
            }
        } finally {
            neural?.close()
            runCatching { record.stop() }
            effects.forEach { runCatching { it.release() } }
            record.release()
            focus()
            onLevel(0f)
        }
        Recording(wav(pcm.toByteArray()), "audio/wav", endOfSpeech.heardSpeech || finishRequested && pcm.size() > SAMPLE_RATE / 2)
    }

    override fun finish() {
        finishRequested = true
    }

    /**
     * The call microphone, with the phone's echo cancelling (and noise suppression) on it, so the voice coming out
     * of the speaker is mostly gone from what it hears. The last [BargeIn.PRE_ROLL_MS] are always kept; once
     * someone cuts in, the recording goes on from there until they pause.
     */
    @SuppressLint("MissingPermission") // Only during a voice chat, which asked for RECORD_AUDIO.
    override suspend fun listenOver(
        bargeIn: BargeIn,
        playing: () -> Boolean,
        onTrip: () -> Unit,
        onLevel: (Float) -> Unit,
        onListening: () -> Unit,
        onMeter: (Float) -> Unit,
    ): Recording? =
        withContext(Dispatchers.IO) {
            finishRequested = false
            // Call mode the system dropped is taken up again before the microphone opens, not under it by the reply.
            route?.callAudio()
            val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val record = try {
                AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(minBuffer, FRAME_SAMPLES * 2 * 4),
                )
            } catch (_: Exception) {
                return@withContext null
            }
            if (record.state != AudioRecord.STATE_INITIALIZED) {
                record.release()
                return@withContext null
            }
            val effects = ArrayList<AudioEffect>(2)
            val frame = ShortArray(FRAME_SAMPLES)
            val preRoll = ArrayDeque<ByteArray>()
            val preRollFrames = (BargeIn.PRE_ROLL_MS / FRAME_MS).toInt()
            val pcm = ByteArrayOutputStream()
            var elapsed = 0L
            var tripped = false
            /** The loudest since the trip, as RMS: if they went on talking, it's what their voice sounds like. */
            var peakRms = 0f
            // Voice Match: a trip is only someone cutting in once their voice is checked (VoiceMatchCutIn.kt).
            val match = voiceMatch?.let { dev.hermeskotlin.core.voice.handsfree.VoiceMatchCutIn(it, this) }
            val focus = MicAudioFocus.take(context)
            try {
                // Inside the try, so the recorder is let go whatever they do; one that won't switch on is done without.
                val echoOffered = AcousticEchoCanceler.isAvailable()
                val echo = if (echoOffered) runCatching { AcousticEchoCanceler.create(record.audioSessionId) }.getOrNull() else null
                echo?.let(effects::add)
                val suppressOffered = NoiseSuppressor.isAvailable()
                val suppress = if (suppressOffered) runCatching { NoiseSuppressor.create(record.audioSessionId) }.getOrNull() else null
                suppress?.let(effects::add)
                effects.forEach { runCatching { it.enabled = true } }
                // Best-effort on every phone: whether a cut-in competes with the voice or only with its echo.
                lastEffects = VoiceEffects(
                    echoCancelAvailable = echoOffered,
                    echoCancelEnabled = runCatching { echo?.enabled }.getOrNull() == true,
                    noiseSuppressAvailable = suppressOffered,
                    noiseSuppressEnabled = runCatching { suppress?.enabled }.getOrNull() == true,
                )
                if (runCatching { Log.isLoggable(EFFECTS_TAG, Log.DEBUG) }.getOrDefault(false)) Log.d(EFFECTS_TAG, "barge-in microphone: $lastEffects")
                record.startRecording()
                if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) return@withContext null
                onListening()
                while (true) {
                    ensureActive()
                    if (!record.readFrame(frame) { tripped && finishRequested }) break
                    val bytes = ByteBuffer.allocate(frame.size * 2).order(ByteOrder.LITTLE_ENDIAN)
                    var sum = 0.0
                    for (sample in frame) {
                        bytes.putShort(sample)
                        sum += sample.toDouble() * sample
                    }
                    elapsed += FRAME_MS
                    val rms = sqrt(sum / frame.size).toFloat()
                    // Against what this microphone gives, not a fixed count of full scale: quiet speech from a phone
                    // lying on a table reads under every bar there is on the old scale, and never cuts in.
                    val level = levels.level(rms)
                    onMeter(level)
                    if (tripped) {
                        if (rms > peakRms) peakRms = rms
                        pcm.write(bytes.array())
                        onLevel(level)
                    } else {
                        preRoll.addLast(bytes.array())
                        if (preRoll.size > preRollFrames) preRoll.removeFirst()
                    }
                    val step = bargeIn.onFrame(level, elapsed, playing())
                    when (step) {
                        BargeIn.Step.Tripped -> {
                            tripped = true
                            // Send now counts from here: one asked before anyone cut in isn't about what they say.
                            finishRequested = false
                            preRoll.forEach(pcm::write)
                            preRoll.clear()
                            if (match == null) onTrip() else match.tripped(elapsed)
                        }
                        BargeIn.Step.Done, BargeIn.Step.Waiting, BargeIn.Step.Hearing -> Unit
                    }
                    when (match?.verdict(elapsed, { pcm.toByteArray() }, done = step == BargeIn.Step.Done)) {
                        true -> onTrip()
                        false -> {
                            // Not the enrolled voice: nobody cut in, and it listens on over the reply.
                            bargeIn.untrip()
                            tripped = false
                            peakRms = 0f
                            pcm.reset()
                            continue
                        }
                        null -> Unit
                    }
                    // Still being checked: the reply has not held yet, so the end of what they said waits for it.
                    if (step == BargeIn.Step.Done && match?.checking != true) break
                    // Send now, once it has heard them.
                    if (tripped && finishRequested) break
                }
                // Someone who went on talking once the voice held was really there: on this microphone, that is what
                // their voice sounds like, and the bar is measured against it from here on.
                if (bargeIn.spoke) levels.heard(peakRms)
            } finally {
                match?.close()
                runCatching { record.stop() }
                // One that throws mustn't keep the microphone from being let go.
                effects.forEach { runCatching { it.release() } }
                record.release()
                focus()
                onLevel(0f)
            }
            Recording(wav(pcm.toByteArray()), "audio/wav", heardSpeech = bargeIn.spoke || finishRequested)
        }

    /**
     * Fills [frame] with the next 20 ms, or returns false once [stop] says so. Reads don't block, so cancelling (and
     * Finish) reach the caller even when the microphone stops sending; a whole frame each time keeps the level and
     * the speech timers measuring 20 ms steps.
     */
    private suspend fun AudioRecord.readFrame(frame: ShortArray, stop: () -> Boolean): Boolean {
        var filled = 0
        var lastAudioAt = System.nanoTime()
        while (filled < frame.size) {
            currentCoroutineContext().ensureActive()
            if (stop()) return false
            val read = read(frame, filled, frame.size - filled, AudioRecord.READ_NON_BLOCKING)
            when {
                read == AudioRecord.ERROR_DEAD_OBJECT -> error("The microphone was disconnected.")
                read < 0 -> error("Couldn't read from the microphone (error $read).")
                read > 0 -> {
                    filled += read
                    lastAudioAt = System.nanoTime()
                }
                (System.nanoTime() - lastAudioAt) / NANOS_PER_MS >= noAudioMs -> error("The microphone stopped sending audio.")
                else -> delay(FRAME_MS / 2)
            }
        }
        return true
    }

    private fun wav(pcm: ByteArray): ByteArray {
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(36 + pcm.size)
            put("WAVE".toByteArray())
            put("fmt ".toByteArray())
            putInt(16)
            putShort(1) // PCM
            putShort(1) // mono
            putInt(SAMPLE_RATE)
            putInt(SAMPLE_RATE * 2)
            putShort(2)
            putShort(16)
            put("data".toByteArray())
            putInt(pcm.size)
        }
        return header.array() + pcm
    }

    private companion object {
        const val SAMPLE_RATE = LIVE_SAMPLE_RATE
        const val NANOS_PER_MS = 1_000_000L
        /** logcat tag for what the phone gave the microphone: `adb shell setprop log.tag.LunaVoice DEBUG`. */
        const val EFFECTS_TAG = "LunaVoice"
        const val NO_AUDIO_MS = 5_000L

        /** 20 ms frames: fine-grained enough for the silence timer. */
        const val FRAME_SAMPLES = SAMPLE_RATE / 50
        const val FRAME_MS = 20L
    }
}

/**
 * Plays each reply clip from a cache file with [MediaPlayer], and streamed speech straight into an
 * [AudioTrack] as it arrives, as speech on the media volume outside a chained voice chat ([spokenReplyAttributes]).
 */
class AndroidSpeechPlayer(
    private val context: Context,
    /** Tells the recorder whether this player holds call routing for a chained chat. */
    route: ChatAudioRoute = ChatAudioRoute(),
    /** How the phone's own voice speaks (Settings › Voice): its engine, rate and pitch. */
    tuning: () -> DeviceSpeechTuning = { DeviceSpeechTuning() },
) : SpeechPlayer, DeviceSpeech, VoiceHeadsetAudio, PlaybackVolume, PhrasedDeviceSpeech, DeviceVoiceList, CushionedSpeechPlayer, ClipTransport, OutputPriming {
    /** voice4: silence on the reply's stream until its first audio, where a locked voice chat asks (ReplyOutputPrimer). */
    private val outputPrimer = ReplyOutputPrimer({ AndroidOutputPrimer(speechAttributes()) })

    override fun primeReply(): Boolean = outputPrimer.begin()

    override fun stopPriming() = outputPrimer.end()

    /** The phone's own voice, for when the gateway can't voice a reply; it plays where the gateway's would. */
    private val deviceSpeech = AndroidDeviceSpeech(context, tuning) { speechAttributes() }

    override suspend fun speakOnDevice(text: String): Boolean = deviceSpeech.speakOnDevice(text)

    // Each phrase in a voice for its language, and the voices to pick from (DeviceSpeechPhrases.kt).
    override suspend fun speakPhrases(plan: DeviceSpeechPlan): Boolean = deviceSpeech.speakPhrases(plan)

    override fun spokenLanguages(): List<String> = deviceSpeech.spokenLanguages()

    override suspend fun detectLanguages(texts: List<String>): List<String?> = deviceSpeech.detectLanguages(texts)

    override suspend fun voices(engine: String?): List<DeviceVoiceInfo> = deviceSpeech.voices(engine)

    override suspend fun preview(text: String, name: String, engine: String?): Boolean = deviceSpeech.preview(text, name, engine)

    // The volume the next reply plays at, where it plays (AndroidSpokenVolume.kt).
    override fun spokenVolume(): Float? = spokenVolumeOf(audioManager, callRoutingHeld())

    override fun raiseSpokenVolume() = raiseSpokenVolumeOf(audioManager, callRoutingHeld())

    override suspend fun playRingback() {
        val bytes = withContext(Dispatchers.IO) { context.assets.open("call_ringback.wav").use { it.readBytes() } }
        play(SpokenAudio(bytes, "audio/wav"))
    }

    private val lock = Any()
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val main = Handler(Looper.getMainLooper())
    /**
     * Each chained chat open, with whether it has talk-over on, whether it may play as a call through a headset, and
     * what to do if what it plays through goes away. The chat, a phone call and the assistant panel share this player.
     */
    private class ChatAudio(val talkOver: Boolean, val callAudio: Boolean, val onOutputLost: () -> Unit)
    private val chatAudioOwners = mutableMapOf<Any, ChatAudio>()
    /** Puts the usual route back; set while the chained chats have call routing. */
    private var restoreChatAudio: (() -> Unit)? = null
    /** Where the held call routing goes ([VoiceHeadsetRouting.Route.Usual] while none is held). */
    private var heldRoute = VoiceHeadsetRouting.Route.Usual
    /** The headset device the held call routing was sent to, until its call channel is seen open. */
    private var headsetPending: AudioDeviceInfo? = null
    /** Decides each route, and when what the chats play through has gone. */
    private val tracker = VoiceHeadsetRouting.Tracker()
    /** Read aloud's listeners for audio about to move to the speaker ([watchOutput]). */
    private val outputWatchers = mutableSetOf<() -> Unit>()
    private var listeningForNoise = false
    /**
     * Android's warning that audio is about to move to the phone's speaker (headphones unplugged, a Bluetooth sink
     * gone), which can come before the device callback: open chats are silenced on it, and Read aloud is told.
     * Exported, as the docs advise for system broadcasts; a forged one can only stop this app's own voice.
     */
    private val becomingNoisy = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != AudioManager.ACTION_AUDIO_BECOMING_NOISY) return
            val lost = mutableListOf<() -> Unit>()
            synchronized(lock) {
                if (tracker.becomingNoisy(open = chatAudioOwners.isNotEmpty()) == VoiceHeadsetRouting.Step.Silence) silence(lost)
                lost += outputWatchers
            }
            lost.forEach { runCatching { it() } }
        }
    }
    /** Headphones or earbuds that come or go during a chained chat change its route, or end it when it played there. */
    private val outputsChanged = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) = reroute()
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = reroute()
    }

    init {
        route.check = { callRoutingHeld() }
    }

    /**
     * Whether call routing is held, taken up again first if the system dropped it. Asked before every listen and
     * reply, so a route that didn't take isn't tried again here: that waits for the outputs to change.
     */
    private fun callRoutingHeld(): Boolean = synchronized(lock) {
        if (restoreChatAudio != null) reroute()
        restoreChatAudio != null
    }

    /** Held ([hold]): what plays now is paused, and what's ready meanwhile waits to start. */
    private var holding = false
    /**
     * Silenced ([silence]): what the chats were playing through went away and the stream would now go to the phone's
     * speaker, so nothing may make sound: no let-go hold, no new clip or stream, no clip that gets ready. Let go once the
     * chats have all closed and nothing that began before is still playing.
     */
    private var muted = false
    /** [play] and [playPcm] calls running now. */
    private var playing = 0
    /** Ends the clip being played now, quietly, when it's silenced. */
    private var endClip: (() -> Unit)? = null
    private var track: AudioTrack? = null
    /** A clip once it's ready to play. */
    private var clip: MediaPlayer? = null
    /** Read aloud's speed for clips (ClipTransport), 1 being normal. */
    @Volatile private var clipSpeed = 1f
    /** Where the next clip starts, in ms ([startNextClipAt]); 0 from its start. */
    private var nextClipStart = 0L

    override fun clipPosition(): ClipPosition? = synchronized(lock) {
        clip?.let { player -> runCatching { ClipPosition(player.currentPosition.toLong(), player.duration.toLong()) }.getOrNull() }?.takeIf { it.durationMs > 0 }
    }

    override fun seekClip(positionMs: Long): Boolean = synchronized(lock) {
        clip?.let { player -> runCatching { player.seekTo(positionMs.coerceAtLeast(0).toInt()) }.isSuccess } ?: false
    }

    override fun startNextClipAt(positionMs: Long) = synchronized(lock) { nextClipStart = positionMs.coerceAtLeast(0) }

    override fun setClipSpeed(speed: Float): Boolean {
        clipSpeed = speed.coerceIn(0.5f, 2f)
        synchronized(lock) { clip?.let { if (it.isPlaying) applySpeed(it) } }
        return true
    }

    /**
     * The clip at [clipSpeed], pitch kept; only on one that's playing, as setting a speed on a paused player starts it.
     * Under [lock].
     */
    private fun applySpeed(player: MediaPlayer) {
        runCatching { player.playbackParams = player.playbackParams.setSpeed(clipSpeed) }
    }

    /** Lets [muted] go once nothing silenced can still sound. Under [lock]. */
    private fun releaseMute() {
        if (muted && chatAudioOwners.isEmpty() && playing == 0) muted = false
    }

    /** As [chainedChatAudio] with talk-over on, for a caller that doesn't know about headsets. */
    override fun chainedChatAudio(): () -> Unit = chainedChatAudio(talkOver = true, callAudio = false) {}

    /**
     * Every chained chat comes here, talk-over on or not. A headset with a microphone (Bluetooth SCO or LE, a wired or
     * USB headset, a car's hands-free) takes it as a call where [callAudio] allows: call routing to it, so the recorder
     * listens through its microphone and the voice plays in it. Music-only earphones and other outputs keep their usual
     * route; on the phone's own speaker, talk-over gets call routing for its echo cancelling. If what it plays through
     * goes away mid-chat, what plays stops at once and [onOutputLost] is told; nothing moves to the phone's speaker. The
     * returned close action is safe to call again; the route goes back once every chat has closed.
     */
    override fun chainedChatAudio(talkOver: Boolean, callAudio: Boolean, onOutputLost: () -> Unit): () -> Unit = synchronized(lock) {
        val owner = Any()
        if (chatAudioOwners.isEmpty()) runCatching { audioManager.registerAudioDeviceCallback(outputsChanged, main) }
        chatAudioOwners[owner] = ChatAudio(talkOver, callAudio, onOutputLost)
        listenForNoise()
        reroute()
        return@synchronized {
            synchronized(lock) {
                // An old chat's finally must not restore under a newer one, here or in another controller.
                if (chatAudioOwners.remove(owner) != null && chatAudioOwners.isEmpty()) {
                    runCatching { audioManager.unregisterAudioDeviceCallback(outputsChanged) }
                    reroute()
                    releaseMute()
                    listenForNoise()
                }
            }
        }
    }

    /** A headset's call channel takes a moment to open (a car's can take seconds); what plays before it is lost. */
    override suspend fun awaitRoute() {
        val device = synchronized(lock) { headsetPending } ?: return
        val reached = withTimeoutOrNull(HEADSET_WAIT_MS) {
            while (Build.VERSION.SDK_INT >= 31 && audioManager.communicationDevice?.id != device.id) delay(HEADSET_POLL_MS)
        } != null
        synchronized(lock) {
            if (headsetPending !== device) return
            headsetPending = null
            // It didn't open in time: the chats have the usual route instead, as they would without a headset.
            if (!reached) {
                tracker.refused()
                reroute()
            }
        }
    }

    override fun headsetMicUnavailable(): Boolean = synchronized(lock) { VoiceHeadsetRouting.micUnavailable(VoiceHeadsetPorts.of(audioManager)) }

    override fun earphonesConnected(): Boolean = synchronized(lock) { VoiceHeadsetPorts.of(audioManager).privateOutput }

    override fun watchOutput(onLost: () -> Unit): () -> Unit = synchronized(lock) {
        outputWatchers += onLost
        listenForNoise()
        return@synchronized {
            synchronized(lock) {
                outputWatchers -= onLost
                listenForNoise()
            }
        }
    }

    /** The becoming-noisy warning is listened for while a chat or a reading wants it. Under [lock]. */
    private fun listenForNoise() {
        val wanted = chatAudioOwners.isNotEmpty() || outputWatchers.isNotEmpty()
        if (wanted == listeningForNoise) return
        listeningForNoise = wanted
        runCatching {
            if (wanted) {
                ContextCompat.registerReceiver(context, becomingNoisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_EXPORTED)
            } else {
                context.unregisterReceiver(becomingNoisy)
            }
        }
    }

    /** The route for the chats open now ([VoiceHeadsetRouting.Tracker]), or silence when what they played through went. */
    private fun reroute() {
        val lost = mutableListOf<() -> Unit>()
        synchronized(lock) {
            val owners = chatAudioOwners.values
            val step = tracker.change(
                open = owners.isNotEmpty(),
                talkOver = owners.any { it.talkOver },
                ports = VoiceHeadsetPorts.of(audioManager),
                callAudio = owners.any { it.callAudio },
            )
            when (step) {
                VoiceHeadsetRouting.Step.Silence -> silence(lost)
                is VoiceHeadsetRouting.Step.Use -> {
                    applyRoute(step.route)
                    tracker.held(heldRoute)
                }
            }
        }
        lost.forEach { runCatching { it() } }
    }

    /** Stops what plays now, lets the routing go, and collects the chats to tell into [lost]. Under [lock]. */
    private fun silence(lost: MutableList<() -> Unit>) {
        // First: from here on nothing this player holds or starts makes sound.
        muted = true
        runCatching { track?.pause(); track?.flush() }
        runCatching { clip?.let { if (it.isPlaying) it.pause() } }
        endClip?.let { endClip = null; runCatching { it() } }
        restoreChatAudio?.invoke()
        restoreChatAudio = null
        heldRoute = VoiceHeadsetRouting.Route.Usual
        headsetPending = null
        tracker.held(heldRoute)
        chatAudioOwners.values.mapTo(lost) { it.onOutputLost }
    }

    /** Call routing to [wanted] while the chats want it, the usual route otherwise. Under [lock]. */
    @Suppress("DEPRECATION")
    private fun applyRoute(wanted: VoiceHeadsetRouting.Route) {
        val held = restoreChatAudio
        if (wanted != VoiceHeadsetRouting.Route.Usual && held != null && wanted == heldRoute) {
            // The system puts the mode back to normal once no call audio has played or listened for a few seconds,
            // as between a reply and the next turn (#408). Held routing is taken up again from there, or let go if it
            // won't take; a mode someone else holds, such as a phone call ringing or in progress, is left alone.
            if (audioManager.mode != AudioManager.MODE_NORMAL) return
            if (!runCatching { callRouting(wanted) }.getOrDefault(false)) {
                held()
                restoreChatAudio = null
                heldRoute = VoiceHeadsetRouting.Route.Usual
            }
            return
        }
        if (wanted == VoiceHeadsetRouting.Route.Usual && held == null) return
        // Another route than the one held: back to the usual one first, then the new one from there.
        if (held != null) {
            held()
            restoreChatAudio = null
            heldRoute = VoiceHeadsetRouting.Route.Usual
            headsetPending = null
        }
        if (wanted == VoiceHeadsetRouting.Route.Usual) return
        val mode = audioManager.mode
        val speaker = audioManager.isSpeakerphoneOn
        val restore = {
            // Each step on its own: a chat's end must never throw.
            runCatching { if (Build.VERSION.SDK_INT >= 31) audioManager.clearCommunicationDevice() else audioManager.isSpeakerphoneOn = speaker }
            runCatching { audioManager.mode = mode }
            Unit
        }
        try {
            check(callRouting(wanted))
            restoreChatAudio = restore
            heldRoute = wanted
        } catch (_: Exception) {
            restore()
        }
    }

    /** Call mode on [to]: the headset talked through, or the phone's speaker; false (or a throw) when it can't be. */
    @Suppress("DEPRECATION")
    private fun callRouting(to: VoiceHeadsetRouting.Route): Boolean {
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        if (Build.VERSION.SDK_INT >= 31) {
            val device = if (to == VoiceHeadsetRouting.Route.Headset) VoiceHeadsetPorts.callHeadset(audioManager)
                else audioManager.availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
            val set = device != null && audioManager.setCommunicationDevice(device)
            if (set && to == VoiceHeadsetRouting.Route.Headset && audioManager.communicationDevice?.id != device?.id) headsetPending = device
            return set
        }
        if (to == VoiceHeadsetRouting.Route.Headset) return false
        audioManager.isSpeakerphoneOn = true
        return true
    }

    /** Call audio while a chained chat has call routing, media speech otherwise ([spokenReplyAttributes]). */
    // A reply after a quiet spell finds call mode taken up again first.
    private fun speechAttributes() = spokenReplyAttributes(callAudio = callRoutingHeld())

    override fun hold(on: Boolean): Boolean {
        synchronized(lock) {
            holding = on
            // Silenced, a let-go hold stays silent.
            if (muted && !on) return true
            track?.let { runCatching { if (on) it.pause() else it.play() } }
            clip?.let { runCatching { if (on) { if (it.isPlaying) it.pause() } else if (!it.isPlaying) { it.start(); if (clipSpeed != 1f) applySpeed(it) } } }
        }
        return true
    }

    /** The text sent to the voice so far, for the next stream to cushion itself by ([cushionNextStream]). */
    @Volatile private var nextStreamText: (() -> Int)? = null

    override fun cushionNextStream(textChars: () -> Int) {
        nextStreamText = textChars
    }

    override suspend fun playPcm(sampleRate: Int, channels: Int, chunks: ReceiveChannel<ByteArray>, onSound: (Boolean) -> Unit) {
        // Real audio is ready: the priming silence stops before its track starts (voice4).
        outputPrimer.firstAudio()
        // Only the stream it was asked for: cues and tones after it play as they always did.
        val cushionText = nextStreamText.also { nextStreamText = null }
        // Counted while it runs, so the silence outlasts it; silenced already, it plays nothing.
        if (!synchronized(lock) { playing++; !muted }) return synchronized(lock) { playing--; releaseMute() }
        try {
            if (cushionText != null && channels in 1..2 && StreamedPcmUpsampler.trackRate(sampleRate) % sampleRate == 0) {
                streamCushioned(sampleRate, channels, chunks, onSound, cushionText)
            } else {
                streamPcm(sampleRate, channels, chunks, onSound)
            }
        } finally {
            synchronized(lock) { playing--; releaseMute() }
        }
    }

    private suspend fun streamPcm(sampleRate: Int, channels: Int, chunks: ReceiveChannel<ByteArray>, onSound: (Boolean) -> Unit) = coroutineScope {
        val mask = when (channels) {
            1 -> AudioFormat.CHANNEL_OUT_MONO
            2 -> AudioFormat.CHANNEL_OUT_STEREO
            else -> error("Can't play $channels-channel speech.")
        }
        // A frame is a 16-bit sample for each channel.
        val frameBytes = 2 * channels
        val track = AudioTrack.Builder()
            .setAudioAttributes(speechAttributes())
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(mask)
                    .build(),
            )
            // Half a second of room: enough to ride out the network's hiccups, little enough to stop at once.
            .setBufferSizeInBytes(maxOf(AudioTrack.getMinBufferSize(sampleRate, mask, AudioFormat.ENCODING_PCM_16BIT), sampleRate * channels))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        // Frames handed to the track; the head position counts the ones already heard.
        val written = AtomicLong()
        fun played(): Long = track.playbackHeadPosition.toLong() and 0xFFFF_FFFFL
        val mouth = if (Look4LipSync.observed) Look4TrackMouth(track.sampleRate, track.channelCount, ::played) {
            synchronized(lock) { holding || muted }
        } else null
        val sound = launch(Dispatchers.Default) {
            var on = false
            var quietSince = 0L
            while (true) {
                val now = System.currentTimeMillis()
                val pending = played() < written.get()
                if (pending && !on) {
                    on = true
                    onSound(true)
                } else if (!pending && on) {
                    if (quietSince == 0L) quietSince = now
                    // The short gaps between sentences aren't the voice stopping.
                    if (now - quietSince >= QUIET_MS) {
                        on = false
                        onSound(false)
                    }
                }
                if (pending) quietSince = 0L
                delay(POLL_MS)
            }
        }
        try {
            withContext(Dispatchers.IO) {
                synchronized(lock) {
                    this@AndroidSpeechPlayer.track = track
                    // Held, it fills its buffer and waits to be let go. Silenced meanwhile, it never plays.
                    if (!holding && !muted) track.play()
                }
                // Provider chunks needn't end on a whole frame; what's left over waits for the next chunk.
                var carry = ByteArray(0)
                for (chunk in chunks) {
                    // Silenced, the rest of the reply isn't written, nor the track played out.
                    if (synchronized(lock) { muted }) break
                    val bytes = if (carry.isEmpty()) chunk else carry + chunk
                    val usable = bytes.size - bytes.size % frameBytes
                    carry = bytes.copyOfRange(usable, bytes.size)
                    var offset = 0
                    while (offset < usable) {
                        ensureActive()
                        val n = track.write(bytes, offset, usable - offset, AudioTrack.WRITE_NON_BLOCKING)
                        if (n < 0) error("Couldn't play the reply ($n).")
                        mouth?.feed(bytes, offset, n)
                        offset += n
                        written.addAndGet(n.toLong() / frameBytes)
                        if (n == 0) delay(WRITE_WAIT_MS)
                    }
                }
                // Stopping plays out what the track holds; silenced, it's let go unplayed instead (finally).
                if (synchronized(lock) { muted }) return@withContext
                // What the track still holds, counted before stopping: a stopped track's position can read 0, so
                // waiting for it to catch up would sit through the whole reply's length again in silence.
                val left = (written.get() - played()).coerceAtLeast(0)
                // Nor can it tell sound from silence any more: what's showing now stays until the end.
                sound.cancelAndJoin()
                // Stopping a streaming track plays out what it holds first. Held meanwhile, it pauses where it is and
                // goes on when let go, so the wait does too.
                mouth?.draining(written.get() - left)
                track.stop()
                var draining = left * 1000 / sampleRate + DRAIN_SLACK_MS
                while (draining > 0) {
                    val step = min(draining, DRAIN_STEP_MS)
                    delay(step)
                    if (synchronized(lock) { muted }) break
                    if (!synchronized(lock) { holding }) {
                        draining -= step
                        mouth?.advance(step)
                    }
                }
            }
        } finally {
            withContext(NonCancellable) { sound.cancelAndJoin() }
            mouth?.end()
            onSound(false)
            synchronized(lock) { if (this@AndroidSpeechPlayer.track === track) this@AndroidSpeechPlayer.track = null }
            runCatching {
                track.pause()
                track.flush()
            }
            track.release()
        }
    }

    /**
     * A streamed reply as keryx's PcmPlayer plays one (measured on a Galaxy): converted to the 48 kHz (or 44.1 kHz)
     * stereo music apps feed the audio server, a small standard buffer, the start threshold set to the opening cushion
     * (Android 12+; a stream track otherwise waits for its whole buffer, and a short reply was never heard), play()
     * before the first write, and each stretch's opening held until there's enough to play through
     * ([StreamedSpeechCushion]), the cushion sized from the pace learned so far and the text still to be voiced.
     */
    private suspend fun streamCushioned(
        sampleRate: Int,
        channels: Int,
        chunks: ReceiveChannel<ByteArray>,
        onSound: (Boolean) -> Unit,
        textChars: () -> Int,
    ) = coroutineScope {
        val trackRate = StreamedPcmUpsampler.trackRate(sampleRate)
        val upsampler = StreamedPcmUpsampler(sampleRate, trackRate, channels)
        val cushion = StreamedSpeechCushion(sampleRate * channels * 2, textChars) { android.os.SystemClock.elapsedRealtime() }
        val minimum = AudioTrack.getMinBufferSize(trackRate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        val track = AudioTrack.Builder()
            .setAudioAttributes(speechAttributes())
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(trackRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build(),
            )
            // Small and standard, like a music player's (at least 200 ms): the pacing is the cushion's, not the buffer's.
            .setBufferSizeInBytes(maxOf(minimum * 2, trackRate * 4 / 5))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        if (Build.VERSION.SDK_INT >= 31) {
            runCatching { track.setStartThresholdInFrames(minOf(track.bufferSizeInFrames, (trackRate * StreamedSpeechCushion.PREBUFFER_MS / 1000).toInt())) }
        }
        // Frames handed to the track (stereo: 4 bytes a frame); the head position counts the ones already heard.
        val written = AtomicLong()
        fun played(): Long = track.playbackHeadPosition.toLong() and 0xFFFF_FFFFL
        val mouth = if (Look4LipSync.observed) Look4TrackMouth(track.sampleRate, track.channelCount, ::played) {
            synchronized(lock) { holding || muted }
        } else null
        fun queuedMs(): Long = (written.get() - played()).coerceAtLeast(0) * 1000 / trackRate
        val sound = launch(Dispatchers.Default) {
            var on = false
            var quietSince = 0L
            while (true) {
                val now = System.currentTimeMillis()
                val pending = played() < written.get()
                if (pending && !on) {
                    on = true
                    onSound(true)
                } else if (!pending && on) {
                    if (quietSince == 0L) quietSince = now
                    if (now - quietSince >= QUIET_MS) {
                        on = false
                        onSound(false)
                    }
                }
                if (pending) quietSince = 0L
                delay(POLL_MS)
            }
        }
        suspend fun write(input: ByteArray) {
            val bytes = upsampler.convert(input)
            var offset = 0
            while (offset < bytes.size) {
                ensureActive()
                val n = track.write(bytes, offset, bytes.size - offset, AudioTrack.WRITE_NON_BLOCKING)
                if (n < 0) error("Couldn't play the reply ($n).")
                mouth?.feed(bytes, offset, n)
                offset += n
                written.addAndGet(n.toLong() / 4)
                if (n == 0) delay(WRITE_WAIT_MS)
            }
        }
        try {
            withContext(Dispatchers.IO) {
                // play() first, then the cushion: a write into a track not yet started can park in the HAL.
                synchronized(lock) {
                    this@AndroidSpeechPlayer.track = track
                    if (!holding && !muted) track.play()
                }
                for (chunk in chunks) {
                    if (synchronized(lock) { muted }) break
                    cushion.offer(chunk, queuedMs())?.let { write(it) }
                }
                if (synchronized(lock) { muted }) return@withContext
                cushion.finish()?.let { write(it) }
                cushion.learn(textChars())
                val left = (written.get() - played()).coerceAtLeast(0)
                sound.cancelAndJoin()
                mouth?.draining(written.get() - left)
                track.stop()
                var draining = left * 1000 / trackRate + DRAIN_SLACK_MS
                while (draining > 0) {
                    val step = min(draining, DRAIN_STEP_MS)
                    delay(step)
                    if (synchronized(lock) { muted }) break
                    if (!synchronized(lock) { holding }) {
                        draining -= step
                        mouth?.advance(step)
                    }
                }
            }
        } finally {
            withContext(NonCancellable) { sound.cancelAndJoin() }
            mouth?.end()
            onSound(false)
            synchronized(lock) { if (this@AndroidSpeechPlayer.track === track) this@AndroidSpeechPlayer.track = null }
            runCatching {
                track.pause()
                track.flush()
            }
            track.release()
        }
    }

    override suspend fun play(audio: SpokenAudio) {
        outputPrimer.firstAudio()
        // Counted while it runs, so the silence outlasts it; silenced already, it plays nothing.
        if (!synchronized(lock) { playing++; !muted }) return synchronized(lock) { playing--; releaseMute() }
        try {
            playClip(audio)
        } finally {
            synchronized(lock) { playing--; releaseMute() }
        }
    }

    private suspend fun playClip(audio: SpokenAudio) = coroutineScope {
        val extension = when {
            "ogg" in audio.mimeType || "opus" in audio.mimeType -> "ogg"
            "wav" in audio.mimeType -> "wav"
            "flac" in audio.mimeType -> "flac"
            else -> "mp3"
        }
        val file = withContext(Dispatchers.IO) {
            File.createTempFile("hermes-speech-", ".$extension", context.cacheDir).apply { writeBytes(audio.bytes) }
        }
        val player = MediaPlayer()
        val meter = if (Look4LipSync.observed) launch(Dispatchers.IO) {
            fun position(): Long = synchronized(lock) {
                if (clip === player && !holding && !muted) player.currentPosition.toLong() else -1L
            }
            var mouth: Look4LipSync.Stream? = null
            try {
                mouth = look4WavMouth(audio.bytes, ::position)
                if (mouth == null) withTimeoutOrNull(4_000L) { look4DecodeClipMouth(file, ::position) { mouth = it } }
                awaitCancellation()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // The optional meter cannot interrupt speaking when a codec refuses the clip.
            } finally {
                mouth?.end()
            }
        } else null
        try {
            suspendCancellableCoroutine { continuation ->
                player.setAudioAttributes(speechAttributes())
                player.setOnCompletionListener {
                    // Done: letting go of a hold mustn't start it over.
                    synchronized(lock) { if (clip === player) clip = null }
                    if (continuation.isActive) continuation.resume(Unit)
                }
                player.setOnErrorListener { _, what, _ ->
                    if (continuation.isActive) continuation.resumeWithException(IllegalStateException("Couldn't play the reply ($what)."))
                    true
                }
                player.setDataSource(file.absolutePath)
                // Silenced, the clip ends quietly here rather than waiting for a completion that won't come.
                val endQuietly = { if (continuation.isActive) continuation.resume(Unit) }
                player.setOnPreparedListener {
                    synchronized(lock) {
                        // A clip that's done already (silenced, or cancelled) is never started by a late callback.
                        if (!continuation.isActive) return@synchronized
                        clip = it
                        // Read aloud's jump back or on starts this clip part of the way in.
                        val at = nextClipStart
                        nextClipStart = 0
                        if (at > 0) runCatching { it.seekTo(at.toInt()) }
                        when {
                            muted -> endQuietly()
                            !holding -> {
                                it.start()
                                if (clipSpeed != 1f) applySpeed(it)
                            }
                        }
                    }
                }
                synchronized(lock) { endClip = endQuietly }
                player.prepareAsync()
                continuation.invokeOnCancellation { runCatching { player.stop() } }
            }
        } finally {
            synchronized(lock) {
                if (clip === player) clip = null
                endClip = null
            }
            withContext(NonCancellable) { meter?.cancelAndJoin() }
            player.release()
            file.delete()
        }
    }

    private companion object {
        const val POLL_MS = 50L
        const val QUIET_MS = 600L
        const val WRITE_WAIT_MS = 10L
        const val DRAIN_SLACK_MS = 400L
        /** How often the drain looks whether it's held. */
        const val DRAIN_STEP_MS = 50L

        /** How long a headset's call channel gets to open before the chat has the usual route instead. */
        const val HEADSET_WAIT_MS = 2_000L
        const val HEADSET_POLL_MS = 50L
    }
}

/**
 * How a spoken reply plays: as speech on the media volume, the one the volume keys turn while it plays (Read aloud's
 * media session has the same), or as call audio while a chained chat holds call routing ([callAudio]).
 *
 * Not `USAGE_ASSISTANT`: from Android 17 (`streamAssistantNotAliasedToMusic`) that is a volume of its own, which the
 * volume keys reach only for the phone's assistant app. It sat at 0 on a Galaxy's speaker and earpiece, so every reply
 * played, started and finished in silence however far the volume was turned up.
 */
fun spokenReplyAttributes(callAudio: Boolean = false): AudioAttributes = AudioAttributes.Builder()
    .setUsage(if (callAudio) AudioAttributes.USAGE_VOICE_COMMUNICATION else AudioAttributes.USAGE_MEDIA)
    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
    .build()

/**
 * Whether a chained chat holds call routing right now, shared by the [AndroidSpeechPlayer] that holds it and the
 * [AndroidVoiceRecorder] whose microphone depends on it.
 */
class ChatAudioRoute {
    /** Set by the player: takes held routing up again if the system dropped it, and says whether it's held. */
    @Volatile internal var check: () -> Boolean = { false }

    /** True while a chained chat has call routing, taken up again first if the system let it go meanwhile. */
    fun callAudio(): Boolean = check()
}
