package dev.hermeskotlin.ui.memorybots

import androidx.compose.runtime.Composable

/** The most a bot archive picked on this device may be. */
internal const val BOT_ARCHIVE_MAX_BYTES: Long = 64L * 1024 * 1024

/**
 * Saves a bot archive ([bytes], a `.tar.gz`) where the user picks; [onEnded] says whether it was written. Returns
 * the function that opens the system's Save dialog with a suggested file name.
 */
@Composable
internal expect fun rememberBotArchiveSaver(bytes: () -> ByteArray?, onEnded: (saved: Boolean) -> Unit): (name: String) -> Unit

/** Opens a bot archive the user picks; [onError] gets why it couldn't be read (too large, unreadable). */
@Composable
internal expect fun rememberBotArchivePicker(onPicked: (ByteArray) -> Unit, onError: (tooLarge: Boolean) -> Unit): () -> Unit
