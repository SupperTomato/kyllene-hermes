package dev.hermeskotlin.android.voice

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log
import dev.hermeskotlin.android.notify.VoiceCallKeeper
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.voice.Handsfree4CallQuiet
import dev.hermeskotlin.core.voice.Handsfree4Dnd
import dev.hermeskotlin.core.voice.Handsfree4DndAccess
import dev.hermeskotlin.core.voice.Handsfree4Platform
import dev.hermeskotlin.core.voice.Handsfree4QuietMark
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.koin.core.Koin

/**
 * Quiet notifications during a voice call (R4-1-9, handsfree4), on the phone: while a voice chat or call holds the
 * microphone ([VoiceCallKeeper.held]) and Settings › Voice › Voice chat has it on, Do Not Disturb goes to priority only,
 * if it was off. What it replaced is written down first (a small file of its own), and put back when the call ends, the
 * switch goes off, or at the next start after Luna was killed mid-call; a mode the user changed meanwhile is theirs and
 * stays. Do Not Disturb access is asked for only when the switch is turned on (Handsfree4SettingsRows.kt).
 */
internal class Handsfree4CallQuietAndroid(
    private val context: Context,
    private val settings: SettingsStore,
    private val keeper: VoiceCallKeeper,
    private val scope: CoroutineScope,
) : Handsfree4DndAccess {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val manager: NotificationManager? get() = context.getSystemService(NotificationManager::class.java)

    override fun granted(): Boolean = manager?.isNotificationPolicyAccessGranted == true

    override fun ask() {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { Log.w(TAG, "Couldn't open Do Not Disturb access", it) }
    }

    fun start() {
        Handsfree4Platform.dndAccess = this
        scope.launch(Dispatchers.Main.immediate) {
            // Killed mid-call last time: nothing holds the microphone now, so what it replaced goes back.
            if (!keeper.holding) restore()
            combine(keeper.held, settings.settings.map { it?.handsfree4?.quietNotificationsInCall == true }) { held, on ->
                Handsfree4CallQuiet.wanted(on, held)
            }.distinctUntilChanged().collect { quiet -> if (quiet) quiet() else restore() }
        }
    }

    private fun quiet() {
        val m = manager ?: return
        if (mark() != null) return
        val current = dndOf(m.currentInterruptionFilter)
        val target = Handsfree4CallQuiet.plan(enabled = true, granted = m.isNotificationPolicyAccessGranted, current = current) ?: return
        // Written before the change, so a crash between the two can still be put right.
        prefs.edit().putString(KEY_SET, target.name).putString(KEY_PREVIOUS, current.name).commit()
        try {
            m.setInterruptionFilter(filterOf(target))
            Log.i(TAG, "Quiet for the call: $current -> $target")
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't quiet notifications", e)
            clear()
        }
    }

    private fun restore() {
        val mark = mark() ?: return
        val m = manager
        if (m != null && m.isNotificationPolicyAccessGranted) {
            val back = Handsfree4CallQuiet.restoreTo(mark, dndOf(m.currentInterruptionFilter))
            if (back != null) {
                runCatching { m.setInterruptionFilter(filterOf(back)) }.onFailure { Log.w(TAG, "Couldn't restore Do Not Disturb", it) }
                Log.i(TAG, "Call over: Do Not Disturb back to $back")
            }
        }
        clear()
    }

    private fun mark(): Handsfree4QuietMark? {
        val set = prefs.getString(KEY_SET, null)?.let { runCatching { Handsfree4Dnd.valueOf(it) }.getOrNull() } ?: return null
        val previous = prefs.getString(KEY_PREVIOUS, null)?.let { runCatching { Handsfree4Dnd.valueOf(it) }.getOrNull() } ?: return null
        return Handsfree4QuietMark(set, previous)
    }

    private fun clear() {
        prefs.edit().remove(KEY_SET).remove(KEY_PREVIOUS).commit()
    }

    companion object {
        private const val TAG = "Handsfree4Quiet"
        private const val PREFS = "handsfree4_call_quiet"
        private const val KEY_SET = "set"
        private const val KEY_PREVIOUS = "previous"

        fun dndOf(filter: Int): Handsfree4Dnd = when (filter) {
            NotificationManager.INTERRUPTION_FILTER_ALL -> Handsfree4Dnd.Off
            NotificationManager.INTERRUPTION_FILTER_PRIORITY -> Handsfree4Dnd.Priority
            NotificationManager.INTERRUPTION_FILTER_ALARMS -> Handsfree4Dnd.Alarms
            NotificationManager.INTERRUPTION_FILTER_NONE -> Handsfree4Dnd.Silence
            else -> Handsfree4Dnd.Unknown
        }

        fun filterOf(dnd: Handsfree4Dnd): Int = when (dnd) {
            Handsfree4Dnd.Off -> NotificationManager.INTERRUPTION_FILTER_ALL
            Handsfree4Dnd.Priority -> NotificationManager.INTERRUPTION_FILTER_PRIORITY
            Handsfree4Dnd.Alarms -> NotificationManager.INTERRUPTION_FILTER_ALARMS
            Handsfree4Dnd.Silence -> NotificationManager.INTERRUPTION_FILTER_NONE
            Handsfree4Dnd.Unknown -> NotificationManager.INTERRUPTION_FILTER_ALL
        }

        /** Starts it for the app ([koin]'s settings, call keeper and app scope). */
        fun start(context: Context, koin: Koin) {
            runCatching { Handsfree4CallQuietAndroid(context, koin.get(), koin.get(), koin.get()).start() }
                .onFailure { Log.w(TAG, "Quiet notifications during calls is unavailable", it) }
        }
    }
}
