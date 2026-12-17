package dev.hermeskotlin.core.settings

import kotlinx.serialization.Serializable

/** What a left swipe in the open chat does on a phone ([AppSettings.chatSwipeLeft]). */
@Serializable
enum class ChatSwipeAction { NextUnread, NewChat, DoNothing }
