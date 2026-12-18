package dev.hermeskotlin.core.voice.qwen

import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class QwenRealtimeTest {
    @Test
    fun readsTheEventsACallActsOn() {
        assertEquals(QwenServerEvent.SessionCreated("qwen-audio-3.1-realtime-plus"), parseQwenServerEvent("""{"type":"session.created","session":{"model":"qwen-audio-3.1-realtime-plus"}}"""))
        assertEquals(QwenServerEvent.SessionUpdated, parseQwenServerEvent("""{"type":"session.updated","session":{}}"""))
        assertEquals(QwenServerEvent.SpeechStarted("item_1", 1200), parseQwenServerEvent("""{"type":"input_audio_buffer.speech_started","audio_start_ms":1200,"item_id":"item_1"}"""))
        assertEquals(QwenServerEvent.InputCommitted("item_1"), parseQwenServerEvent("""{"type":"input_audio_buffer.committed","item_id":"item_1"}"""))
        assertEquals(
            QwenServerEvent.InputTranscript("item_1", "What's on today"),
            parseQwenServerEvent("""{"type":"conversation.item.input_audio_transcription.completed","item_id":"item_1","transcript":"What's on today"}"""),
        )
        assertEquals(QwenServerEvent.OutputDelta("item_2", "Let me"), parseQwenServerEvent("""{"type":"response.audio_transcript.delta","item_id":"item_2","delta":"Let me"}"""))
        assertEquals(
            QwenServerEvent.FunctionCall("call_1", "ask_hermes", """{"request":"my agenda"}"""),
            parseQwenServerEvent("""{"type":"response.function_call_arguments.done","call_id":"call_1","name":"ask_hermes","arguments":"{\"request\":\"my agenda\"}"}"""),
        )
        assertEquals(QwenServerEvent.ResponseDone("resp_1", "cancelled"), parseQwenServerEvent("""{"type":"response.done","response":{"id":"resp_1","status":"cancelled"}}"""))
        val audio = parseQwenServerEvent("""{"type":"response.audio.delta","response_id":"resp_1","delta":"AAEC"}""")
        assertIs<QwenServerEvent.Audio>(audio)
        assertEquals(listOf<Byte>(0, 1, 2), audio.pcm.toList())
        val failure = parseQwenServerEvent("""{"type":"error","error":{"type":"server_error","code":"x","message":"Quota exceeded"}}""")
        assertEquals(QwenServerEvent.Failure("Quota exceeded", fatal = true, code = "x"), failure)
        assertEquals(QwenServerEvent.Ignored, parseQwenServerEvent("not json"))
        assertEquals(QwenServerEvent.Ignored, parseQwenServerEvent("""{"type":"response.audio.delta","delta":"%%%"}"""))
    }

    @Test
    fun theSessionSetupHandsRequestsToHermesAsAFunction() {
        val update = Json.parseToJsonElement(QwenClientEvents.sessionUpdate("Be brief.", "longanqian_v3.1")).jsonObject
        val session = update["session"]!!.jsonObject
        assertEquals("session.update", update["type"]!!.jsonPrimitive.content)
        assertEquals("longanqian_v3.1", session["voice"]!!.jsonPrimitive.content)
        assertEquals("Be brief.", session["instructions"]!!.jsonPrimitive.content)
        val tool = session["tools"]!!.jsonArray.single().jsonObject["function"]!!.jsonObject
        assertEquals(QWEN_HERMES_TOOL, tool["name"]!!.jsonPrimitive.content)
        assertEquals("server_vad", session["turn_detection"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        // No voice set: the model's own default, not an empty name.
        assertNull(Json.parseToJsonElement(QwenClientEvents.sessionUpdate("x", " ")).jsonObject["session"]!!.jsonObject["voice"])
        assertEquals("my agenda", qwenToolRequest("""{"request":" my agenda "}"""))
        assertEquals("", qwenToolRequest("nope"))
    }

    @Test
    fun anAddressBecomesTheProxySocketOrStaysAFullOne() {
        assertEquals("ws://192.168.1.20:8787/v1/qwen/realtime", qwenLiveWebSocketUrl("192.168.1.20:8787"))
        assertEquals("ws://qwen.fixture.example:8787/v1/qwen/realtime", qwenLiveWebSocketUrl("http://qwen.fixture.example:8787/"))
        assertEquals("wss://qwen.fixture.example/v1/qwen/realtime", qwenLiveWebSocketUrl("https://qwen.fixture.example"))
        assertEquals(
            "wss://dashscope-intl.aliyuncs.com/api-ws/v1/realtime?model=qwen-audio-3.1-realtime-flash",
            qwenLiveWebSocketUrl("wss://dashscope-intl.aliyuncs.com/api-ws/v1/realtime?model=qwen-audio-3.1-realtime-flash"),
        )
        assertEquals("ws://[::1]:8787/v1/qwen/realtime", qwenLiveWebSocketUrl("[::1]:8787"))
        for (bad in listOf("", "  ", "ftp://x", "http://", ":8787", "host:99999", "user:secret@host", "a b")) {
            assertNull(qwenLiveWebSocketUrl(bad), bad)
        }
    }

    @Test
    fun audioFromACutReplyNeverPlaysOverTheNext() {
        val gate = QwenPlaybackGate()
        gate.onResponseCreated("r1")
        assertTrue(gate.shouldPlay("r1"))
        gate.interrupt()
        assertTrue(!gate.shouldPlay("r1"))
        gate.onResponseCreated("r2")
        assertTrue(!gate.shouldPlay("r1"))
        assertTrue(gate.shouldPlay("r2"))
    }

    @Test
    fun theServerIsKeptInTheStoreNotInSettings() = runTest {
        val store = InMemoryKeyValueStore()
        val servers = QwenLiveServers(store)
        assertNull(servers.load())
        servers.save(QwenLiveServer(" 192.168.1.20:8787 ", " token-fixture ", ""))
        assertEquals(QwenLiveServer("192.168.1.20:8787", "token-fixture", ""), servers.load())
        assertTrue(servers.load()!!.ready)
        // Emptied, it's gone, not an empty record.
        servers.save(QwenLiveServer())
        assertNull(store.get("engines4.qwen_live_server"))
        store.put("engines4.qwen_live_server", "garbage")
        assertNull(servers.load())
    }

    @Test
    fun aFailureSaysWhatToCheckWithoutTheKey() {
        assertTrue("key" in friendlyQwenError("HTTP 401 Unauthorized"))
        assertTrue("address" in friendlyQwenError("Unable to resolve host qwen.fixture.example"))
        assertTrue("isn’t running" in friendlyQwenError("Failed to connect: Connection refused"))
        assertEquals("The Qwen live connection failed.", friendlyQwenError(null))
    }
}
