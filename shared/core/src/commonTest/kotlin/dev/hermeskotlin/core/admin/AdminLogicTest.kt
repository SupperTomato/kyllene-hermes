package dev.hermeskotlin.core.admin

import dev.hermeskotlin.core.diagnostics.DiagnosticsLog
import dev.hermeskotlin.core.vault.VaultApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the gateway-admin pages work out on their own: console frames, redaction, history, the RPC answers. */
class AdminLogicTest {

    @Test
    fun theConsoleFoldsFramesIntoItsState() {
        var state = ConsoleState(phase = ConsoleState.Phase.Connecting)
        state = ConsoleFrames.reduce(state, """{"type":"ready","prompt":"hermes> "}""")
        assertEquals(ConsoleState.Phase.Open, state.phase)

        state = ConsoleFrames.sent(state, "status")
        assertTrue(state.running)
        state = ConsoleFrames.reduce(state, """{"type":"output","data":"Gateway: running\r\nModel: x\r\n"}""")
        state = ConsoleFrames.reduce(state, """{"type":"complete","status":"ok"}""")

        assertFalse(state.running)
        assertEquals(listOf("hermes> status", "Gateway: running", "Model: x"), state.lines.map { it.text })
        assertEquals(ConsoleLine.Kind.Input, state.lines.first().kind)
    }

    @Test
    fun aChangingCommandWaitsForConfirmation() {
        var state = ConsoleFrames.sent(ConsoleState(phase = ConsoleState.Phase.Open), "gateway restart")
        state = ConsoleFrames.reduce(state, """{"type":"confirm_required","command":"gateway restart","message":"This restarts the gateway."}""")
        state = ConsoleFrames.reduce(state, """{"type":"complete","status":"confirm_required"}""")

        assertEquals("gateway restart", state.confirm?.command)
        assertFalse(state.running)

        state = ConsoleFrames.reduce(state, """{"type":"complete","status":"cancelled"}""")
        assertNull(state.confirm)
        assertEquals(ConsoleFrames.CANCELLED, state.lines.last().text)
    }

    @Test
    fun consoleFramesSentAreJson() {
        assertEquals("command", Json.parseToJsonElement(ConsoleFrames.command("logs")).jsonObject["type"].toString().trim('"'))
        assertEquals("gateway restart", Json.parseToJsonElement(ConsoleFrames.confirm("gateway restart")).jsonObject["command"].toString().trim('"'))
    }

    @Test
    fun anUnreadableFrameChangesNothing() {
        val state = ConsoleState(phase = ConsoleState.Phase.Open)
        assertEquals(state, ConsoleFrames.reduce(state, "not json"))
    }

    @Test
    fun consoleCloseCodesSayWhy() {
        assertEquals("The gateway has its console turned off.", GatewayConsole.closeReason(4404, null))
        assertTrue(GatewayConsole.closeReason(4999, null).contains("4999"))
    }

    @Test
    fun diagnosticsTakeOutSecretsAddressesAndAccounts() {
        val raw = "Bearer abc.def-ghi token=s3cr3t sk-or-v1-0123456789abcdef user@example.com " +
            "https://my-box.tail1234.ts.net:9119/api ws://10.0.0.5:9119/api/ws 192.168.1.20:8080 hermes-gateway-ticket.ZZZZZ"
        val out = DiagnosticsLog.redact(raw)

        for (leak in listOf("abc.def", "s3cr3t", "0123456789abcdef", "user@example.com", "my-box", "10.0.0.5", "192.168.1.20", "ZZZZZ")) {
            assertFalse(leak in out, "leaked $leak in $out")
        }
        assertTrue("https://[HOST]" in out)
    }

    @Test
    fun theDiagnosticsLogKeepsTheNewestAndExportsRedacted() {
        var now = 0L
        val log = DiagnosticsLog(clock = { now++ }, maxEntries = 2)
        log.record("a", "first")
        log.record("b", "second api_key=abcdef123")
        log.record("c", "third")

        assertEquals(listOf("b", "c"), log.events.value.map { it.category })
        val text = log.exportText("Kyllene test")
        assertFalse("abcdef123" in text)
        assertTrue(text.lines().first() == "Kyllene test")
    }

    @Test
    fun theTimeOfDayIsUtc() {
        assertEquals("01:02:03.004Z", DiagnosticsLog.formatTime(3_723_004L))
    }

    @Test
    fun promptHistoryLeavesOutWhatLooksLikeACredential() {
        assertTrue(PromptHistoryApi.looksLikeSecret("use sk-abcdefghijklmnopqrstu please"))
        assertTrue(PromptHistoryApi.looksLikeSecret("password: hunter2hunter2"))
        assertFalse(PromptHistoryApi.looksLikeSecret("summarise my inbox"))
    }

    @Test
    fun promptHistorySuggestsStartsFirst() {
        val history = listOf("check the logs", "deploy the site", "logs of the gateway", "check")

        assertEquals(listOf("logs of the gateway", "check the logs"), PromptHistoryApi.suggestions(history, "logs"))
        assertEquals(emptyList(), PromptHistoryApi.suggestions(history, "l"))
        // A whole entry already typed isn't suggested back.
        assertEquals(listOf("check the logs"), PromptHistoryApi.suggestions(history, "check"))
    }

    @Test
    fun subagentTailReadsItsText() {
        val tail = parseSubagentTail(Json.parseToJsonElement("""{"available":true,"text":"step 3","truncated":false}"""))
        assertTrue(tail.available)
        assertEquals("step 3", tail.text)
        assertFalse(parseSubagentTail(null).available)
    }

    @Test
    fun foreignSessionsSkipRowsWithoutAnId() {
        val found = ForeignSessionsApi.parseForeign(
            Json.parseToJsonElement(
                """{"sessions":[{"id":"c1","label":"Claude Code","title":"","turn_count":4,"excerpt":"hi"},{"title":"no id"}],"next_offset":25}""",
            ).jsonObject,
        )
        assertEquals(1, found.sessions.size)
        assertEquals("Claude Code", found.sessions.single().title)
        assertEquals(25, found.nextOffset)
    }

    @Test
    fun vaultSourcesPutTheLocalVaultApart() {
        val sources = VaultApi.parseSources(
            Json.parseToJsonElement(
                """{"sources":[{"name":"local","display_name":"Hermes vault","enabled":true,"needs_unlock":false,"unlocked":true,"installed":true},
                   {"name":"bitwarden","display_name":"Bitwarden","enabled":true,"needs_unlock":true,"unlocked":false,"installed":true},
                   {"display_name":"nameless"}]}""",
            ),
        )
        assertEquals(listOf("local", "bitwarden"), sources.map { it.name })
        assertTrue(sources[0].local)
        assertTrue(sources[1].needsUnlock && !sources[1].unlocked)
    }
}
