package dev.hermeskotlin.core.voice.qwen

import dev.hermeskotlin.core.voice.LiveCommands
import dev.hermeskotlin.core.voice.LiveEvent
import dev.hermeskotlin.core.voice.LiveFragment
import dev.hermeskotlin.core.voice.LiveHistoryMessage
import dev.hermeskotlin.core.voice.LiveText
import dev.hermeskotlin.core.voice.parseLiveEvent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A Qwen session read as the live-call events LiveConversation knows, and its commands turned into Qwen's. */
class QwenLiveBridgeTest {
    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject
    private fun JsonObject.type() = this["type"]!!.jsonPrimitive.content
    private fun types(events: List<String>) = events.map { json(it).type() }

    private fun started(bridge: QwenLiveBridge = QwenLiveBridge()): QwenLiveBridge = bridge.apply {
        fromServer(QwenServerEvent.SessionCreated("qwen-audio-3.1-realtime-plus"))
        fromServer(QwenServerEvent.SessionUpdated)
    }

    @Test
    fun theSessionIsSetUpThenOpensWithTheChatSoFar() {
        val history = listOf(
            LiveHistoryMessage("user", listOf(LiveText("input_text", "Hi"))),
            LiveHistoryMessage("assistant", listOf(LiveText("output_text", "Hello there"))),
        )
        val bridge = QwenLiveBridge(voice = "longanqian_v3.1", history = history)
        val created = bridge.fromServer(QwenServerEvent.SessionCreated(null))
        assertEquals(listOf("session.update"), types(created.toServer))
        assertTrue(created.toConversation.isEmpty())
        // A second session.created doesn't set it up again.
        assertTrue(bridge.fromServer(QwenServerEvent.SessionCreated(null)).toServer.isEmpty())
        val updated = bridge.fromServer(QwenServerEvent.SessionUpdated)
        assertEquals(LiveEvent.Started, parseLiveEvent(updated.toConversation.single()))
        val opening = updated.toServer.map(::json)
        assertEquals(listOf("user", "assistant"), opening.map { it["item"]!!.jsonObject["role"]!!.jsonPrimitive.content })
        assertEquals("output_text", opening[1]["item"]!!.jsonObject["content"]!!.jsonArray.single().jsonObject["type"]!!.jsonPrimitive.content)
        assertTrue(bridge.started)
        // The voice's own updates later aren't another start.
        assertTrue(bridge.fromServer(QwenServerEvent.SessionUpdated).toConversation.isEmpty())
    }

    @Test
    fun wordsBecomeTheCallTranscriptWithTheirTimes() {
        val bridge = started()
        bridge.fromServer(QwenServerEvent.SpeechStarted("i1", 1_200))
        bridge.fromServer(QwenServerEvent.SpeechStopped("i1", 2_400))
        bridge.fromServer(QwenServerEvent.InputCommitted("i1"))
        val said = parseLiveEvent(bridge.fromServer(QwenServerEvent.InputTranscript("i1", " What's on today ")).toConversation.single())
        assertEquals(LiveEvent.Transcript(LiveFragment(LiveFragment.Speaker.User, "What's on today ", 1_200, 2_400)), said)
        val reply = parseLiveEvent(bridge.fromServer(QwenServerEvent.OutputDelta("i2", "Let me check")).toConversation.single())
        assertEquals(LiveEvent.Transcript(LiveFragment(LiveFragment.Speaker.Assistant, "Let me check", 0, 0)), reply)
        // Nothing heard is nothing said.
        assertTrue(bridge.fromServer(QwenServerEvent.InputTranscript("i3", "  ")).toConversation.isEmpty())
    }

    @Test
    fun aHandoffWaitsForThePersonsWordsToBeWrittenDown() {
        val bridge = started()
        bridge.fromServer(QwenServerEvent.InputCommitted("i1"))
        val call = bridge.fromServer(QwenServerEvent.FunctionCall("call_1", QWEN_HERMES_TOOL, """{"request":"my agenda"}"""))
        assertTrue(call.holding)
        assertTrue(call.toConversation.isEmpty())
        val written = bridge.fromServer(QwenServerEvent.InputTranscript("i1", "What's on my agenda"))
        assertEquals(
            listOf(LiveEvent.Transcript(LiveFragment(LiveFragment.Speaker.User, "What's on my agenda ", 0, 0)), LiveEvent.Delegation("call_1")),
            written.toConversation.map(::parseLiveEvent),
        )
        // Already released: the timer finds nothing.
        assertTrue(bridge.releaseHeld().isEmpty())
    }

    @Test
    fun wordsThatNeverComeAreTakenFromTheVoicesReadingOfTheRequest() {
        val bridge = started()
        bridge.fromServer(QwenServerEvent.InputCommitted("i1"))
        bridge.fromServer(QwenServerEvent.FunctionCall("call_1", QWEN_HERMES_TOOL, """{"request":"the weather in Lisbon"}"""))
        val released = bridge.releaseHeld().map(::parseLiveEvent)
        assertEquals(
            listOf(LiveEvent.Transcript(LiveFragment(LiveFragment.Speaker.User, "the weather in Lisbon ", 0, 0)), LiveEvent.Delegation("call_1")),
            released,
        )
        // A transcript that failed outright does the same.
        bridge.fromServer(QwenServerEvent.InputCommitted("i2"))
        bridge.fromServer(QwenServerEvent.FunctionCall("call_2", QWEN_HERMES_TOOL, """{"request":"and tomorrow"}"""))
        val failed = bridge.fromServer(QwenServerEvent.InputTranscriptFailed("i2")).toConversation.map(::parseLiveEvent)
        assertEquals(LiveEvent.Delegation("call_2"), failed.last())
        assertEquals("and tomorrow ", (failed.first() as LiveEvent.Transcript).fragment.text)
    }

    @Test
    fun hermesFirstWordsAnswerTheCallAndTheRestWaitForTheReplyToEnd() {
        val bridge = started()
        bridge.fromServer(QwenServerEvent.FunctionCall("call_1", QWEN_HERMES_TOOL, """{"request":"x"}"""))
        // The voice is still saying "let me check".
        bridge.fromServer(QwenServerEvent.ResponseCreated("r1"))
        assertTrue(bridge.fromConversation(LiveCommands.commentary("say_1", "call_1", "You have two meetings.")).isEmpty())
        assertTrue(bridge.fromConversation(LiveCommands.commentary("say_2", "call_1", "The first is at nine.")).isEmpty())
        val done = bridge.fromServer(QwenServerEvent.ResponseDone("r1", "completed")).toServer.map(::json)
        assertEquals(listOf("conversation.item.create", "conversation.item.create", "response.create"), done.map { it.type() })
        val output = done[0]["item"]!!.jsonObject
        assertEquals("function_call_output", output["type"]!!.jsonPrimitive.content)
        assertEquals("call_1", output["call_id"]!!.jsonPrimitive.content)
        assertEquals("You have two meetings.", json(output["output"]!!.jsonPrimitive.content)["hermes"]!!.jsonPrimitive.content)
        // The call has its output: the rest is a note to say.
        val note = done[1]["item"]!!.jsonObject
        assertEquals("system", note["role"]!!.jsonPrimitive.content)
        assertTrue("The first is at nine." in note["content"]!!.jsonArray.single().jsonObject["text"]!!.jsonPrimitive.content)
        // Asked for, not started yet: a note now waits rather than asking twice.
        assertTrue(bridge.fromConversation(LiveCommands.commentary("say_3", null, "Still there?")).isEmpty())
        bridge.fromServer(QwenServerEvent.ResponseCreated("r2"))
        assertEquals(listOf("conversation.item.create", "response.create"), types(bridge.fromServer(QwenServerEvent.ResponseDone("r2", "completed")).toServer))
    }

    @Test
    fun withNothingPlayingANoteIsSaidAtOnce() {
        val bridge = started()
        val out = bridge.fromConversation(LiveCommands.commentary("say_1", null, "The call ends in a minute."))
        assertEquals(listOf("conversation.item.create", "response.create"), types(out))
        // Progress is GPT-Live's to hint at; Qwen would read it out.
        assertTrue(bridge.fromConversation(LiveCommands.thinking("t1", null, "Searching")).isEmpty())
        assertTrue(bridge.fromConversation(LiveCommands.mute("m1", true)).isEmpty())
        assertTrue(bridge.fromConversation(LiveCommands.close()).isEmpty())
        assertTrue(bridge.fromConversation("garbage").isEmpty())
    }

    @Test
    fun beforeTheSessionIsUpWhatsSaidWaitsForIt() {
        val bridge = QwenLiveBridge()
        assertTrue(bridge.fromConversation(LiveCommands.commentary("say_1", null, "Hello")).isEmpty())
        assertTrue(bridge.fromConversation(LiveCommands.instructions("steer_1", "Ask for approvals.")).isEmpty())
        bridge.fromServer(QwenServerEvent.SessionCreated(null)).toServer.single().let { update ->
            assertTrue("Ask for approvals." in json(update)["session"]!!.jsonObject["instructions"]!!.jsonPrimitive.content)
        }
        assertEquals(listOf("session.started"), types(bridge.fromServer(QwenServerEvent.SessionUpdated).toConversation))
    }

    @Test
    fun steeringUpdatesTheInstructionsForTheRestOfTheCall() {
        val bridge = started()
        val update = json(bridge.fromConversation(LiveCommands.instructions("steer_1", "Ask every option.")).single())
        val instructions = update["session"]!!.jsonObject["instructions"]!!.jsonPrimitive.content
        assertTrue(instructions.startsWith(QWEN_LIVE_INSTRUCTIONS))
        assertTrue(instructions.endsWith("Ask every option."))
        assertNull(update["session"]!!.jsonObject["voice"])
    }

    @Test
    fun anotherFunctionIsRefusedAndNeverReachesHermes() {
        val bridge = started()
        val out = bridge.fromServer(QwenServerEvent.FunctionCall("call_9", "delete_everything", "{}"))
        assertTrue(out.toConversation.isEmpty())
        val sent = out.toServer.map(::json)
        assertEquals("function_call_output", sent.first()["item"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("response.create", sent.last().type())
    }

    @Test
    fun cuttingInStopsThePlaybackAndItsLateAudio() {
        val bridge = started()
        bridge.fromServer(QwenServerEvent.ResponseCreated("r1"))
        assertNotNull(bridge.fromServer(QwenServerEvent.Audio("r1", byteArrayOf(1, 2))).audio)
        assertTrue(bridge.fromServer(QwenServerEvent.SpeechStarted("i2", 9_000)).flushPlayback)
        assertNull(bridge.fromServer(QwenServerEvent.Audio("r1", byteArrayOf(3, 4))).audio)
        bridge.fromServer(QwenServerEvent.ResponseCreated("r2"))
        assertNotNull(bridge.fromServer(QwenServerEvent.Audio("r2", byteArrayOf(5, 6))).audio)
    }

    @Test
    fun aRefusedSetupIsTheCallsFailureAndAServerErrorEndsIt() {
        val bridge = QwenLiveBridge()
        bridge.fromServer(QwenServerEvent.SessionCreated(null))
        val refused = bridge.fromServer(QwenServerEvent.Failure("Unknown voice", fatal = false, code = "invalid_value"))
        assertEquals(LiveEvent.Failure("Unknown voice"), parseLiveEvent(refused.toConversation.single()))
        assertEquals("Unknown voice", bridge.setupFailure)
        val live = started()
        assertTrue(live.fromServer(QwenServerEvent.Failure("Cannot create response", fatal = false, code = "invalid_value")).toConversation.isEmpty())
        assertEquals("Quota exceeded", live.fromServer(QwenServerEvent.Failure("Quota exceeded", fatal = true, code = null)).fatal)
    }

    @Test
    fun aNewerRequestClosesOneHermesNeverAnsweredAloud() {
        val bridge = started()
        bridge.fromServer(QwenServerEvent.FunctionCall("call_1", QWEN_HERMES_TOOL, """{"request":"x"}"""))
        bridge.fromServer(QwenServerEvent.ResponseDone("r1", "completed"))
        bridge.fromServer(QwenServerEvent.ResponseCreated("r2"))
        val second = bridge.fromServer(QwenServerEvent.FunctionCall("call_2", QWEN_HERMES_TOOL, """{"request":"y"}"""))
        assertEquals(LiveEvent.Delegation("call_2"), parseLiveEvent(second.toConversation.single()))
        // Closed once the reply in progress ends, without asking for another.
        val flushed = bridge.fromServer(QwenServerEvent.ResponseDone("r2", "completed")).toServer.map(::json)
        assertEquals("call_1", flushed.single()["item"]!!.jsonObject["call_id"]!!.jsonPrimitive.content)
        // Hermes's late words for the old one are a note, not its output.
        val late = bridge.fromConversation(LiveCommands.commentary("s1", "call_1", "Done.")).map(::json)
        assertEquals("message", late.first()["item"]!!.jsonObject["type"]!!.jsonPrimitive.content)
    }
}
