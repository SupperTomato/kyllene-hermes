package dev.hermeskotlin.core.composer3

import dev.hermeskotlin.core.chat.ChatMessage
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.network.HermesJson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Composer3LogicTest {

    // --- Modes ---

    @Test
    fun agentLeavesTheMessageAsTyped() {
        assertEquals(Composer3Outgoing("fix the build"), composer3Outgoing("fix the build", Composer3Mode.Agent, withAttachments = false))
    }

    @Test
    fun askWrapsThePromptAndShowsWhatWasTyped() {
        val out = composer3Outgoing("  why is the disk full? ", Composer3Mode.Ask, withAttachments = false)
        assertEquals("$COMPOSER3_ASK_INSTRUCTION\n\nwhy is the disk full?", out.text)
        assertEquals("why is the disk full?", out.display)
        assertFalse(out.command)
    }

    @Test
    fun planGoesAsSlashPlanOrInWordsWithFiles() {
        assertEquals(Composer3Outgoing("/plan move the blog to Hugo", command = true), composer3Outgoing("move the blog to Hugo", Composer3Mode.Plan, false))
        val withFiles = composer3Outgoing("plan this", Composer3Mode.Plan, withAttachments = true)
        assertTrue(withFiles.text.startsWith(COMPOSER3_PLAN_INSTRUCTION))
        assertEquals("plan this", withFiles.display)
    }

    @Test
    fun aCommandGoesAsTypedInAnyMode() {
        assertEquals(Composer3Outgoing("/model"), composer3Outgoing("/model", Composer3Mode.Ask, false))
        assertEquals(Composer3Outgoing("/model"), composer3Outgoing("/model", Composer3Mode.Plan, false))
    }

    @Test
    fun modesAreKeptPerChatAndAgentIsNotStored() {
        val key = composer3ChatKey("https://gw", "work", "s1")
        var s = Composer3Settings().withMode(key, Composer3Mode.Ask)
        assertEquals(Composer3Mode.Ask, s.modeFor(key))
        assertEquals(Composer3Mode.Agent, s.modeFor(composer3ChatKey("https://gw", "work", "s2")))
        s = s.withMode(key, Composer3Mode.Agent)
        assertTrue(s.modes.isEmpty())
        val newKey = composer3ChatKey("https://gw", null, null)
        s = s.withMode(newKey, Composer3Mode.Plan).withModeMoved(newKey, key)
        assertEquals(mapOf(key to Composer3Mode.Plan), s.modes)
    }

    @Test
    fun onlyTheLatestTwoHundredChatsKeepTheirSettings() {
        var s = Composer3Settings()
        repeat(COMPOSER3_MAX_CHATS + 5) { s = s.withMode("k$it", Composer3Mode.Ask) }
        assertEquals(COMPOSER3_MAX_CHATS, s.modes.size)
        assertFalse("k0" in s.modes)
        assertTrue("k${COMPOSER3_MAX_CHATS + 4}" in s.modes)
    }

    // --- Saved prompts ---

    @Test
    fun aTriggerPhraseMatchesWhateverTheCaseAndPunctuation() {
        val s = Composer3Settings(savedPrompts = listOf(Composer3SavedPrompt("a", "Brief", "Give me my morning briefing.", trigger = "Morning briefing")))
        assertEquals("a", s.triggered("morning briefing!")?.id)
        assertEquals("a", s.triggered("  Morning,   Briefing ")?.id)
        assertNull(s.triggered("morning briefing please"))
        assertNull(s.copy(spokenTriggers = false).triggered("morning briefing"))
        assertNull(Composer3Settings().triggered(""))
    }

    @Test
    fun promptsAreAddedEditedMovedAndRestored() {
        var s = Composer3Settings(savedPrompts = emptyList())
        s = s.withPrompt(Composer3SavedPrompt("x", "  One  ", "first"))
        s = s.withPrompt(Composer3SavedPrompt("y", "Two", "second"))
        assertEquals(listOf("One", "Two"), s.savedPrompts.map { it.label })
        s = s.withPrompt(Composer3SavedPrompt("x", "Uno", "first, changed"))
        assertEquals(listOf("Uno", "Two"), s.savedPrompts.map { it.label })
        s = s.withPromptMoved("y", -1)
        assertEquals(listOf("y", "x"), s.savedPrompts.map { it.id })
        assertEquals(s, s.withPromptMoved("y", -1))
        s = s.withoutPrompt("y").withBuiltInsRestored()
        assertEquals(listOf("x") + COMPOSER3_BUILT_IN_PROMPTS.map { it.id }, s.savedPrompts.map { it.id })
        assertEquals(s, s.withBuiltInsRestored())
        assertEquals(listOf("x"), s.savedPrompts.matching("first changed").map { it.id })
        assertEquals(COMPOSER3_MAX_PROMPT_CHARS, s.withPrompt(Composer3SavedPrompt("z", "Long", "a".repeat(9_000))).savedPrompts.last().text.length)
    }

    // --- Slash ranking ---

    @Test
    fun theBareListGetsAMostUsedSectionAndSearchesSortByUse() {
        val rows = listOf("a" to "Session", "b" to "Session", "c" to "Tools", "d" to "Tools")
        val uses = mapOf("c" to 3, "b" to 1)
        val bare = composer3RankByUse(rows, bare = true, uses = { uses[it.first] ?: 0 }, regroup = { it.first to "MOST" })
        assertEquals(listOf("c" to "MOST", "b" to "MOST", "a" to "Session", "d" to "Tools"), bare)
        val searched = composer3RankByUse(rows, bare = false, uses = { uses[it.first] ?: 0 }, regroup = { it })
        assertEquals(listOf("c", "b", "a", "d"), searched.map { it.first })
        assertEquals(rows, composer3RankByUse(rows, bare = true, uses = { 0 }, regroup = { it.first to "MOST" }))
    }

    @Test
    fun commandUsesAreCountedPerProfile() {
        val s = Composer3Settings().withSlashUse("work", "/Model").withSlashUse("work", "model").withSlashUse(null, "model")
        assertEquals(2, s.slashUseCount("work", "/model"))
        assertEquals(1, s.slashUseCount(null, "model"))
        assertEquals(0, s.slashUseCount("home", "model"))
    }

    // --- Watchers ---

    @Test
    fun aRepeatedQuestionIsSeenAsARepeat() {
        val earlier = listOf("How much free space is left on the NAS?", "thanks")
        assertTrue(composer3RepeatsAsk("how much free space is left on the nas", earlier))
        assertFalse(composer3RepeatsAsk("how much does a NAS cost", earlier))
        assertFalse(composer3RepeatsAsk("thanks", earlier))
        assertFalse(composer3RepeatsAsk("/usage", listOf("/usage")))
    }

    @Test
    fun aWatchersRunIsReadForItsValueAndChange() {
        val reply = "**VALUE:** 412 GB free\nCHANGE: down 3 GB since the last check"
        assertEquals("412 GB free", composer3WatcherValue(reply))
        assertEquals("down 3 GB since the last check", composer3WatcherChange(reply))
        assertEquals("All quiet", composer3WatcherValue("All quiet\nnothing else"))
        assertNull(composer3WatcherValue("  \n "))
        assertEquals(true, composer3Changed(listOf(Composer3Reading(2.0, "412 GB", "down 3 GB"))))
        assertEquals(false, composer3Changed(listOf(Composer3Reading(2.0, "412 GB", "No change."))))
        assertEquals(true, composer3Changed(listOf(Composer3Reading(2.0, "412 GB"), Composer3Reading(1.0, "415 GB"))))
        assertEquals(false, composer3Changed(listOf(Composer3Reading(2.0, "412 GB"), Composer3Reading(1.0, "412 gb"))))
        assertNull(composer3Changed(listOf(Composer3Reading(2.0, "412 GB"))))
        assertEquals("Watch: free space on the NAS", composer3WatcherName("free space on the NAS\nmore"))
        assertTrue(composer3WatcherPrompt("free space").contains("VALUE:"))
    }

    // --- Outline ---

    @Test
    fun theOutlineHasPromptsAndHeadingsOutsideCode() {
        val reply = "Intro\n## Steps\ntext\n```\n# not a heading\n```\n### Check *it*\n####### too deep"
        val messages = listOf(
            ChatMessage.User("u1", "> quoted\nplan the move"),
            ChatMessage.Assistant("a1", reply),
            ChatMessage.User("u2", "hidden one", hidden = true),
        )
        val outline = composer3Outline(messages)
        assertEquals(listOf(0 to "quoted", 2 to "Steps", 3 to "Check it"), outline.map { it.level to it.title })
        assertEquals(listOf(0, 1, 1), outline.map { it.index })
        assertEquals(reply.indexOf("## Steps"), outline[1].offset)
        assertEquals(listOf("Steps"), outline.filtered("STE").map { it.title })
        assertTrue(composer3HasOutline(messages))
        assertFalse(composer3HasOutline(listOf(ChatMessage.User("u", "hi"), ChatMessage.Assistant("a", "hello"))))
    }

    // --- Forward ---

    @Test
    fun aForwardIsAQuotedDraftThatExpandsNoFiles() {
        val text = composer3ForwardText("From “Research”:", "Line one\n\nsee @file:notes.md")
        assertEquals("> From “Research”:\n>\n> Line one\n>\n> see @\u2060file:notes.md\n\n", text)
        assertEquals("draft\n\n$text", composer3JoinDraft("draft  ", text))
        assertEquals(text, composer3JoinDraft("", text))
    }

    // --- Emoji ---

    @Test
    fun emojiAreFoundByWordAndEachIsListedOncePerGroup() {
        assertTrue(composer3EmojiSearch("thumbs").any { it.emoji == "👍" })
        assertTrue(composer3EmojiSearch("party").any { it.emoji == "🎉" })
        assertTrue(composer3EmojiSearch("zzzz-nothing").isEmpty())
        assertEquals(COMPOSER3_EMOJI.size, composer3EmojiSearch(" ").size)
        assertEquals(COMPOSER3_EMOJI.size, COMPOSER3_EMOJI.map { it.emoji to it.group }.toSet().size)
        assertTrue(COMPOSER3_EMOJI.all { it.emoji.isNotBlank() && it.words.isNotBlank() })
    }

    // --- Settings ---

    @Test
    fun storedSettingsWithoutComposer3StillLoad() {
        val old = HermesJson.decodeFromString(AppSettings.serializer(), """{"showReasoning":false}""")
        assertEquals(Composer3Settings(), old.composer3)
        val display = Composer3ChatDisplay(showToolActivity = true)
        val s = Composer3Settings().withDisplay("k", display)
        assertEquals(display, s.displayFor("k"))
        assertTrue(s.withDisplay("k", Composer3ChatDisplay()).displayOverrides.isEmpty())
        val round = HermesJson.decodeFromString(AppSettings.serializer(), HermesJson.encodeToString(AppSettings.serializer(), AppSettings(composer3 = s)))
        assertEquals(s, round.composer3)
    }
}
