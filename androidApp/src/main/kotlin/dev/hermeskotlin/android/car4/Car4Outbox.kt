package dev.hermeskotlin.android.car4

import dev.hermeskotlin.core.wear.WatchOutbox
import dev.hermeskotlin.wearlink.ChatList
import dev.hermeskotlin.wearlink.HistoryPage
import dev.hermeskotlin.wearlink.ReplyUpdate
import dev.hermeskotlin.wearlink.WearJson
import dev.hermeskotlin.wearlink.WearPaths
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Where the car's own relay (a second [dev.hermeskotlin.core.wear.WatchRelay], Car4Module.kt) tells what it has: the
 * same messages a watch gets, kept here in the phone for the car screens instead of sent over Bluetooth. Only the car's
 * [NODE] is answered; a reply's voice never comes this way (the car asks with `speak = false` and reads replies itself,
 * shortened, Car4Hermes).
 */
class Car4Outbox : WatchOutbox {
    private val _reply = MutableStateFlow<ReplyUpdate?>(null)

    /** The latest update of the latest request; one that arrives late never undoes a newer one of the same request. */
    val reply: StateFlow<ReplyUpdate?> = _reply.asStateFlow()

    private val _chats = MutableStateFlow<ChatList?>(null)

    /** The last chat list read for the car. */
    val chats: StateFlow<ChatList?> = _chats.asStateFlow()

    private val _history = MutableStateFlow<HistoryPage?>(null)

    /** The last page of a chat's messages read for the car. */
    val history: StateFlow<HistoryPage?> = _history.asStateFlow()

    override suspend fun send(node: String, path: String, data: ByteArray): Boolean = receive(node, path, data)

    override suspend fun stream(node: String, path: String, data: ByteArray): Boolean = receive(node, path, data)

    internal fun receive(node: String, path: String, data: ByteArray): Boolean {
        if (node != NODE) return false
        when (path) {
            WearPaths.REPLY -> WearJson.decode<ReplyUpdate>(data)?.let { update ->
                _reply.update { old -> if (old != null && old.askId == update.askId && old.seq >= update.seq) old else update }
            }
            WearPaths.CHATS -> WearJson.decode<ChatList>(data)?.let { _chats.value = it }
            WearPaths.HISTORY -> WearJson.decode<HistoryPage>(data)?.let { _history.value = it }
            // Anything else a watch gets (voice clips, statuses, calls) has no use in the car: taken and dropped.
        }
        return true
    }

    companion object {
        /** The car's node name, apart from any watch's. */
        const val NODE = "luna-car4"
    }
}
