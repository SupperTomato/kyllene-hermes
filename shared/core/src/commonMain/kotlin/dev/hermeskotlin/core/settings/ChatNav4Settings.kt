package dev.hermeskotlin.core.settings

import kotlinx.serialization.Serializable

/**
 * Getting around chats (chatnav4, round 4): one value at the end of [AppSettings] (`chatNav4`). Gestures and anything
 * that runs a model are off until the user turns them on.
 */
@Serializable
data class ChatNav4Settings(
    /**
     * Two fingers swiped sideways over a chat move to the next or previous recent chat; a two-finger pinch opens the
     * recent chats as cards. Off: a chat screen's gestures stay as they are.
     */
    val recentsGestures: Boolean = false,
    /**
     * While a long reply is read, the prompt that started it stays over the top of the transcript. Off: it covers the
     * transcript's top line, where a link or button of the reply could sit, until the reader scrolls.
     */
    val stickyPrompt: Boolean = false,
    /**
     * A phone's timeline rail: a tick per prompt on the transcript's right edge while it scrolls, to drag through the
     * chat. At rest it is gone and takes no touches.
     */
    val timelineRail: Boolean = true,
)
