package dev.hermeskotlin.wear.assist

import android.content.Intent
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.speech.RecognitionService
import android.speech.SpeechRecognizer

/**
 * Makes Luna selectable as the watch's digital assistant (Settings → Digital assistant app). Once picked, the
 * watch's assist gesture opens [LunaWearAssistSession] over the watch face: Luna's own listening screen.
 * Nothing runs here — Android keeps this service bound while Luna is the assistant, and it has nothing to
 * listen for (hotwords need a preinstalled assistant; `MANAGE_HOTWORD_DETECTION` is internal on Wear OS).
 */
class LunaWearAssistService : VoiceInteractionService() {

    override fun onReady() {
        super.onReady()
        running = this
    }

    override fun onShutdown() {
        if (running === this) running = null
        super.onShutdown()
    }

    companion object {
        private var running: LunaWearAssistService? = null

        /** Shows the session again, listening, e.g. once the microphone was allowed. */
        fun reopen() {
            running?.showSession(Bundle(), 0)
        }
    }
}

class LunaWearAssistSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = LunaWearAssistSession(this)
}

/**
 * Android only accepts an assistant that names a speech recognizer of its own. Luna records on the watch and
 * the gateway transcribes, or the watch's own recognizer does it inside Luna, so this one turns other apps away.
 */
class LunaWearRecognitionService : RecognitionService() {
    override fun onStartListening(recognizerIntent: Intent?, listener: Callback) {
        listener.error(SpeechRecognizer.ERROR_RECOGNIZER_BUSY)
    }

    override fun onCancel(listener: Callback) = Unit

    override fun onStopListening(listener: Callback) = Unit
}
