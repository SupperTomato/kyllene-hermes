package dev.hermeskotlin.core.voice

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VoiceLiveTest {

    private fun user(text: String, at: Long) = LiveFragment(LiveFragment.Speaker.User, text, at, at + 100)
    private fun voice(text: String, at: Long) = LiveFragment(LiveFragment.Speaker.Assistant, text, at, at + 100)

    @Test
    fun readsTheEventsHeraldActsOn() {
        val transcript = assertIs<LiveEvent.Transcript>(parseLiveEvent("""{"type":"session.input_transcript.delta","delta":"hi ","start_ms":10,"end_ms":250}"""))
        assertEquals(user("hi ", 10).copy(endMs = 250), transcript.fragment)
        assertEquals(LiveFragment.Speaker.Assistant, (parseLiveEvent("""{"type":"session.output_transcript.delta","delta":"yo"}""") as LiveEvent.Transcript).fragment.speaker)
        assertEquals(LiveEvent.Delegation("d1"), parseLiveEvent("""{"type":"session.delegation.created","delegation":{"id":"d1","type":"client","target":"backend"}}"""))
        assertEquals(LiveEvent.Failure("bad"), parseLiveEvent("""{"type":"error","error":{"message":"bad"}}"""))
        assertEquals(LiveEvent.Closed("idle_timeout", 42.5), parseLiveEvent("""{"type":"session.closed","reason":"idle_timeout","usage":{"seconds":42.5}}"""))
        assertEquals(LiveEvent.Started, parseLiveEvent("""{"type":"session.started","session":{"id":"s"}}"""))
    }

    @Test
    fun ignoresNoiseAndUnknownEvents() {
        // A late append after our own close is expected, not a failure to show.
        assertNull(parseLiveEvent("""{"type":"error","error":{"code":"context_injection_incomplete","message":"late"}}"""))
        assertNull(parseLiveEvent("""{"type":"session.something_new"}"""))
        assertNull(parseLiveEvent("not json"))
        assertNull(parseLiveEvent("""{"type":"session.delegation.created"}"""))
    }

    @Test
    fun commandsCarryTheDelegationTheyAnswer() {
        val say = Json.parseToJsonElement(LiveCommands.commentary("say_1", "d1", "Done.")).jsonObject
        assertEquals("session.commentary.append", say["type"]!!.jsonPrimitive.content)
        assertEquals("d1", say["delegation_id"]!!.jsonPrimitive.content)
        assertEquals("Done.", say["content"]!!.jsonPrimitive.content)
        val steer = Json.parseToJsonElement(LiveCommands.instructions("i_1", "Be brief.")).jsonObject
        assertEquals(JsonNull, steer["delegation_id"])
        assertEquals("session.input_audio.mute", Json.parseToJsonElement(LiveCommands.mute("m", true)).jsonObject["type"]!!.jsonPrimitive.content)
    }

    @Test
    fun aLongReplyIsCutAtSentencesWithinTheAppendLimit() {
        assertEquals(listOf("Short one."), commentaryChunks("  Short\n one. "))
        assertEquals(emptyList(), commentaryChunks("   "))
        val chunks = commentaryChunks("First sentence here. Second one is here. Third.", limit = 25)
        assertEquals(listOf("First sentence here.", "Second one is here.", "Third."), chunks)
        // A sentence longer than the limit is split where it must.
        val x = "x".repeat(10)
        assertEquals(listOf(x, x, x, ".", "End."), commentaryChunks("$x$x$x. End.", limit = 10))
    }

    @Test
    fun aStreamingReplyIsCutOnlyWhereNothingIsLeftOpen() {
        assertEquals(0, speakableCut("Still going"))
        assertEquals("It's sunny. ".length, speakableCut("It's sunny. Light"))
        // An open code fence holds the cut before it, even at a "sentence" inside the code.
        val prose = "Run this.\n"
        assertEquals(prose.length, speakableCut("$prose```sh\nrm -f a. b\n"))
        val closed = "$prose```sh\nrm -f a. b\n```\n"
        assertEquals("${closed}Then restart. ".length, speakableCut("${closed}Then restart. It"))
        // Nor inside a link or a table row still coming in.
        assertEquals("See it. ".length, speakableCut("See it. Read [the docs. More](https://exa"))
        assertEquals("Here.\n".length, speakableCut("Here.\n| a. b | c"))
        // A fence opened mid-line holds the cut too.
        assertEquals(0, speakableCut("Run: ```sh\nrm a. b\n"))
        // Spoken in pieces at the cuts, it sounds the same as the whole reply.
        for (reply in listOf("${closed}Then restart. Done.", "Run: ```sh\nrm a. b\nc\n```\nThen restart. Done.")) {
            val cut = speakableCut(reply)
            assertEquals(speakableText(reply), "${speakableText(reply.substring(0, cut))} ${speakableText(reply.substring(cut))}".trim())
        }
    }

    @Test
    fun theOpeningHistoryKeepsTheNewestTurnsThatFit() {
        val turns = listOf(
            LiveFragment.Speaker.User to "old question",
            LiveFragment.Speaker.Assistant to "old answer",
            LiveFragment.Speaker.User to "  ",
            LiveFragment.Speaker.User to "new question",
        )
        val history = liveHistory(turns, maxMessages = 2)
        assertEquals(listOf("assistant", "user"), history.map { it.role })
        assertEquals(listOf("output_text", "input_text"), history.map { it.content.single().type })
        assertEquals("new question", history.last().content.single().text)
        assertEquals(1, liveHistory(turns, maxChars = 15).size)
    }

    @Test
    fun aDelegationAsksWhatWasSaidLastWithTheExchangeAroundIt() {
        val ask = delegationPrompt(
            listOf(user("Book the ", 0), user("table for Friday.", 200), voice("Sure, for Friday?", 400), user("Thursday, not Friday.", 900)),
        )
        assertEquals("Thursday, not Friday.", ask.prompt)
        assertEquals("User: Book the table for Friday.\nVoice assistant: Sure, for Friday?\nUser: Thursday, not Friday.", ask.context)
        // Nothing the person said: the tail of the exchange stands in.
        assertEquals("Voice assistant: Hello", delegationPrompt(listOf(voice("Hello", 0))).prompt)
    }

    @Test
    fun theFramelessDialectIsReadToo() {
        // The shapes of a gpt-live-1.1-codex call's frames (OpenAI Codex's frameless bidi protocol).
        val heard = assertIs<LiveEvent.Transcript>(
            parseLiveEvent("""{"type":"input_transcript.added","start_ms":7400,"end_ms":7600,"item":{"id":"item_1","text":" Hey","type":"input_transcript"}}"""),
        )
        assertEquals(LiveFragment(LiveFragment.Speaker.User, " Hey", 7400, 7600), heard.fragment)
        val said = assertIs<LiveEvent.Transcript>(
            parseLiveEvent("""{"type":"output_transcript.added","start_ms":12200,"end_ms":12400,"item":{"id":"item_2","text":" Sure,","type":"output_transcript"}}"""),
        )
        assertEquals(LiveFragment(LiveFragment.Speaker.Assistant, " Sure,", 12200, 12400), said.fragment)
        assertEquals(
            LiveEvent.Delegation("item_3"),
            parseLiveEvent(
                """{"type":"delegation.created","item":{"id":"item_3","type":"delegation","target":"client","handoff_id":"h1","content":[{"type":"input_text","text":"check the time"}]}}""",
            ),
        )
        // A hand-off that isn't the client's isn't Hermes's to answer.
        assertNull(parseLiveEvent("""{"type":"delegation.created","item":{"id":"item_4","type":"delegation","target":"server"}}"""))
        assertNull(parseLiveEvent("""{"type":"delegation.created"}"""))
        assertNull(parseLiveEvent("""{"type":"turn.done","turn":{"role":"user","transcript":"hi"}}"""))
        // Both dialects open the call the same way.
        assertEquals(LiveEvent.Started, parseLiveEvent("""{"type":"session.started","session":{"id":"rtc_1"}}"""))
    }

    @Test
    fun theLiveApiDialectGoesOutAsItIs() {
        for (event in listOf(LiveCommands.commentary("say_1", "d1", "Done."), LiveCommands.mute("m", true), LiveCommands.close())) {
            assertEquals(listOf(event), encodeLiveEvent(LiveWireProtocol.Live, event))
        }
    }

    @Test
    fun framelessAppendsGoOnTheirChannelAndNeverAsSessionAppends() {
        fun frames(event: String) = encodeLiveEvent(LiveWireProtocol.FramelessBidi, event).map { Json.parseToJsonElement(it).jsonObject }
        fun JsonObject.text(key: String) = this[key]?.jsonPrimitive?.content

        val say = frames(LiveCommands.commentary("say_1", "d1", "It is 11:42 PM.")).single()
        assertEquals("delegation.context.append", say.text("type"))
        assertEquals("d1", say.text("delegation_item_id"))
        assertEquals("speakable", say.text("channel"))
        assertEquals("say_1", say.text("event_id"))
        val content = say["content"]!!.jsonArray.single().jsonObject
        assertEquals("input_text", content.text("type"))
        assertEquals("It is 11:42 PM.", content.text("text"))

        val think = frames(LiveCommands.thinking("think_2", "d1", "Hermes is reading the clock.")).single()
        assertEquals("delegation.context.append", think.text("type"))
        assertEquals("commentary", think.text("channel"))

        val steer = frames(LiveCommands.instructions("steer_3", "Keep replies short.")).single()
        assertEquals("session.context.append", steer.text("type"))
        assertEquals("commentary", steer.text("channel"))
        assertNull(steer["delegation_item_id"])

        val aside = frames(LiveCommands.commentary("say_4", null, "Hello.")).single()
        assertEquals("session.context.append", aside.text("type"))
        assertEquals("speakable", aside.text("channel"))

        assertEquals("input_audio.pause", frames(LiveCommands.mute("m", true)).single().text("type"))
        assertEquals("input_audio.resume", frames(LiveCommands.mute("u", false)).single().text("type"))
        assertEquals("session.close", frames(LiveCommands.close()).single().text("type"))

        // Only what the frameless call accepts goes out (its own error lists these).
        val accepted = setOf("session.context.append", "delegation.context.append", "input_audio.pause", "input_audio.resume", "session.close")
        val sent = listOf(
            LiveCommands.commentary("a", "d", "x"), LiveCommands.thinking("b", "d", "y"), LiveCommands.instructions("c", "z"),
            LiveCommands.mute("d", true), LiveCommands.mute("e", false), LiveCommands.close(),
        ).flatMap(::frames).mapNotNull { it.text("type") }
        assertEquals(emptyList(), sent.filterNot { it in accepted })
    }

    @Test
    fun aLongFramelessAppendSplitsAtTheByteLimitWithoutCuttingACharacter() {
        val answer = "Ünïcödé 🎉 done, 好的. ".repeat(40)
        val frames = encodeLiveEvent(LiveWireProtocol.FramelessBidi, LiveCommands.commentary("say_9", "d1", answer))
            .map { Json.parseToJsonElement(it).jsonObject }
        assertTrue(frames.size > 1)
        val pieces = frames.map { it["content"]!!.jsonArray.single().jsonObject["text"]!!.jsonPrimitive.content }
        assertEquals(answer, pieces.joinToString(""))
        assertTrue(pieces.all { it.encodeToByteArray().size <= FRAMELESS_APPEND_MAX_BYTES })
        assertEquals(listOf("say_9", "say_9_1"), frames.take(2).map { it["event_id"]!!.jsonPrimitive.content })
        assertEquals(listOf("a", "b"), chunkUtf8("ab", limit = 1))
        assertEquals(listOf("🎉", "🎉"), chunkUtf8("🎉🎉", limit = 5))
    }

    @Test
    fun theGatewayNamesTheDialect() {
        assertEquals(LiveWireProtocol.FramelessBidi, LiveWireProtocol.parse("frameless_bidi"))
        assertEquals(LiveWireProtocol.Live, LiveWireProtocol.parse(null))
        assertEquals(LiveWireProtocol.Live, LiveWireProtocol.parse("live"))
    }
}
