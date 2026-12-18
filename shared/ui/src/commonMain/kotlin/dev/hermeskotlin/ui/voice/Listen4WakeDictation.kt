package dev.hermeskotlin.ui.voice

import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.Listen4WakeEngineChoice
import dev.hermeskotlin.core.voice.DeviceDictation
import dev.hermeskotlin.wearlink.Listen4WakeEngine
import dev.hermeskotlin.wearlink.Listen4WakeHeard
import dev.hermeskotlin.wearlink.Listen4WakeResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlin.concurrent.Volatile

/**
 * The wake phrase's ears on the phone (listen4): with Settings › Voice › Wake phrase › Listen with on the keyword model,
 * and the model there and able to spell a phrase, [engine] listens; otherwise the phone's [recognizer], as always. It
 * stands in for the recognizer under [WakePhraseListener], which keeps its windows, its letting go of the microphone and
 * its rests: a phrase heard comes back as its own words, so the resume phrase is told apart as before. A model that
 * can't listen (not downloaded, broken, no phrase it can spell) hands the listen to the recognizer.
 */
class Listen4WakeDictation(
    private val recognizer: DeviceDictation,
    private val settings: StateFlow<AppSettings?>,
    private val engine: (AppSettings) -> Listen4WakeEngine?,
) : DeviceDictation {
    @Volatile private var listening: Job? = null

    /** The keyword engine while it's picked and can listen, with the settings it was picked in. */
    private fun keyword(): Pair<AppSettings, Listen4WakeEngine>? {
        val prefs = settings.value ?: return null
        if (prefs.listen4.wakeEngine != Listen4WakeEngineChoice.KeywordModel) return null
        val chosen = runCatching { engine(prefs) }.getOrNull() ?: return null
        return if (chosen.available()) prefs to chosen else null
    }

    override fun available(): Boolean = keyword() != null || recognizer.available()

    override suspend fun listen(language: String?, onPartial: (String) -> Unit, onLevel: (Float) -> Unit): String {
        val (prefs, model) = keyword() ?: return recognizer.listen(language, onPartial, onLevel)
        val heard = coroutineScope {
            val job = async { model.listen(listen4WakePhrases(prefs), Long.MAX_VALUE) }
            listening = job
            try {
                job.await()
            } catch (e: CancellationException) {
                // finish() stopped it; a cancel of this listen itself goes on up.
                currentCoroutineContext().ensureActive()
                if (!job.isCancelled) throw e
                Listen4WakeHeard(Listen4WakeResult.NotHeard)
            } finally {
                listening = null
            }
        }
        return when (heard.result) {
            Listen4WakeResult.Heard -> heard.phrase.orEmpty().also(onPartial)
            Listen4WakeResult.NotHeard -> ""
            // Nothing the model can do with these phrases (or it won't load): the recognizer listens instead.
            Listen4WakeResult.Unavailable -> recognizer.listen(language, onPartial, onLevel)
            Listen4WakeResult.Failed -> throw IllegalStateException("The keyword model couldn't hear the microphone.")
        }
    }

    override fun finish() {
        listening?.cancel()
        recognizer.finish()
    }
}

/** What the keyword model listens for: the wake phrases (typed and learned) and, while it's on, the resume phrases. */
fun listen4WakePhrases(settings: AppSettings): List<String> =
    (WakeListening3Phrases.all(settings) + WakeListening3Phrases.resume(settings)).distinctBy { WakePhrases.normalize(it) }
