package dev.hermeskotlin.core.settings

import kotlinx.serialization.Serializable

/**
 * Settings of the files-attachments port, kept together in [AppSettings.filesAttachments]: what the composer does
 * with a pasted link, a long paste and an attached video.
 */
@Serializable
data class FilesAttachmentsSettings(
    /**
     * A pasted or shared bare link offers to go as an `@url:` reference Hermes reads, with the page's title while link
     * previews are on (nothing is fetched while they're off).
     */
    val urlPasteOffer: Boolean = true,
    /** A paste of this many characters or more goes as a `paste.txt` attachment; 0 keeps every paste inline. */
    val longPasteChars: Int = FILES_LONG_PASTE_DEFAULT,
    /** An attached video also sends three of its frames as pictures, for a model that reads pictures but not video. */
    val videoFrames: Boolean = true,
)

const val FILES_LONG_PASTE_DEFAULT = 3_000

/** The long-paste lengths Settings offers; 0 is off. */
val FILES_LONG_PASTE_CHOICES = listOf(0, 2_000, 3_000, 5_000, 10_000)
