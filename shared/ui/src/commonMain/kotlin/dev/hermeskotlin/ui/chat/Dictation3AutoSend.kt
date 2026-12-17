package dev.hermeskotlin.ui.chat

import dev.hermeskotlin.core.settings.AppSettings

/**
 * Settings › Voice › Send dictation automatically: a dictation finished in its own chat's composer goes as soon as its
 * words land, as Homie's does, but not while files wait in the tray ([attachments]) to be looked over or an earlier
 * prompt is being edited ([editing]). A dictation finished away from its chat only fills that chat's draft.
 */
internal fun dictation3AutoSends(prefs: AppSettings, attachments: Boolean, editing: Boolean): Boolean =
    prefs.dictation3.autoSend && !attachments && !editing
