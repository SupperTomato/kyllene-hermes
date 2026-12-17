package dev.hermeskotlin.android.wear

import android.util.Log
import dev.hermeskotlin.android.notify.AppVisibility
import dev.hermeskotlin.core.chat.AppLink
import dev.hermeskotlin.core.chat.ChatLinks
import dev.hermeskotlin.core.wear.WatchOutbox
import dev.hermeskotlin.ui.voice.Wear3PttRemote
import dev.hermeskotlin.wearlink.Wear3PttPaths
import dev.hermeskotlin.wearlink.Wear3PttPress
import dev.hermeskotlin.wearlink.Wear3PttState
import dev.hermeskotlin.wearlink.WearJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * The watch as a push-to-talk remote for the phone's microphone (R3-12-2): a press or a release from the watch works
 * the phone's voice chat ([Wear3PttRemote]) on the main thread, and the watch is told what happened. The phone's (or
 * the earbuds') microphone does the listening; nothing is recorded on the watch.
 */
internal class Wear3WatchPtt(
    private val outbox: WatchOutbox,
    private val visibility: AppVisibility,
    private val links: ChatLinks,
    private val scope: CoroutineScope,
) {
    fun onMessage(node: String, path: String, data: ByteArray) {
        val press = WearJson.decode<Wear3PttPress>(data) ?: return
        val down = path == Wear3PttPaths.START
        scope.launch(Dispatchers.Main.immediate) {
            val phase = Wear3PttRemote.press(down, canStart = visibility.visible.value) { links.follow(AppLink.VoiceChat) }
            Log.d(TAG, "Watch remote ${if (down) "down" else "up"}: $phase")
            outbox.send(node, Wear3PttPaths.STATE, WearJson.encode(Wear3PttState(press.id, phase)))
        }
    }

    private companion object {
        const val TAG = "Wear3Ptt"
    }
}
