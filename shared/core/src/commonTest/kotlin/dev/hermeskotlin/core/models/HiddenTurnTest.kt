package dev.hermeskotlin.core.models

import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.rpc.GatewayEvent
import dev.hermeskotlin.core.rpc.RpcException
import dev.hermeskotlin.core.settings.ModelCheckStatus
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HiddenTurnTest {

    private class FakeWire(private val script: suspend FakeWire.(String, JsonObject) -> JsonElement?) : HiddenTurnWire {
        val calls = mutableListOf<Pair<String, JsonObject>>()
        override val events = MutableSharedFlow<GatewayEvent>(extraBufferCapacity = 64)
        override suspend fun request(method: String, params: JsonObject): JsonElement? {
            calls += method to params
            return script(method, params)
        }

        fun emit(type: String, payload: String) {
            events.tryEmit(GatewayEvent(type, HermesJson.parseToJsonElement(payload), sessionId = "rt", seq = null))
        }
    }

    private fun created() = buildJsonObject {
        put("session_id", "rt")
        put("stored_session_id", "st")
    }

    @Test
    fun aTurnThatAnswersIsReadAndItsSessionClosedAndDeleted() = runTest {
        val wire = FakeWire { method, _ ->
            when (method) {
                "session.create" -> created()
                "prompt.submit" -> {
                    emit("message.delta", """{"text":"O"}""")
                    emit("message.delta", """{"text":"K"}""")
                    emit("message.complete", """{"text":"OK","status":"complete","usage":{"model":"small"}}""")
                    JsonObject(emptyMap())
                }
                else -> JsonPrimitive(true)
            }
        }
        val result = runHiddenTurn(wire, "bot", "small", "magpie", MODEL_CHECK_PROMPT, listOf("user" to "hi", "assistant" to "hello"), 5_000)
        assertEquals("OK", result.text)
        assertEquals("small", result.model)
        assertEquals(ModelCheckStatus.Working, classifyModelCheck(result, 1).status)
        val create = wire.calls.first { it.first == "session.create" }.second
        assertEquals(JsonPrimitive(true), create["hidden"])
        assertEquals(JsonPrimitive("small"), create["model"])
        assertTrue(create["messages"].toString().contains("hello"))
        val methods = wire.calls.map { it.first }
        assertTrue("session.close" in methods && "session.delete" in methods)
        assertEquals(JsonPrimitive("st"), wire.calls.last { it.first == "session.delete" }.second["session_id"])
    }

    @Test
    fun anApprovalIsDeclinedAndAFailureClassifiedByItsSurface() = runTest {
        val wire = FakeWire { method, _ ->
            when (method) {
                "session.create" -> created()
                "prompt.submit" -> {
                    emit("approval.request", """{"prompt_id":"p1","command":"rm -rf /"}""")
                    emit("message.complete", """{"text":"","status":"error","error":"Bad key","error_surface":{"layer":"provider","code":"auth","retryable":false}}""")
                    JsonObject(emptyMap())
                }
                else -> JsonPrimitive(true)
            }
        }
        val result = runHiddenTurn(wire, null, null, null, "q", emptyList(), 5_000)
        val check = classifyModelCheck(result, 1)
        assertEquals(ModelCheckStatus.Failed, check.status)
        assertEquals("auth", check.reason)
        val deny = wire.calls.first { it.first == "approval.respond" }.second
        assertEquals(JsonPrimitive("deny"), deny["choice"])
        assertEquals(JsonPrimitive("p1"), deny["prompt_id"])
        // No model was named, so the profile's own runs.
        assertEquals(null, wire.calls.first { it.first == "session.create" }.second["model"])
    }

    @Test
    fun aRefusedCreateIsAFailureAndADroppedLinkSaysNothing() = runTest {
        val refused = FakeWire { _, _ -> throw RpcException(4002, "Unknown model", "model_not_found") }
        val failed = classifyModelCheck(runHiddenTurn(refused, null, "x", "p", "q", emptyList(), 5_000), 1)
        assertEquals(ModelCheckStatus.Failed, failed.status)
        assertEquals("model_not_found", failed.reason)
        assertEquals(ModelCheckStatus.Untested, classifyModelCheck(HiddenTurnResult(dropped = true), 1).status)
    }

    @Test
    fun noEndInTimeIsATimeout() = runTest {
        val wire = FakeWire { method, _ -> if (method == "session.create") created() else JsonObject(emptyMap()) }
        val result = runHiddenTurn(wire, null, null, null, "q", emptyList(), 1_000)
        assertTrue(result.timedOut)
        assertEquals("timeout", classifyModelCheck(result, 1).reason)
        assertTrue(wire.calls.any { it.first == "session.delete" })
    }
}
