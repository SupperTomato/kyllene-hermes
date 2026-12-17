package dev.hermeskotlin.core.voice.handsfree

import dev.hermeskotlin.core.voice.engines.*
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeout
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class FileHandsFreePackTest {
    private val root: File = Files.createTempDirectory("handsfree").toFile()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val vad = ByteArray(5_000) { (it * 7).toByte() }
    private val turn = ByteArray(12_000) { (it * 3).toByte() }
    private val spec = HandsFreePackSpec(
        id = "end-of-speech",
        revision = "abc123",
        files = listOf(
            KokoroFile("silero_vad.tflite", vad.size.toLong(), sha256(vad), sha256 = true),
            KokoroFile("smart_turn.tflite", turn.size.toLong(), sha256(turn), sha256 = true),
        ),
        url = { "https://models.test/abc123/${it.path}" },
    )
    private val asked = mutableListOf<String>()

    @AfterTest
    fun cleanUp() {
        scope.cancel()
        root.deleteRecursively()
    }

    private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun server(corrupt: String? = null) = HttpClient(MockEngine { request ->
        val path = request.url.encodedPath.removePrefix("/abc123/")
        synchronized(asked) { asked += path }
        val whole = when (path) {
            "silero_vad.tflite" -> vad
            "smart_turn.tflite" -> turn
            else -> return@MockEngine respond("", HttpStatusCode.NotFound)
        }
        respond(if (path == corrupt) whole.copyOf().also { it[0] = (it[0] + 1).toByte() } else whole, HttpStatusCode.OK)
    }) { install(HttpTimeout) }

    private fun pack(http: HttpClient, onDeleted: () -> Unit = {}) = FileHandsFreePack(spec, root, http, scope, spareBytes = 0, onDeleted = onDeleted)

    private suspend fun HandsFreeModelPack.settled(): HandsFreePackState = withTimeout(10_000) { state.first { it !is HandsFreePackState.Downloading } }

    @Test
    fun nothingIsFetchedUntilAskedThenEveryFileIsChecked() = runBlocking {
        val pack = pack(server())
        assertEquals(HandsFreePackState.NotInstalled, pack.state.value)
        assertTrue(asked.isEmpty())
        pack.download()
        assertEquals(HandsFreePackState.Installed, pack.settled())
        assertEquals(listOf("silero_vad.tflite", "smart_turn.tflite"), asked)
        assertEquals(vad.size.toLong(), pack.file("silero_vad.tflite").length())
        // Found installed by a later start of the app.
        assertEquals(HandsFreePackState.Installed, pack(server()).state.value)
    }

    @Test
    fun aFileThatDoesntMatchItsHashIsRefused() = runBlocking {
        val pack = pack(server(corrupt = "smart_turn.tflite"))
        pack.download()
        val failed = assertIs<HandsFreePackState.Failed>(pack.settled())
        assertEquals(SpeechModelProblem.Checksum, failed.problem)
        assertFalse(pack.file("smart_turn.tflite").exists())
    }

    @Test
    fun deletingLetsGoFirstAndRemovesEverything() = runBlocking {
        var letGo = 0
        val pack = pack(server()) { letGo++ }
        pack.download()
        pack.settled()
        pack.delete()
        assertEquals(1, letGo)
        assertEquals(HandsFreePackState.NotInstalled, pack.state.value)
        assertFalse(root.exists())
    }

    @Test
    fun anotherRevisionOnDiskIsNotTakenAsInstalled() = runBlocking {
        val pack = pack(server())
        pack.download()
        pack.settled()
        File(root, ".ready").writeText("older")
        assertEquals(HandsFreePackState.NotInstalled, pack(server()).state.value)
    }

    @Test
    fun thePinnedPacksAreWhatTheyClaim() {
        // Every file pinned by SHA-256 to a full commit, never a branch.
        for (pinned in listOf(HandsFreePacks.endOfSpeech, HandsFreePacks.speaker)) {
            assertEquals(40, pinned.revision.length)
            assertTrue(pinned.files.all { it.sha256 && it.hash.length == 64 && it.bytes > 0 })
            assertTrue(pinned.files.all { pinned.url(it).contains(pinned.revision) && pinned.url(it).startsWith("https://") })
        }
    }
}
