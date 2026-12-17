package dev.hermeskotlin.core.appearance3

import dev.hermeskotlin.core.chat.asObjectList
import dev.hermeskotlin.core.chat.boolean
import dev.hermeskotlin.core.chat.int
import dev.hermeskotlin.core.chat.string
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.rpc.JsonRpcClient
import dev.hermeskotlin.core.rpc.RpcException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/** A provider the gateway can draw a pet with (`pet.generate.status`). */
data class Appearance3PetProvider(val name: String, val label: String, val default: Boolean)

/** Whether pet generation is set up on the gateway, and with which providers. */
data class Appearance3PetStatus(val available: Boolean, val providers: List<Appearance3PetProvider>) {
    /** The provider a generation goes to when none is picked. */
    val defaultProvider: Appearance3PetProvider? get() = providers.firstOrNull { it.default } ?: providers.firstOrNull()
}

/** The drafts of one `pet.generate`: [token] names them for `pet.hatch` and `pet.cancel`. */
data class Appearance3PetDrafts(val token: String, val drafts: Map<Int, ByteArray>)

/** A pet that `pet.hatch` drew and installed, not yet adopted. */
data class Appearance3HatchedPet(val slug: String, val displayName: String, val warnings: List<String>)

/** How far a hatch is: rows drawn out of [total], the one just drawn ([state]). */
data class Appearance3HatchProgress(val state: String?, val done: Int, val total: Int)

/**
 * Pictures the gateway draws on request: a bot's picture (`image.generate`) and a new pet (`pet.generate`, `pet.hatch`,
 * `pet.cancel`, `pet.remove`), as Hermes Desktop asks for them. Each is a paid request to the gateway's image model, so
 * nothing here runs except on the user's tap, once.
 */
class Appearance3Generation(private val connection: GatewayConnection) {

    /**
     * The image model `image.generate` goes to, as `image_gen` names it in the gateway's config (provider and model);
     * null when the config doesn't say (the gateway then uses its default).
     */
    suspend fun imageModel(): String? {
        val reply = client().request("config.get", buildJsonObject { put("key", "full") }) as? JsonObject
        val section = (reply?.get("config") as? JsonObject)?.get("image_gen") as? JsonObject ?: return null
        val provider = section.string("provider")?.trim()?.takeIf { it.isNotEmpty() }
        val model = section.string("model")?.trim()?.takeIf { it.isNotEmpty() }
        return listOfNotNull(provider, model).joinToString(" · ").takeIf { it.isNotEmpty() }
    }

    /** Whether the gateway has an image backend at all (`image.generate` with `probe`, which draws nothing). */
    suspend fun imageAvailable(): Boolean {
        val reply = client().request("image.generate", buildJsonObject { put("probe", true) }) as? JsonObject
        return reply.boolean("available") == true
    }

    /** One square picture of [prompt]; throws with the gateway's reason when it can't. */
    @OptIn(ExperimentalEncodingApi::class)
    suspend fun generateImage(prompt: String): ByteArray {
        val reply = client().request(
            "image.generate",
            buildJsonObject {
                put("prompt", prompt)
                put("aspect_ratio", "square")
                put("max_bytes", IMAGE_MAX_BYTES)
            },
            timeoutMs = IMAGE_TIMEOUT_MS,
        ) as? JsonObject
        if (reply.boolean("success") != true) throw RpcException(0, reply.string("error") ?: "The picture wasn't made.")
        val data = reply.string("image_data") ?: throw RpcException(0, "The gateway made the picture but couldn't send it.")
        return Base64.decode(data.substringAfter("base64,"))
    }

    suspend fun petStatus(): Appearance3PetStatus {
        val reply = client().request("pet.generate.status", buildJsonObject {}) as? JsonObject
        val providers = reply?.get("providers").asObjectList().mapNotNull { row ->
            val name = row.string("name") ?: return@mapNotNull null
            Appearance3PetProvider(name, row.string("label") ?: name, row.boolean("default") == true)
        }
        return Appearance3PetStatus(reply.boolean("available") == true, providers)
    }

    /**
     * Asks for [count] draft looks of a pet described by [prompt] (or drawn after [reference], a picture's bytes),
     * reporting the run's token as soon as the gateway names it ([onToken], for Stop) and each draft as it lands
     * ([onDraft]); returns them all when the gateway is done.
     */
    @OptIn(ExperimentalEncodingApi::class)
    suspend fun generatePet(
        prompt: String,
        reference: ByteArray?,
        provider: String?,
        count: Int = PET_DRAFTS,
        onToken: (String) -> Unit = {},
        onDraft: (Int, ByteArray) -> Unit = { _, _ -> },
    ): Appearance3PetDrafts = coroutineScope {
        val client = client()
        var token: String? = null
        // Listening before asking, so the first draft isn't missed.
        val progress = launch(start = CoroutineStart.UNDISPATCHED) {
            client.events.filter { it.type == "pet.generate.progress" }.collect { event ->
                val payload = event.payload as? JsonObject ?: return@collect
                val eventToken = payload.string("token") ?: return@collect
                if (token == null) token = eventToken.also(onToken)
                if (eventToken != token) return@collect
                val index = payload.int("index") ?: return@collect
                val image = payload.string("dataUri")?.let { decodeDataUri(it) } ?: return@collect
                onDraft(index, image)
            }
        }
        try {
            val reply = client.request(
                "pet.generate",
                buildJsonObject {
                    if (prompt.isNotBlank()) put("prompt", prompt.trim())
                    reference?.let { put("referenceImage", "data:image/png;base64," + Base64.encode(it)) }
                    put("count", count.coerceIn(1, PET_DRAFTS))
                    provider?.let { put("provider", it) }
                },
                timeoutMs = PET_TIMEOUT_MS,
            ) as? JsonObject
            val drafts = reply?.get("drafts").asObjectList().mapNotNull { row ->
                val index = row.int("index") ?: return@mapNotNull null
                row.string("dataUri")?.let { decodeDataUri(it) }?.let { index to it }
            }.toMap()
            val runToken = reply.string("token") ?: token ?: throw RpcException(0, "The gateway didn't name the drafts.")
            if (drafts.isEmpty()) throw RpcException(0, "No drafts came back.")
            Appearance3PetDrafts(runToken, drafts)
        } finally {
            progress.cancel()
        }
    }

    /**
     * Draws the full animated pet from draft [index] of [token] and installs it (not adopted: [adopt] or [remove] it
     * after). [cancelToken] names this hatch for [cancel]; [onProgress] gets each row as it's drawn.
     */
    suspend fun hatch(
        token: String,
        index: Int,
        name: String,
        prompt: String,
        provider: String?,
        cancelToken: String,
        onProgress: (Appearance3HatchProgress) -> Unit = {},
    ): Appearance3HatchedPet = coroutineScope {
        val client = client()
        val progress = launch(start = CoroutineStart.UNDISPATCHED) {
            client.events.filter { it.type == "pet.hatch.progress" }.collect { event ->
                val payload = event.payload as? JsonObject ?: return@collect
                if (payload.string("event") != "row") return@collect
                val done = payload.string("done")?.toIntOrNull() ?: payload.int("done") ?: return@collect
                val total = payload.string("total")?.toIntOrNull() ?: payload.int("total") ?: return@collect
                onProgress(Appearance3HatchProgress(payload.string("state"), done, total))
            }
        }
        try {
            val reply = client.request(
                "pet.hatch",
                buildJsonObject {
                    put("token", token)
                    put("index", index)
                    put("name", name.trim())
                    put("cancelToken", cancelToken)
                    if (prompt.isNotBlank()) put("prompt", prompt.trim())
                    provider?.let { put("provider", it) }
                },
                timeoutMs = HATCH_TIMEOUT_MS,
            ) as? JsonObject
            val slug = reply.string("slug")?.takeIf { reply.boolean("ok") == true } ?: throw RpcException(0, "The pet didn't hatch.")
            val warnings = (reply?.get("warnings") as? kotlinx.serialization.json.JsonArray).orEmpty()
                .mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            Appearance3HatchedPet(slug, reply.string("displayName") ?: name.trim(), warnings)
        } finally {
            progress.cancel()
        }
    }

    /** Stops a generation or a hatch by its token (the gateway lets it go at its next step). */
    suspend fun cancel(token: String) {
        client().request("pet.cancel", buildJsonObject { put("token", token) })
    }

    /** Takes a hatched pet off the gateway (a hatch the user didn't keep). */
    suspend fun remove(slug: String, profile: String?) {
        client().request("pet.remove", buildJsonObject {
            put("slug", slug)
            profile?.let { put("profile", it) }
        })
    }

    private fun client(): JsonRpcClient = (connection.state.value as? ConnectionState.Connected)?.client
        ?: throw RpcException(0, "Not connected to the gateway.")

    companion object {
        /** Desktop asks for four drafts; each is one picture the image model draws. */
        const val PET_DRAFTS = 4

        /** Rows a hatch draws (agent/pet/generate: ~8 rows, each retried up to 3 times when it comes out wrong). */
        const val HATCH_ROWS = 8
        const val HATCH_MAX_IMAGES = 24

        /** A bot's picture is cut to 256 px; 4 MB is ample for the original. */
        private const val IMAGE_MAX_BYTES = 4_000_000
        private const val IMAGE_TIMEOUT_MS = 180_000L
        private const val PET_TIMEOUT_MS = 300_000L
        private const val HATCH_TIMEOUT_MS = 900_000L
    }
}

@OptIn(ExperimentalEncodingApi::class)
private fun decodeDataUri(uri: String): ByteArray? = runCatching { Base64.decode(uri.substringAfter("base64,")) }.getOrNull()
