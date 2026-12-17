package dev.hermeskotlin.core.appearance3

import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.voice.handsfree.FileHandsFreePack
import dev.hermeskotlin.core.voice.handsfree.HandsFreePackSpec
import dev.hermeskotlin.core.voice.handsfree.HandsFreePackState
import io.ktor.client.HttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.io.File

/**
 * [Appearance3FontStore] in [root]: each family a [FileHandsFreePack] of its own (`<root>/<id>`), so a font comes down
 * the way the voice packs do — file by file through `.part`, resumed with a range request, and put in place only once
 * its size and SHA-256 match the catalogue's pin.
 */
class Appearance3FileFonts(
    private val root: File,
    private val scope: CoroutineScope,
    private val http: HttpClient = createHttpClient().config { followRedirects = true },
) : Appearance3FontStore {
    private val packs = mutableMapOf<String, FileHandsFreePack>()
    private val states = mutableMapOf<String, StateFlow<Appearance3FontState>>()

    private fun pack(id: String): FileHandsFreePack? = synchronized(this) {
        packs[id] ?: appearance3FontFamily(id)?.let { family ->
            FileHandsFreePack(appearance3FontSpec(family), File(root, family.id), http, scope).also { packs[id] = it }
        }
    }

    override fun state(id: String): StateFlow<Appearance3FontState> = synchronized(this) {
        states.getOrPut(id) {
            val pack = pack(id)
            if (pack == null) {
                kotlinx.coroutines.flow.MutableStateFlow<Appearance3FontState>(Appearance3FontState.Failed(null))
            } else {
                pack.state.map(::fontState).stateIn(scope, SharingStarted.Eagerly, fontState(pack.state.value))
            }
        }
    }

    override fun download(id: String) {
        pack(id)?.download()
    }

    override suspend fun delete(id: String) {
        pack(id)?.delete()
    }

    override fun installedFiles(id: String): List<Pair<String, List<Int>>>? {
        val family = appearance3FontFamily(id) ?: return null
        val pack = pack(id) ?: return null
        if (pack.state.value != HandsFreePackState.Installed) return null
        return family.files.map { pack.file(it.file.path).absolutePath to it.weights }
    }
}

/** A family as a pinned pack: its files at the catalogue's google/fonts commit. */
internal fun appearance3FontSpec(family: Appearance3FontFamily): HandsFreePackSpec =
    HandsFreePackSpec(id = "font-" + family.id, revision = APPEARANCE3_FONTS_COMMIT, files = family.files.map { it.file }, url = family::url)

private fun fontState(state: HandsFreePackState): Appearance3FontState = when (state) {
    HandsFreePackState.NotInstalled -> Appearance3FontState.NotInstalled
    HandsFreePackState.Installed -> Appearance3FontState.Installed
    is HandsFreePackState.Downloading -> Appearance3FontState.Downloading(state.done, state.total)
    is HandsFreePackState.Failed -> Appearance3FontState.Failed(state.detail)
}
