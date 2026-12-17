package dev.hermeskotlin.core.voice.engines

import dev.hermeskotlin.core.voice.SpeechPlayer
import dev.hermeskotlin.core.voice.SpokenAudio
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeout
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.ReceiveChannel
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

class KokoroVoiceTest {
    private val root: File = Files.createTempDirectory("kokoro").toFile()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val model = ByteArray(9_000) { (it * 13).toByte() }
    private val tokens = "a 0\nb 1\n".encodeToByteArray()
    private val files = listOf(
        KokoroFile("model.int8.onnx", model.size.toLong(), sha256(model), sha256 = true),
        KokoroFile("espeak-ng-data/tokens.txt", tokens.size.toLong(), gitBlobSha1(tokens), sha256 = false),
    )
    private val asked = mutableListOf<String>()

    @AfterTest
    fun cleanUp() {
        scope.cancel()
        root.deleteRecursively()
    }

    private fun server(corrupt: String? = null) = HttpClient(MockEngine { request ->
        val path = request.url.encodedPath.removePrefix("/pack/")
        synchronized(asked) { asked += path }
        val whole = when (path) {
            "model.int8.onnx" -> model
            "espeak-ng-data/tokens.txt" -> tokens
            else -> return@MockEngine respond("", HttpStatusCode.NotFound)
        }
        respond(if (path == corrupt) whole.copyOf().also { it[0] = (it[0] + 1).toByte() } else whole, HttpStatusCode.OK)
    }) { install(HttpTimeout) }

    private fun voice(http: HttpClient, synth: KokoroSynth = FakeSynth()) =
        FileKokoroVoice(root, http, synth, scope, files = files, url = { "https://models.test/pack/${it.path}" }, spareBytes = 0)

    private suspend fun KokoroVoice.settled(): KokoroState = withTimeout(10_000) { state.first { it !is KokoroState.Downloading } }

    @Test
    fun thePackDownloadsAndEveryFileIsChecked() = runBlocking {
        val voice = voice(server())
        assertEquals(KokoroState.NotInstalled, voice.state.value)
        voice.download()
        assertEquals(KokoroState.Installed, voice.settled())
        assertContentEquals(tokens, File(root, "espeak-ng-data/tokens.txt").readBytes())
        assertEquals(listOf("model.int8.onnx", "espeak-ng-data/tokens.txt"), asked)
        // Found again as installed by a new start of the app.
        assertEquals(KokoroState.Installed, voice(server()).state.value)
    }

    @Test
    fun aSmallFileThatDoesntMatchItsGitHashIsRefused() = runBlocking {
        val voice = voice(server(corrupt = "espeak-ng-data/tokens.txt"))
        voice.download()
        val failed = assertIs<KokoroState.Failed>(voice.settled())
        assertEquals(SpeechModelProblem.Checksum, failed.problem)
        assertFalse(File(root, "espeak-ng-data/tokens.txt").exists())
    }

    @Test
    fun aBigFileThatDoesntMatchItsSha256IsRefused() = runBlocking {
        val voice = voice(server(corrupt = "model.int8.onnx"))
        voice.download()
        assertEquals(SpeechModelProblem.Checksum, assertIs<KokoroState.Failed>(voice.settled()).problem)
    }

    @Test
    fun itReadsEachPhraseInItsLanguagesVoiceAndDeletes() = runBlocking {
        val synth = FakeSynth()
        val voice = voice(server(), synth)
        val player = FakePlayer()
        assertFalse(voice.speak(listOf("Hi." to "en"), player, 1f) { 0 })
        voice.download()
        voice.settled()
        assertTrue(voice.speak(listOf("Hi." to "en", "你好。" to "zh", " " to "en"), player, 1.25f) { if (it == "zh") 3 else 1 })
        assertEquals(listOf("Hi." to 1, "你好。" to 3), synth.made)
        assertEquals(listOf(1.25f, 1.25f), synth.speeds)
        assertEquals(24_000, player.rate)
        // Two samples a phrase, 16-bit: 8 bytes.
        assertEquals(8, player.bytes)
        voice.delete()
        assertEquals(KokoroState.NotInstalled, voice.state.value)
        assertFalse(root.exists())
    }

    @Test
    fun gitsBlobIdsAreWhatGitWouldSay() {
        assertEquals("e69de29bb2d1d6434b8b29ae775ad8c2e48c5391", gitBlobSha1(ByteArray(0)))
        assertEquals("ce013625030ba8dba906f756967f9e9ca394464a", gitBlobSha1("hello\n".encodeToByteArray()))
    }

    @Test
    fun thePinnedPackIsWhole() {
        val pack = KokoroPack.files
        assertEquals(375, pack.size)
        assertEquals(215_226_513L, KokoroPack.totalBytes)
        val onnx = pack.single { it.path == "model.int8.onnx" }
        assertTrue(onnx.sha256)
        assertEquals("05d793700b0b507f760c183c0e39bdd6a97b43d32fdc7bf7b54a5179f1b11222", onnx.hash)
        assertTrue(pack.any { it.path.startsWith("espeak-ng-data/") && !it.sha256 })
        assertTrue(listOf("voices.bin", "tokens.txt", "lexicon-us-en.txt", "lexicon-zh.txt", "dict/jieba.dict.utf8", "phone-zh.fst").all { p -> pack.any { it.path == p } })
        assertEquals(
            "https://huggingface.co/csukuangfj/kokoro-int8-multi-lang-v1_1/resolve/1355334be009ccce397060ee639a874137a128fa/voices.bin",
            KokoroPack.url(pack.single { it.path == "voices.bin" }),
        )
        // An unknown pick falls back to the language's first voice.
        assertEquals(3, KokoroPack.speaker(99, "zh").id)
        assertEquals(0, KokoroPack.speaker(3, "en").id)
    }

    @Test
    fun floatsBecomeLittleEndian16BitPcm() {
        assertContentEquals(byteArrayOf(0, 0, 0xFF.toByte(), 0x7F, 1, 0x80.toByte()), kokoroPcm16(floatArrayOf(0f, 1f, -1f)))
    }

    private class FakeSynth : KokoroSynth {
        val made = mutableListOf<Pair<String, Int>>()
        val speeds = mutableListOf<Float>()
        override fun unsupported(): OnDeviceSpeechUnsupported? = null
        override fun sampleRate(dir: File): Int = 24_000
        override fun generate(dir: File, text: String, speaker: Int, speed: Float): Pair<FloatArray, Int> {
            assertTrue(File(dir, "model.int8.onnx").isFile)
            made += text to speaker
            speeds += speed
            return floatArrayOf(0.5f, -0.5f) to 24_000
        }
        override fun release() = Unit
    }

    private class FakePlayer : SpeechPlayer {
        var rate = 0
        var bytes = 0
        override suspend fun play(audio: SpokenAudio) = Unit
        override suspend fun playPcm(sampleRate: Int, channels: Int, chunks: ReceiveChannel<ByteArray>, onSound: (Boolean) -> Unit) {
            rate = sampleRate
            for (chunk in chunks) bytes += chunk.size
        }
    }

    private companion object {
        fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}
