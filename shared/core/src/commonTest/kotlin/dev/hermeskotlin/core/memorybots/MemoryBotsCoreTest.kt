package dev.hermeskotlin.core.memorybots

import dev.hermeskotlin.core.network.ApiResult
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MemoryBotsCoreTest {

    /** A minimal ustar archive of [files] (path to text); folders come from the paths. */
    private fun tar(files: List<Pair<String, String>>): ByteArray {
        val out = mutableListOf<Byte>()
        fun header(name: String, size: Int, type: Char) {
            val h = ByteArray(512)
            name.encodeToByteArray().copyInto(h, 0)
            size.toString(8).padStart(11, '0').encodeToByteArray().copyInto(h, 124)
            h[156] = type.code.toByte()
            "ustar".encodeToByteArray().copyInto(h, 257)
            out += h.toList()
        }
        for ((path, text) in files) {
            val data = text.encodeToByteArray()
            header(path, data.size, '0')
            out += data.toList()
            repeat((512 - data.size % 512) % 512) { out += 0 }
        }
        repeat(1024) { out += 0 }
        return out.toByteArray()
    }

    private val archive = memoryBotsGzip(
        tar(
            listOf(
                "helper/SOUL.md" to "You are a careful helper.",
                "helper/config.yaml" to "model: x",
                "helper/.env" to "OPENAI_API_KEY=sk-test",
                "helper/auth.json" to "{}",
                "helper/skills/notes/take-notes/SKILL.md" to "---\nname: take-notes\n---",
                "helper/skills/auth/login-helper/SKILL.md" to "---\nname: login-helper\n---",
                "helper/memories/MEMORY.md" to "likes tea",
                "helper/kyllene-bot.json" to """{"name":"helper","title":"Helper","color":"#7C3AED","shape":"circle"}""",
            ),
        ),
    )

    @Test
    fun summarisesWhatAnArchiveWouldCreateAndFindsKeyFiles() {
        val summary = assertNotNull(BotArchives.summary(archive))
        assertEquals("helper", summary.root)
        assertTrue(summary.hasSoul)
        assertEquals("You are a careful helper.", summary.soulPreview)
        assertTrue(summary.hasConfig)
        assertEquals(listOf("login-helper", "take-notes"), summary.skills)
        assertEquals(listOf("MEMORY.md"), summary.memoryFiles)
        assertEquals("Helper", summary.look?.title)
        assertEquals(listOf("helper/.env", "helper/auth.json"), summary.secretFiles)
        assertFalse(summary.malformed)
    }

    @Test
    fun takesKeyFilesOutAndKeepsTheRest() {
        val clean = assertNotNull(BotArchives.withoutSecrets(archive))
        val summary = assertNotNull(BotArchives.summary(clean))
        assertTrue(summary.secretFiles.isEmpty())
        assertEquals(6, summary.files)
        assertTrue(summary.hasSoul)
        // An archive without key files comes back as it was.
        assertTrue(BotArchives.withoutSecrets(clean) === clean)
        assertNull(BotArchives.summary(byteArrayOf(1, 2, 3)))
        assertEquals("my-bot-bot-20261217.tar.gz", BotArchives.fileName("my-bot", "20261217"))
    }

    @Test
    fun gaugesEachMemoryFileAgainstItsLimit() {
        val config = Json.parseToJsonElement("""{"memory":{"memory_char_limit":2000,"user_char_limit":"1000"}}""").jsonObject
        val fills = MemoryFill.of(mapOf("memory" to 1900L, "user" to 100L), config)
        val notes = fills.first { it.file == MemoryFile.Notes }
        assertEquals(95, notes.percent)
        assertEquals(100, notes.left)
        assertTrue(notes.nearlyFull)
        val user = fills.first { it.file == MemoryFile.User }
        assertEquals(1000, user.limit)
        assertFalse(user.nearlyFull)
        assertEquals(2200, MemoryFill.of(emptyMap(), null).first { it.file == MemoryFile.Notes }.limit)
    }

    @Test
    fun readsLearningSwitchesWithHermesDefaults() {
        val config = Json.parseToJsonElement("""{"memory":{"write_approval":true,"nudge_interval":0},"display":{"memory_notifications":"off"}}""").jsonObject
        assertTrue(LearningSetting.AskMemory.isOn(config))
        assertTrue(LearningSetting.Remember.isOn(config))
        assertFalse(LearningSetting.InChatUpdates.isOn(config))
        assertEquals(JsonPrimitive("on"), LearningSetting.InChatUpdates.valueFor(true))
        assertEquals(JsonPrimitive(false), LearningSetting.AskSkills.valueFor(false))
        assertEquals(0, ChatReviews.of(config))
        assertEquals(ChatReviews.DEFAULT, ChatReviews.of(null))
    }

    @Test
    fun readsWhatAMemoryToolCallCameTo() {
        fun obj(text: String) = Json.parseToJsonElement(text).jsonObject
        assertEquals(MemoryToolOutcome.Waiting("ab12"), MemoryToolOutcome.of("memory", obj("""{"success":true,"staged":true,"pending_id":"ab12"}""")))
        assertEquals(MemoryToolOutcome.Saved("45% — 990/2,200 chars"), MemoryToolOutcome.of("memory", obj("""{"success":true,"usage":"45% — 990/2,200 chars"}""")))
        assertIs<MemoryToolOutcome.Full>(MemoryToolOutcome.of("memory", obj("""{"success":false,"error":"Memory at 2,100/2,200 chars; adding this entry (300 chars) would exceed the limit by 200 chars.","usage":"2,100/2,200"}""")))
        assertIs<MemoryToolOutcome.Blocked>(MemoryToolOutcome.of("memory", obj("""{"success":false,"error":"This chat is incognito"}""")))
        assertNull(MemoryToolOutcome.of("terminal", obj("""{"success":true}""")))
    }

    @Test
    fun listsBuiltInAndConfiguredPersonalities() {
        val config = Json.parseToJsonElement(
            """{"display":{"personality":"Pirate"},"personalities":{"Butler":"You are a butler."},"agent":{"personalities":{"pirate":{"description":"House pirate"},"none":"x"}}}""",
        ).jsonObject
        val list = ChatPersonalities.of(config)
        assertEquals("butler", list.first { it.custom && it.name == "butler" }.name)
        assertEquals("House pirate", list.first { it.name == "pirate" }.description)
        assertTrue(list.first { it.name == "pirate" }.custom)
        assertTrue(list.none { it.name == "none" })
        assertEquals(1, list.count { it.name == "pirate" })
        assertEquals("pirate", ChatPersonalities.current(config))
        assertEquals("personality" to "none", ChatPersonalities.command(""))
        assertEquals("", ChatPersonalities.current(JsonObject(emptyMap())))
    }

    @Test
    fun appliesToEachBotInTurnAndCarriesOnPastAFailure() = runTest {
        val seen = mutableListOf<String>()
        val outcomes = applyToBots(listOf("a", "b", "c", "a"), write = { profile ->
            if (profile == "b") ApiResult.Failed(500, "disk full") else ApiResult.Success(Unit)
        }, onEach = { seen += it.profile })
        assertEquals(listOf("a", "b", "c"), seen)
        assertEquals(listOf(true, false, true), outcomes.map { it.ok })
        assertEquals("disk full", outcomes[1].error)
    }

    @Test
    fun matchesPinsAndProvenanceToMemoryEntries() {
        val status = MemoryGuardStatus(
            pins = listOf(MemoryPin(id = "p1", text = "Allergic to peanuts")),
            provenance = listOf(
                MemoryProvenance(text = "Works at the lab", sessionId = "s1", at = 10.0),
                MemoryProvenance(text = "Works at the lab", sessionId = "s2", sessionTitle = "Job talk", at = 20.0),
            ),
            incognito = listOf(IncognitoMark(sessionId = "s9")),
        )
        assertEquals("p1", status.pinFor("Allergic to peanuts <!-- observed: 2026 -->")?.id)
        assertNull(status.pinFor("Likes peanuts"))
        assertEquals("s2", status.provenanceFor("Works at the lab, mornings only")?.sessionId)
        assertTrue(status.isIncognito("s9"))
        assertFalse(status.isIncognito(null))
    }
}
