package dev.hermeskotlin.core.replycards

import dev.hermeskotlin.core.chat.ToolActivity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CliDelegationTest {
    @Test
    fun claudeAndCodexRunsAreRecognised() {
        assertEquals(CliDelegation.Run(CliDelegation.Cli.ClaudeCode, "fix the tests", null), CliDelegation.classify("cd /w && claude -p \"fix the tests\" --output-format json"))
        assertEquals("add a README", CliDelegation.classify("""{"command":"claude --model opus --print 'add a README'"}""")?.prompt)
        assertEquals("opus", CliDelegation.classify("claude --model opus -p hi")?.model)
        assertEquals(CliDelegation.Cli.Codex, CliDelegation.classify("timeout 600 codex exec --full-auto \"refactor x\"")?.cli)
        assertEquals("refactor x", CliDelegation.classify("codex -m gpt-5 exec \"refactor x\"")?.prompt)
        assertEquals("line one\nline two", CliDelegation.classify("claude -p \"$(cat <<'EOF'\nline one\nline two\nEOF\n)\"")?.prompt)
    }

    @Test
    fun maintenanceAndOtherCommandsAreNot() {
        assertNull(CliDelegation.classify("claude mcp list"))
        assertNull(CliDelegation.classify("claude"))
        assertNull(CliDelegation.classify("codex login"))
        assertNull(CliDelegation.classify("ls -la"))
        assertNull(CliDelegation.classify("echo claude -p is cool".replace("claude -p", "claude")))
    }

    @Test
    fun outputsAreParsed() {
        val json = """{"type":"result","subtype":"success","is_error":false,"result":"Done: 3 tests fixed","num_turns":7,"duration_ms":42000,"total_cost_usd":0.31}"""
        val wrapped = """{"output":${kotlinx.serialization.json.JsonPrimitive("{\"type\":\"system\"}\n$json")},"exit_code":0}"""
        val outcome = CliDelegation.outcome(CliDelegation.Cli.ClaudeCode, wrapped)!!
        assertEquals("Done: 3 tests fixed", outcome.answer)
        assertEquals(7, outcome.turns)
        assertEquals(42.0, outcome.seconds)
        val codex = CliDelegation.outcome(CliDelegation.Cli.Codex, """{"type":"item.completed","item":{"type":"agent_message","text":"Refactored."}}""")!!
        assertEquals("Refactored.", codex.answer)
        assertEquals("plain words", CliDelegation.outcome(CliDelegation.Cli.Codex, "plain words")?.answer)
    }

    @Test
    fun longCommandLines() {
        CliDelegation.classify("claude -p \"" + "a".repeat(50_000) + "\"")
        CliDelegation.shellWords("\"" + "\\\"".repeat(25_000))
        CliDelegation.shellWords("$(".repeat(20_000))
        CliDelegation.outcome(CliDelegation.Cli.ClaudeCode, "x".repeat(50_000))
    }
}
