package dev.hermeskotlin.android.listen4

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import dev.hermeskotlin.core.settings.Listen4WakeEngineChoice
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.voice.DeviceDictation
import dev.hermeskotlin.ui.voice.Listen4WakeDictation
import dev.hermeskotlin.wearlink.Listen4AudioInput
import dev.hermeskotlin.wearlink.Listen4AudioSource
import dev.hermeskotlin.wearlink.Listen4KeywordModel
import dev.hermeskotlin.wearlink.Listen4KeywordWakeEngine
import kotlinx.coroutines.Dispatchers
import org.koin.core.context.GlobalContext

/**
 * The phone wake phrase's ears (PhoneWake, one line): [recognizer] as always, or the keyword model while it's picked in
 * Settings › Voice › Wake phrase and downloaded (`full` only). [tap] gets the keyword model's audio too, for Voice Match.
 */
fun listen4WakeDictation(context: Context, settings: SettingsStore, recognizer: DeviceDictation, tap: (ShortArray, Int) -> Unit): DeviceDictation {
    val koin = GlobalContext.getOrNull() ?: return recognizer
    val model = koin.getOrNull<Listen4KeywordModel>() ?: return recognizer
    val mic = Listen4AndroidMic(context.applicationContext)
    return Listen4WakeDictation(recognizer, settings.settings) { prefs ->
        if (prefs.listen4.wakeEngine != Listen4WakeEngineChoice.KeywordModel) null
        else Listen4KeywordWakeEngine(model, mic, { prefs.listen4.keywordSensitivity }, tap, Dispatchers.IO)
    }
}

/**
 * The microphone for the keyword model: 16 kHz mono through the voice-recognition source (the phone's noise handling
 * for speech), read a tenth of a second at a time. Opened only for a listen and released when it ends.
 */
class Listen4AndroidMic(private val context: Context) : Listen4AudioSource {
    @SuppressLint("MissingPermission") // Checked just before.
    override fun open(): Listen4AudioInput? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return null
        val rate = Listen4KeywordWakeEngine.SAMPLE_RATE
        val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (min <= 0) return null
        val record = try {
            AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, rate))
        } catch (_: Exception) {
            return null
        }
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            return null
        }
        try {
            record.startRecording()
        } catch (_: Exception) {
            record.release()
            return null
        }
        if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            record.release()
            return null
        }
        return object : Listen4AudioInput {
            override fun read(buffer: ShortArray): Int {
                val n = record.read(buffer, 0, buffer.size)
                return if (n < 0) -1 else n
            }

            override fun close() {
                runCatching { record.stop() }
                record.release()
            }
        }
    }
}
