package dev.hermeskotlin.core.settings

import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.projects.Project
import dev.hermeskotlin.core.push.NtfyClient
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConnectNotifyPrefsTest {

    @Test
    fun onlyAnHttpsOriginIsAPushServer() {
        assertEquals("https://ntfy.example.com", normalizedPushServer(" https://ntfy.example.com/ "))
        assertEquals("https://ntfy.example.com:8443", normalizedPushServer("https://ntfy.example.com:8443"))
        assertNull(normalizedPushServer("http://ntfy.example.com"))
        assertNull(normalizedPushServer("https://ntfy.example.com/topic"))
        assertNull(normalizedPushServer(""))
        assertEquals(NtfyClient.DEFAULT_SERVER, AppSettings(pushServer = "nonsense").pushServerOrDefault())
        assertEquals("https://push.example.org", AppSettings(pushServer = "https://push.example.org").pushServerOrDefault())
    }

    @Test
    fun aMutedChatIsMutedOnItsGatewayOnly() {
        val muted = AppSettings().withChatMuted("https://a.example", "work", "chat-1", true)
        assertTrue(muted.isChatMuted("https://a.example", "work", "chat-1"))
        // The stored id is the chat's: a bot's chat muted from the list is muted under the bot's profile too.
        assertTrue(muted.isChatMuted("https://a.example", "bot", "chat-1"))
        assertFalse(muted.isChatMuted("https://b.example", "work", "chat-1"))
        assertFalse(muted.isChatMuted("https://a.example", "work", "chat-2"))
        assertFalse(muted.withChatMuted("https://a.example", null, "chat-1", false).isChatMuted("https://a.example", null, "chat-1"))
    }

    @Test
    fun aMutedProjectMutesTheChatsItHolds() = runTest {
        val kv = InMemoryKeyValueStore()
        val settings = SettingsStore(kv, backgroundScope)
        settings.settings.first { it != null }
        val gateways = GatewayRepository(kv)
        gateways.save(SavedGateway(url = "https://a.example"))
        gateways.select("https://a.example")
        var asked = 0
        val mutes = NotificationMutes(settings, gateways, projects = { _ ->
            asked++
            listOf(Project("p1", "Site", "/srv/site", 2, sessionIds = setOf("chat-1", "chat-2")), Project("p2", "Other", null, 1, sessionIds = setOf("chat-3")))
        }, clock = { testScheduler.currentTime })

        assertFalse(mutes.muted("chat-1", null))
        assertEquals(0, asked, "no muted project: the gateway isn't asked")

        settings.update { it.withProjectMuted("https://a.example", null, "p1", true) }
        settings.settings.first { it?.mutedProjects?.isNotEmpty() == true }
        assertTrue(mutes.muted("chat-1", null))
        assertTrue(mutes.muted("chat-2", null))
        assertFalse(mutes.muted("chat-3", null))
        assertEquals(1, asked, "the project list is kept a while")

        settings.update { it.withChatMuted("https://a.example", null, "chat-3", true) }
        settings.settings.first { it?.mutedChats?.isNotEmpty() == true }
        assertTrue(mutes.muted("chat-3", null))
    }
}
