package dev.hermeskotlin.ui.assistant

import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.CallTarget
import kotlin.test.Test
import kotlin.test.assertEquals

class AssistantRouteTest {
    private val gateway = "https://hermes.example"

    @Test
    fun nothingPickedAnswersInANewChatAsTheProfileKylleneIsOn() {
        assertEquals(AssistantRoute("work", null), assistantRoute(AppSettings(), gateway, "work"))
        assertEquals(AssistantRoute(null, null), assistantRoute(null, gateway, null))
        // A new chat picked is the same.
        val newChat = AppSettings(assistantTargets = mapOf(gateway to CallTarget()))
        assertEquals(AssistantRoute("work", null), assistantRoute(newChat, gateway, "work"))
    }

    @Test
    fun aPickedChatOpensEveryTimeWhateverProfileKylleneIsOn() {
        val settings = AppSettings(assistantTargets = mapOf(gateway to CallTarget(sessionId = "s1", label = "Errands")))
        assertEquals(AssistantRoute(null, "s1"), assistantRoute(settings, gateway, "work"))
    }

    @Test
    fun aBotAnswersInANewChatAsItsProfile() {
        val settings = AppSettings(assistantTargets = mapOf(gateway to CallTarget(profile = "assistant", label = "Assistant")))
        assertEquals(AssistantRoute("assistant", null), assistantRoute(settings, gateway, "work"))
    }

    @Test
    fun anotherGatewaysPickOrABrokenOneIsLeftAlone() {
        val other = AppSettings(assistantTargets = mapOf("https://other.example" to CallTarget(sessionId = "s1")))
        assertEquals(AssistantRoute("work", null), assistantRoute(other, gateway, "work"))
        val broken = AppSettings(assistantTargets = mapOf(gateway to CallTarget(profile = "a", sessionId = "s1")))
        assertEquals(AssistantRoute("work", null), assistantRoute(broken, gateway, "work"))
    }
}
