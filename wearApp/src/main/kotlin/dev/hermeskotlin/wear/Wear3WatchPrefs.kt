package dev.hermeskotlin.wear

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The watch's round-3 switches (wear3), kept on the watch: the phone mic remote and the haptics. */
class Wear3WatchPrefs private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("wear3", Context.MODE_PRIVATE)

    private val _phoneMic = MutableStateFlow(prefs.getBoolean(PHONE_MIC, false))

    /** The talk screen shows a Phone mic button: the watch presses Talk on the phone, whose microphone listens. Off. */
    val phoneMic: StateFlow<Boolean> = _phoneMic.asStateFlow()

    private val _haptics = MutableStateFlow(prefs.getBoolean(HAPTICS, true))

    /** A short buzz for each event (mic open, sent, answer, question, failure), so it's felt without looking. On, subtle. */
    val haptics: StateFlow<Boolean> = _haptics.asStateFlow()

    private val _strongHaptics = MutableStateFlow(prefs.getBoolean(STRONG_HAPTICS, false))

    /** The buzzes at full strength rather than subtle. Off. */
    val strongHaptics: StateFlow<Boolean> = _strongHaptics.asStateFlow()

    fun setPhoneMic(on: Boolean) {
        _phoneMic.value = on
        prefs.edit { putBoolean(PHONE_MIC, on) }
    }

    fun setHaptics(on: Boolean) {
        _haptics.value = on
        prefs.edit { putBoolean(HAPTICS, on) }
    }

    fun setStrongHaptics(on: Boolean) {
        _strongHaptics.value = on
        prefs.edit { putBoolean(STRONG_HAPTICS, on) }
    }

    companion object {
        private const val PHONE_MIC = "phone_mic_remote"
        private const val HAPTICS = "haptics"
        private const val STRONG_HAPTICS = "strong_haptics"

        @Volatile private var instance: Wear3WatchPrefs? = null

        /** One for the app, so Settings and the screens see the same switches. */
        fun of(context: Context): Wear3WatchPrefs =
            instance ?: synchronized(this) { instance ?: Wear3WatchPrefs(context.applicationContext).also { instance = it } }
    }
}
