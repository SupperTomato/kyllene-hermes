package dev.hermeskotlin.core.settings

/**
 * What the Android digital assistant gesture opens: the floating [Panel] over the current app, or a
 * fresh full-duplex [VoiceChat] in the active gateway and profile.
 */
enum class AssistantLaunch { Panel, VoiceChat }

/** The wake phrases Settings starts with: the bot's name, as a Latin-script recognizer and a Chinese one write it. */
const val WAKE_PHRASES_DEFAULT = "Hermes, 赫尔墨斯"

/** The first wake phrase, as the standby notification and Settings name it. */
fun AppSettings.wakePhraseShown(): String =
    wakePhrases.split(',', '，', '、', ';', '；', '\n').map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
