package dev.hermeskotlin.core.automation

import dev.hermeskotlin.core.auth.AuthApi
import dev.hermeskotlin.core.auth.NativeSession
import dev.hermeskotlin.core.auth.NativeTokens
import dev.hermeskotlin.core.auth.PersistentCookiesStorage
import dev.hermeskotlin.core.chat.ChatHost
import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.gateway.SavedGateway
import dev.hermeskotlin.core.profiles.ProfileStore
import dev.hermeskotlin.core.rpc.FakeGateway
import dev.hermeskotlin.core.rpc.event
import dev.hermeskotlin.core.rpc.json
import dev.hermeskotlin.core.rpc.param
import dev.hermeskotlin.core.sessions.SessionsApi
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AutomationPromptRunnerTest {
    private class Setup(val runner: AutomationPromptRunner, val gateway: FakeGateway, val host: ChatHost)

    /** A signed-in gateway whose new chat is `stored-1`; [reply] says what Hermes answers to a prompt (null: nothing). */
    private suspend fun TestScope.setup(signedIn: Boolean = true, reply: ((FakeGateway.Call) -> Unit)? = null): Setup {
        val store = InMemoryKeyValueStore()
        val gateway = FakeGateway(backgroundScope).apply {
            ready = { FakeGateway.QUIET_READY }
            http = { request ->
                if (request.url.encodedPath == "/api/sessions/stored-1/messages") {
                    json("""{"session_id":"stored-1","messages":[{"id":1,"role":"user","content":"What's on today?"},{"id":2,"role":"assistant","content":"Two meetings."}]}""")
                } else json("{}")
            }
            answer = { call ->
                when (call.method) {
                    "session.create" -> """{"session_id":"rt1","stored_session_id":"stored-1","message_count":0,"messages":[],"info":{}}"""
                    "prompt.submit" -> {
                        reply?.invoke(call)
                        """{"status":"streaming"}"""
                    }
                    else -> "{}"
                }
            }
        }
        gateway.start()
        val tokens = NativeTokens(store).apply { if (signedIn) set(FakeGateway.URL, NativeSession("test-access", "test-refresh")) }
        val auth = AuthApi(gateway.client, PersistentCookiesStorage(store), tokens)
        val gateways = GatewayRepository(store).apply { save(SavedGateway(FakeGateway.URL.value)) }
        val sessions = SessionsApi(gateway.client)
        val host = ChatHost(gateway.connection, sessions, backgroundScope)
        val runner = AutomationPromptRunner(gateways, auth, ProfileStore(store), gateway.connection, sessions, host, backgroundScope)
        return Setup(runner, gateway, host)
    }

    private fun TestScope.answers(text: String): (FakeGateway.Call) -> Unit = { call ->
        backgroundScope.launch {
            delay(100)
            call.socket.push(event("message.start", "rt1"))
            call.socket.push(event("message.complete", "rt1", """{"text":"$text","status":"complete"}"""))
        }
    }

    @Test
    fun aPromptGetsItsReplyAndTheChatItRanIn() = runTest {
        val s = setup(reply = answers("Two meetings."))
        val result = s.runner.run(AutomationPrompt("What's on today?"))
        assertEquals(AutomationExit.Ok, result.exit, result.text)
        assertEquals("Two meetings.", result.text)
        assertEquals("stored-1", result.chatId)
        assertEquals(FakeGateway.URL, result.gateway)
        assertEquals("What's on today?", s.gateway.sent("prompt.submit").single().param("text"))
        // Its reply doesn't also ring on the phone while the automation has it.
        assertTrue("stored-1" in s.host.sideChats.value)
    }

    @Test
    fun withNobodySignedInNothingIsSent() = runTest {
        val s = setup(signedIn = false)
        val result = s.runner.run(AutomationPrompt("Hello"))
        assertEquals(AutomationExit.Failed, result.exit)
        assertEquals(AutomationWords.English.signedOut, result.text)
        assertTrue(s.gateway.sent("prompt.submit").isEmpty())
    }

    @Test
    fun anEmptyPromptIsNotSent() = runTest {
        val s = setup()
        val result = s.runner.run(AutomationPrompt("   "))
        assertEquals(AutomationExit.Failed, result.exit)
        assertTrue(s.gateway.sent("prompt.submit").isEmpty())
    }

    @Test
    fun noReplyInTimeIsATimeoutWithTheChatToFindItIn() = runTest {
        val s = setup(reply = { call -> backgroundScope.launch { call.socket.push(event("message.start", "rt1")) } })
        val result = s.runner.run(AutomationPrompt("Write a long report", timeoutMs = 5_000))
        assertEquals(AutomationExit.TimedOut, result.exit, result.text)
        assertEquals("stored-1", result.chatId)
    }

    @Test
    fun aRefusedPromptFails() = runTest {
        val s = setup()
        val answer = s.gateway.answer
        s.gateway.answer = { call -> if (call.method == "prompt.submit") "error:4001:invalid_params" else answer(call) }
        val result = s.runner.run(AutomationPrompt("Hello"))
        assertEquals(AutomationExit.Failed, result.exit)
    }
}
