package dev.hermeskotlin.ui.magpie

import dev.hermeskotlin.core.magpie.MagpieApi
import dev.hermeskotlin.core.magpie.PlaygroundReply
import dev.hermeskotlin.core.magpie.PlaygroundResult
import dev.hermeskotlin.core.magpie.decodeMagpie
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.remember
import dev.hermeskotlin.core.network.ApiResult
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertTrue

/** The Playground drawn from a synthetic model list, a finished run and a voice clip; nothing is sent anywhere. */
class MagpiePlaygroundSnapshotTest {

    private val reply = MagpieApi.parseReply(
        """
        {"schema":4,"errors":[],
         "chat":[["acme/model-a","Model A",0.15,0.6,128000],["acme/model-b","Model B Large",3,15,200000],
                 ["beta/model-c","",0.5,1.5,1000000],["gamma/model-d",null,null,null,32000]],
         "speech":[{"id":"free-tts/voice-a","name":"voice-a","free":true},{"id":"acme-tts/voice-b","name":"voice-b","free":false}],
         "hermes_model":"acme/model-b"}
        """.trimIndent(),
    ).decodeMagpie<PlaygroundReply>()

    private fun state(): MagpiePlaygroundState = MagpiePlaygroundState().apply {
        models = listOf("acme/model-b", "acme/model-a", "beta/model-c")
        prompt.setTextAndPlaceCursorAtEnd("Explain in two sentences why the sky is blue.")
        speechText.setTextAndPlaceCursorAtEnd("Hello from the voice preview.")
        val results = listOf(
            PlaygroundResult(
                model = "acme/model-b", ok = true, ms = 2400.0, tokensIn = 24, tokensOut = 61, tps = 25.4, cost = 0.000987, finish = "stop",
                served = "acme/model-b",
                text = "Sunlight scatters off the gases in the air, and shorter blue wavelengths scatter far more than red ones. " +
                    "So wherever you look away from the sun, that scattered blue light reaches your eyes.",
            ),
            PlaygroundResult(
                model = "acme/model-a", ok = true, ms = 900.0, tokensIn = 22, tokensOut = 48, tps = 53.3, cost = 0.000032, finish = "stop",
                served = "acme/model-a-2024", text = "Air molecules scatter blue light more strongly than red (Rayleigh scattering). Our eyes see that scattered blue all over the sky.",
            ),
            PlaygroundResult(model = "beta/model-c", ok = true, ms = 30500.0, tokensIn = 25, tokensOut = 400, reasoning = true, finish = "length"),
        )
        runs.add(MagpiePlaygroundRun(2, 1_765_368_000_000, "Explain in two sentences why the sky is blue.", 400, results))
        runs.add(
            MagpiePlaygroundRun(
                1, 1_765_367_000_000, "Write a haiku about routers.", 400,
                listOf(PlaygroundResult(model = "acme/model-a", ok = true, ms = 700.0, text = "Packets in the night"), PlaygroundResult(model = "gone/model", ok = false, ms = 120.0, error = "404 model not found")),
            ),
        )
        clip = MagpiePlaygroundClip("free-tts/voice-a", ByteArray(4), "audio/mpeg", 18_432, 640.0, 1_765_368_100_000)
    }

    /** Actions that never reach anything: the buttons draw enabled, and a tap would do nothing. */
    private val inert = object : MagpiePlaygroundActions {
        override suspend fun chat(body: JsonObject): ApiResult<JsonObject> = ApiResult.Unavailable("test")
        override suspend fun speech(body: JsonObject): ApiResult<JsonObject> = ApiResult.Unavailable("test")
        override suspend fun play(clip: MagpiePlaygroundClip) = Unit
        override fun copy(value: String) = Unit
    }

    @Test
    fun phoneViewport() {
        val longLabels = reply.copy(chat = reply.chat.map { it.copy(name = "Aurora ${it.id.substringAfter('/')} Multilingual Reasoning Preview 2026-12") })
        magpieLunaPhoneSnapshots(MagpieTab.Playground) {
            val composer = remember { state().apply { models = listOf("acme/model-b", "gamma/model-d") } }
            MagpiePlaygroundView(longLabels, composer, inert)
        }
    }

    @Test
    fun phoneLight() {
        val file = magpieLunaSnapshot("playground-phone-light", heightDp = 3000, page = MagpieTab.Playground) { MagpiePlaygroundView(reply, state(), inert) }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun phoneDark() {
        val file = magpieLunaSnapshot("playground-phone-dark", heightDp = 3000, dark = true, page = MagpieTab.Playground) { MagpiePlaygroundView(reply, state()) }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun desktop() {
        val file = magpieLunaSnapshot("playground-desktop", widthDp = 1100, heightDp = 1900) { MagpiePlaygroundView(reply, state(), inert) }
        assertTrue(file.length() > 1000)
    }

    @Test
    fun freshWithAFailedRun() {
        val fresh = MagpiePlaygroundState().apply {
            error = "Pick at least one model and type a prompt."
            runs.add(MagpiePlaygroundRun(1, 1_765_368_000_000, "Hi", 400, listOf(PlaygroundResult(model = "acme/model-a", ok = false, ms = 180000.0, error = "timed out"))))
        }
        val file = magpieLunaSnapshot("playground-fresh", heightDp = 2000) { MagpiePlaygroundView(reply, fresh) }
        assertTrue(file.length() > 1000)
    }
}
