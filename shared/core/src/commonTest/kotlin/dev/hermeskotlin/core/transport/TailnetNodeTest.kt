package dev.hermeskotlin.core.transport

import dev.hermeskotlin.core.connection.NetworkChanges
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The tailnet node's reports as the app reads them, and its controller following the switch. */
@OptIn(ExperimentalCoroutinesApi::class)
class TailnetNodeTest {

    @Test
    fun readsTheNodesState() {
        val s = tailnetParseSnapshot(
            """{"state":"Running","name":"luna-phone.tail0000.ts.net","ip":"100.101.102.103","tailnet":"fixture.example",
               "peers":[{"name":"hermes-box","dns":"hermes-box.tail0000.ts.net","ip":"100.100.1.2","online":true,"direct":"192.0.2.10:41641"}]}""",
        )
        assertEquals(TailnetPhase.Running, s.phase)
        assertEquals("hermes-box", s.peerFor("HERMES-BOX.tail0000.ts.net.")?.name)
        assertEquals("hermes-box", s.peerFor("100.100.1.2")?.name)
        assertEquals("hermes-box", s.peerFor("hermes-box")?.name)
        assertNull(s.peerFor("other"))
        assertEquals(TailnetPhase.NeedsLogin, tailnetParseSnapshot("""{"state":"NeedsLogin","authUrl":"https://login.fixture.example/a/1"}""").phase)
        assertEquals("https://login.fixture.example/a/1", tailnetParseSnapshot("""{"state":"NeedsLogin","authUrl":"https://login.fixture.example/a/1"}""").authUrl)
        // A sign-in link must be https: anything else isn't offered to open.
        assertNull(tailnetParseSnapshot("""{"state":"NeedsLogin","authUrl":"javascript:alert(1)"}""").authUrl)
        assertEquals(TailnetPhase.NeedsApproval, tailnetParseSnapshot("""{"state":"NeedsMachineAuth"}""").phase)
        assertEquals(TailnetPhase.Error, tailnetParseSnapshot("not json").phase)
        val ping = tailnetParsePing("""{"ok":true,"ms":12.5,"path":"192.0.2.10:41641"}""")
        assertTrue(ping.ok)
        assertEquals(12.5, ping.millis)
    }

    @Test
    fun namesTheNodeAsATailnetAccepts() {
        assertEquals("my-phone", tailnetHostname("My Phone!", "SM-F777"))
        assertEquals("luna-sm-f777", tailnetHostname("  ", "SM-F777"))
        assertEquals("luna", tailnetHostname("", "!!!"))
        assertTrue(tailnetHostname("x".repeat(80), "m").length <= 40)
    }

    private class FakeNode : TailnetNode {
        val calls = mutableListOf<String>()
        override val available = true
        override val status: StateFlow<TailnetStatus> = MutableStateFlow(TailnetStatus(TailnetPhase.Off))
        override suspend fun start(name: String) { calls += "start $name" }
        override suspend fun stop() { calls += "stop" }
        override suspend fun signIn() = Unit
        override suspend fun signOut() = Unit
        override suspend fun ping(host: String) = TailnetPing(false)
        override suspend fun forget() = Unit
        override suspend fun refresh() = Unit
        override suspend fun networkChanged() { calls += "network" }
        override suspend fun unstick() = Unit
    }

    @Test
    fun theNodeRunsOnlyWhileItsSwitchIsOn() = runTest {
        val node = FakeNode()
        val settings = SettingsStore(InMemoryKeyValueStore(), backgroundScope)
        val changes = MutableSharedFlow<Unit>()
        var dropped = 0
        TailnetController(node, settings, NetworkChanges { changes }, backgroundScope, "SM-F777", onNetworkChange = { dropped++ }).start()
        runCurrent()
        // Off by default: never started.
        assertTrue(node.calls.none { it.startsWith("start") }, node.calls.toString())
        changes.emit(Unit)
        runCurrent()
        assertEquals(1, dropped, "tunnels made on the old network are dropped")
        assertTrue("network" !in node.calls, "a node that's off isn't told")

        settings.update { it.copy(transports4 = it.transports4.copy(tailnetNode = true, tailnetName = "Luna Phone")) }
        runCurrent()
        assertEquals("start luna-phone", node.calls.last())
        changes.emit(Unit)
        runCurrent()
        assertEquals("network", node.calls.last())

        settings.update { it.copy(transports4 = it.transports4.copy(tailnetNode = false)) }
        runCurrent()
        assertEquals("stop", node.calls.last())
    }
}
