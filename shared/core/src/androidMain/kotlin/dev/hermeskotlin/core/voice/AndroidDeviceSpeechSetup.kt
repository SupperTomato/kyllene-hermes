package dev.hermeskotlin.core.voice

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.provider.Settings
import android.speech.tts.TextToSpeech

/**
 * Settings' view of the phone's speech engines: which this app may use, the device's default and whether it turns this
 * app away (a maker's engine can serve only its maker's apps, and Android then reads "Device default" with another),
 * a sample in the tuning picked, and the engine's own Install voice data screen.
 */
class AndroidDeviceSpeechSetup(private val context: Context) : DeviceSpeechSetup {
    private val sampler by lazy { AndroidDeviceSpeech(context) }

    override fun engines(): DeviceSpeechEngines {
        val packages = context.packageManager
        // A throwaway engine for its list: the list needs no engine started, only bound.
        val offered = runCatching {
            val probe = TextToSpeech(context.applicationContext) { }
            try {
                probe.engines.orEmpty().map { DeviceSpeechEngine(it.name, it.label ?: it.name) }
            } finally {
                runCatching { probe.shutdown() }
            }
        }.getOrDefault(emptyList())
        val default = runCatching { Settings.Secure.getString(context.contentResolver, Settings.Secure.TTS_DEFAULT_SYNTH) }.getOrNull()
        return deviceSpeechEngines(
            offered,
            default,
            labelOf = { id -> runCatching { packages.getApplicationInfo(id, 0).loadLabel(packages).toString() }.getOrNull() },
            isSystem = { id ->
                runCatching { packages.getApplicationInfo(id, 0).flags and ApplicationInfo.FLAG_SYSTEM != 0 }.getOrDefault(false)
            },
        )
    }

    override suspend fun sample(text: String, tuning: DeviceSpeechTuning): Boolean = sampler.speak(text, tuning)

    override fun installVoiceData(engine: String?): Boolean {
        val intent = Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        engine?.let { intent.setPackage(it) }
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            // The engine has no screen of its own: the system's text-to-speech settings.
            runCatching { context.startActivity(Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        } catch (_: SecurityException) {
            false
        }
    }
}
