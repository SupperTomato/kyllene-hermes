package dev.hermeskotlin.wear

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * The earbuds a reply was playing through are gone, mid-reply: [onLost] silences it, rather than letting it go on from
 * the watch's own speaker. Android's warning that audio is about to move to the speaker
 * (`ACTION_AUDIO_BECOMING_NOISY`, https://developer.android.com/media/platform/output#becoming-noisy) is listened for only
 * while [speaking], as Android's guide advises.
 */
class WatchEarphonesGuard(
    private val context: Context,
    private val speaking: StateFlow<Boolean>,
    scope: CoroutineScope,
    private val onLost: () -> Unit,
) {
    private var listening = false

    private val becomingNoisy = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && speaking.value) onLost()
        }
    }

    val job: Job = scope.launch {
        speaking.distinctUntilChanged().collect { on -> listen(on) }
    }

    private fun listen(on: Boolean) {
        if (on == listening) return
        listening = on
        runCatching {
            if (on) {
                ContextCompat.registerReceiver(context, becomingNoisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_EXPORTED)
            } else {
                context.unregisterReceiver(becomingNoisy)
            }
        }
    }
}
