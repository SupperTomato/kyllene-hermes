package dev.hermeskotlin.core.appearance3

import dev.hermeskotlin.core.voice.engines.KokoroFile
import kotlinx.coroutines.flow.StateFlow

/** How the typeface picker groups the catalogue (hermex's FontCatalog: sans, rounded, serif, mono). */
enum class Appearance3FontCategory { Sans, Rounded, Serif, Mono }

/**
 * One file of a family: [file] pinned by size and SHA-256, and the [weights] it is drawn at (400, 500, 600 — the only
 * weights the design uses). A variable font ([APPEARANCE3_VARIABLE]) serves all three through its weight axis.
 */
data class Appearance3FontFile(val file: KokoroFile, val weights: List<Int>)

/** A variable font's file serves every weight the design uses. */
val APPEARANCE3_VARIABLE = listOf(400, 500, 600)

/**
 * A typeface the app can be drawn in, downloaded from the pinned google/fonts commit only when it's picked: nothing of
 * the catalogue ships inside the app.
 */
data class Appearance3FontFamily(
    /** Stable id kept in the settings. */
    val id: String,
    val name: String,
    val category: Appearance3FontCategory,
    val files: List<Appearance3FontFile>,
) {
    val bytes: Long get() = files.sumOf { it.file.bytes }

    /** Where each file comes from. */
    fun url(file: KokoroFile): String = "https://raw.githubusercontent.com/google/fonts/$APPEARANCE3_FONTS_COMMIT/" +
        file.path.replace("[", "%5B").replace("]", "%5D").replace(",", "%2C")
}

/** The catalogue family [id], or null for one this version doesn't know. */
fun appearance3FontFamily(id: String): Appearance3FontFamily? = appearance3FontCatalogue.firstOrNull { it.id == id }

/** The families whose name matches [query] (any word start or substring, case-blind) in [category] (null: all). */
fun appearance3FontsMatching(query: String, category: Appearance3FontCategory?): List<Appearance3FontFamily> {
    val q = query.trim().lowercase()
    return appearance3FontCatalogue.filter { family ->
        (category == null || family.category == category) && (q.isEmpty() || q in family.name.lowercase() || q in family.id)
    }
}

/** Where one family's download stands. */
sealed interface Appearance3FontState {
    data object NotInstalled : Appearance3FontState
    data class Downloading(val bytes: Long, val total: Long) : Appearance3FontState
    data object Installed : Appearance3FontState
    data class Failed(val message: String?) : Appearance3FontState
}

/**
 * The catalogue's families on this device: each downloaded on the user's tap into a folder of its own, checked file by
 * file against its pinned size and SHA-256 before it is used.
 */
interface Appearance3FontStore {
    fun state(id: String): StateFlow<Appearance3FontState>

    /** Starts downloading [id] (nothing when it's here or on its way). */
    fun download(id: String)

    /** Takes [id] off the device. */
    suspend fun delete(id: String)

    /** [id]'s files on disk and the weights each draws, once installed; null before. */
    fun installedFiles(id: String): List<Pair<String, List<Int>>>?
}
