package dev.hermeskotlin.core.voice.engines

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeout
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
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
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class FileOnDeviceSpeechTest {
    private val root: File = Files.createTempDirectory("speech-models").toFile()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val encoder = ByteArray(5_000) { (it * 7).toByte() }
    private val tokens = "a 0\nb 1\n".encodeToByteArray()
    private val model = SpeechModelSpec(
        id = "tiny-test",
        label = "Tiny test",
        kind = SpeechModelKind.Whisper,
        english = false,
        licence = "test",
        repository = "someone/tiny",
        revision = "abc123",
        files = listOf(
            SpeechModelFile("tiny-encoder.onnx", encoder.size.toLong(), sha256(encoder)),
            SpeechModelFile("tiny-tokens.txt", tokens.size.toLong(), sha256(tokens)),
        ),
        host = "https://models.test",
    )
    private val requests = mutableListOf<Pair<String, String?>>()

    @AfterTest
    fun cleanUp() {
        scope.cancel()
        root.deleteRecursively()
    }

    private fun server(corrupt: Boolean = false) = HttpClient(MockEngine { request ->
        val name = request.url.encodedPath.substringAfterLast('/')
        val range = request.headers[HttpHeaders.Range]
        synchronized(requests) { requests += request.url.toString() to range }
        val whole = when (name) {
            "tiny-encoder.onnx" -> if (corrupt) encoder.copyOf().also { it[0] = 99 } else encoder
            "tiny-tokens.txt" -> tokens
            else -> return@MockEngine respond("", HttpStatusCode.NotFound)
        }
        if (range != null) {
            val from = range.removePrefix("bytes=").substringBefore('-').toInt()
            respond(whole.copyOfRange(from, whole.size), HttpStatusCode.PartialContent, headersOf(HttpHeaders.ContentRange, "bytes $from-${whole.size - 1}/${whole.size}"))
        } else {
            respond(whole, HttpStatusCode.OK)
        }
    }) { install(HttpTimeout) }

    private fun speech(http: HttpClient, decoder: SpeechModelDecoder = FakeDecoder(), spare: Long = 0, releaseAfterMs: Long = 60_000) =
        FileOnDeviceSpeech(root, http, decoder, scope, models = listOf(model), spareBytes = spare, releaseAfterMs = releaseAfterMs)

    private suspend fun FileOnDeviceSpeech.settled(): SpeechModelState = withTimeout(10_000) {
        states.first { it[model.id] !is SpeechModelState.Downloading }.getValue(model.id)
    }

    @Test
    fun aModelDownloadsFromItsPinnedRevisionAndIsCheckedBeforeUse() = runBlocking {
        val speech = speech(server())
        assertFalse(speech.installed(model.id))
        speech.download(model.id)
        assertEquals(SpeechModelState.Installed, speech.settled())
        assertTrue(speech.installed(model.id))
        assertContentEquals(encoder, File(root, "tiny-test/tiny-encoder.onnx").readBytes())
        assertEquals(
            listOf("https://models.test/someone/tiny/resolve/abc123/tiny-encoder.onnx", "https://models.test/someone/tiny/resolve/abc123/tiny-tokens.txt"),
            requests.map { it.first },
        )
        // Installed it stays, for the next start of the app.
        assertTrue(speech(server()).installed(model.id))
    }

    @Test
    fun aDownloadThatStoppedCarriesOnFromItsPart() = runBlocking {
        File(root, "tiny-test").mkdirs()
        File(root, "tiny-test/tiny-encoder.onnx.part").writeBytes(encoder.copyOfRange(0, 2_000))
        val speech = speech(server())
        speech.download(model.id)
        assertEquals(SpeechModelState.Installed, speech.settled())
        assertEquals("bytes=2000-", requests.first().second)
        assertContentEquals(encoder, File(root, "tiny-test/tiny-encoder.onnx").readBytes())
        assertFalse(File(root, "tiny-test/tiny-encoder.onnx.part").exists())
    }

    @Test
    fun aFileThatDoesntMatchItsChecksumIsThrownAway() = runBlocking {
        val speech = speech(server(corrupt = true))
        speech.download(model.id)
        val failed = assertIs<SpeechModelState.Failed>(speech.settled())
        assertEquals(SpeechModelProblem.Checksum, failed.problem)
        assertFalse(speech.installed(model.id))
        assertFalse(File(root, "tiny-test/tiny-encoder.onnx").exists())
        assertFalse(File(root, "tiny-test/tiny-encoder.onnx.part").exists())
    }

    @Test
    fun withoutRoomForItNothingIsDownloaded() = runBlocking {
        val speech = speech(server(), spare = Long.MAX_VALUE / 2)
        speech.download(model.id)
        assertEquals(SpeechModelProblem.NoSpace, assertIs<SpeechModelState.Failed>(speech.settled()).problem)
        assertTrue(requests.isEmpty())
    }

    @Test
    fun deletingTakesEveryFileAwayAndLetsGoOfTheModel() = runBlocking {
        val decoder = FakeDecoder()
        val speech = speech(server(), decoder)
        speech.download(model.id)
        speech.settled()
        speech.delete(model.id)
        assertFalse(File(root, "tiny-test").exists())
        assertEquals(SpeechModelState.NotInstalled, speech.states.value[model.id])
        assertTrue(decoder.released > 0)
    }

    @Test
    fun aLongRecordingIsWrittenDownByWhisperInPiecesAndAClickIsNothing() = runBlocking {
        val decoder = FakeDecoder()
        val speech = speech(server(), decoder)
        speech.download(model.id)
        speech.settled()
        // 60 s at 16 kHz: Whisper hears 28 s at a time.
        val minute = SpeechPcm(ByteArray(60 * 16_000 * 2), 16_000, 1)
        assertEquals("piece piece piece", speech.transcribe(model.id, minute, "en"))
        assertEquals(listOf(28 * 16_000, 28 * 16_000, 4 * 16_000), decoder.lengths)
        assertEquals("en", decoder.language)
        assertEquals("", speech.transcribe(model.id, SpeechPcm(ByteArray(3_200), 16_000, 1), null))
        assertEquals(3, decoder.lengths.size)
    }

    @Test
    fun aModelLeftUnusedIsLetGoOf() = runBlocking {
        val decoder = FakeDecoder()
        val speech = speech(server(), decoder, releaseAfterMs = 50)
        speech.download(model.id)
        speech.settled()
        speech.transcribe(model.id, SpeechPcm(ByteArray(16_000 * 2), 16_000, 1), null)
        assertEquals(0, decoder.released)
        withTimeout(5_000) { while (decoder.released == 0) kotlinx.coroutines.delay(10) }
    }

    private class FakeDecoder : SpeechModelDecoder {
        val lengths = mutableListOf<Int>()
        var language: String? = null
        @Volatile var released = 0
        override fun unsupported(): OnDeviceSpeechUnsupported? = null
        override fun decode(model: SpeechModelSpec, dir: File, samples: FloatArray, sampleRate: Int, language: String?): String {
            assertTrue(File(dir, model.file("encoder").name).isFile)
            lengths += samples.size
            this.language = language
            return " piece "
        }
        override fun release() {
            released++
        }
    }

    private companion object {
        fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}
