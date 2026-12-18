package dev.hermeskotlin.android.car4

import dev.hermeskotlin.core.cron.CronApi
import dev.hermeskotlin.core.cron.CronJob
import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.errorMessage
import dev.hermeskotlin.core.voice.AudioApi
import dev.hermeskotlin.core.voice.PhoneVoiceClips
import dev.hermeskotlin.core.voice.speakClip
import dev.hermeskotlin.core.voice.speechChunks
import dev.hermeskotlin.core.wear.PhoneReplyOutput
import dev.hermeskotlin.core.wear.WatchRelay
import dev.hermeskotlin.wearlink.HistoryRequest
import dev.hermeskotlin.wearlink.WatchAsk
import dev.hermeskotlin.wearlink.WatchScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The car's relay: a [WatchRelay] of its own, talking to [Car4Outbox.NODE]. */
class WatchRelayCar4(private val relay: WatchRelay) : Car4Relay {
    override fun chats(requestId: String) = relay.chats(Car4Outbox.NODE, requestId)
    override fun history(request: HistoryRequest) = relay.history(Car4Outbox.NODE, request)
    override fun ask(ask: WatchAsk, recording: ByteArray?) = relay.ask(Car4Outbox.NODE, ask, recording)
    override fun stop(askId: String) = relay.stop(askId)
    override val busy: StateFlow<Boolean> get() = relay.busy
}

/**
 * A reply read aloud on the phone in the gateway's voice, through [phone] (PhoneReplyVoice: the phone's own reply
 * route, quiet while a voice chat is on). Android Auto plays the phone's sound in the car. One at a time: a new one, or
 * [stop], ends the last. What This phone's Kokoro or a speech server that's down can't voice, the phone's own voice
 * says ([clips], voicefix4).
 */
class PhoneCar4Speaker(
    private val audio: AudioApi,
    private val phone: PhoneReplyOutput,
    private val scope: CoroutineScope,
    private val clips: PhoneVoiceClips? = null,
) : Car4Speaker {
    private val _speaking = MutableStateFlow(false)
    override val speaking: StateFlow<Boolean> = _speaking.asStateFlow()
    private var reading: Job? = null

    @Synchronized
    override fun speak(scope: WatchScope?, text: String) {
        val gateway = scope?.gateway?.let(GatewayUrl::parseOrNull) ?: return
        val profile = scope.profile
        reading?.cancel()
        val chunks = speechChunks(text, maxChars = CLIP_CHARS)
        if (chunks.isEmpty()) return
        _speaking.value = true
        val token = Any()
        current = token
        // Started once it's kept: a fast end must find itself the current one.
        val job = this.scope.launch(start = CoroutineStart.LAZY) {
            val lease = launch { audio.ttsLease(gateway, true, profile) }
            try {
                phone.play(earphonesOnly = false) { index ->
                    chunks.getOrNull(index)?.let { audio.speakClip(gateway, it, profile, clips) }
                }
            } finally {
                withContext(NonCancellable) {
                    lease.join()
                    audio.ttsLease(gateway, false, profile)
                }
                synchronized(this@PhoneCar4Speaker) { if (current === token) _speaking.value = false }
            }
        }
        reading = job
        job.start()
    }

    private var current: Any? = null

    @Synchronized
    override fun stop() {
        reading?.cancel()
        reading = null
        current = null
        _speaking.value = false
    }

    private companion object {
        /** Each piece is made while the one before plays, as a watch's are. */
        const val CLIP_CHARS = 400
    }
}

/** The current gateway's scheduled jobs, through the app's own [CronApi]. */
class CronCar4Jobs(private val cron: CronApi, private val gateways: GatewayRepository) : Car4JobSource {
    override suspend fun jobs(): Result<List<Car4Job>> {
        val gateway = gateways.current()?.gatewayUrl ?: return Result.failure(IllegalStateException(Car4Hermes.SIGNED_OUT))
        return when (val result = cron.jobs(gateway)) {
            is ApiResult.Success -> Result.success(result.value.map(::car4Job))
            else -> Result.failure(IllegalStateException(result.errorMessage ?: Car4Hermes.JOBS_FAILED))
        }
    }

    override suspend fun run(job: Car4Job): Boolean {
        val gateway = gateways.current()?.gatewayUrl ?: return false
        return cron.trigger(gateway, job.id, job.profile) is ApiResult.Success
    }
}

internal fun car4Job(job: CronJob) = Car4Job(
    id = job.id,
    name = job.displayName,
    schedule = job.scheduleDisplay,
    paused = job.paused,
    enabled = job.enabled,
    nextRunAt = job.nextRunEpochSeconds,
    lastRunAt = job.lastRunEpochSeconds,
    lastStatus = job.lastStatus,
    lastError = job.lastError,
    profile = job.profile,
)
