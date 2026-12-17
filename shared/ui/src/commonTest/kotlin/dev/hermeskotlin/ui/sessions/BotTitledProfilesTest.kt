package dev.hermeskotlin.ui.sessions

import dev.hermeskotlin.core.bots.Bot
import dev.hermeskotlin.core.profiles.Profile
import dev.hermeskotlin.core.profiles.ProfileRoster
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class BotTitledProfilesTest {
    private fun bot(name: String, title: String?) = Bot(
        name = name,
        uiMeta = buildJsonObject { put("hermes-bots", buildJsonObject { title?.let { put("title", JsonPrimitive(it)) } }) },
    )

    private val roster = ProfileRoster(listOf(Profile("default"), Profile("bot-7f3a"), Profile("work", displayName = "Work")), launch = "default")

    @Test
    fun aBotsTitleNamesItsProfile() {
        val titled = roster.withBotTitles(listOf(bot("bot-7f3a", "\u5c0f\u52a9\u624b"), bot("work", "  ")))
        assertEquals(listOf("default", "\u5c0f\u52a9\u624b", "Work"), titled.profiles.map { it.label })
        // Ids are kept: switching still names the profile by its id.
        assertEquals(listOf("default", "bot-7f3a", "work"), titled.profiles.map { it.name })
    }

    @Test
    fun withoutTitlesTheRosterIsUnchanged() {
        assertSame(roster, roster.withBotTitles(listOf(bot("bot-7f3a", null))))
    }
}
