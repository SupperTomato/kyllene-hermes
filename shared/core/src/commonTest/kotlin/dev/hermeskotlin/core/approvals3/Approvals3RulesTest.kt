package dev.hermeskotlin.core.approvals3

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class Approvals3RulesTest {
    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    @Test
    fun theAllowlistIsReadAsHermesReadsIt() {
        assertEquals(listOf("recursive delete", "git push *"), Approvals3RulesLists.allowlist(json("""{"command_allowlist":["recursive delete"," git push * ","","recursive delete"]}""")))
        assertEquals(listOf("one rule"), Approvals3RulesLists.allowlist(json("""{"command_allowlist":"one rule"}""")))
        assertEquals(emptyList(), Approvals3RulesLists.allowlist(json("""{"command_allowlist":null}""")))
        assertEquals(emptyList(), Approvals3RulesLists.allowlist(json("""{}""")))
    }

    @Test
    fun aSaveSendsTheWholeListWhichReplacesTheOldOne() {
        val patch = Approvals3RulesLists.patch(listOf("a", "b"))
        assertEquals(setOf("command_allowlist"), patch.keys)
        assertEquals(listOf("a", "b"), (patch["command_allowlist"] as JsonArray).map { it.jsonPrimitive.content })
        assertEquals(0, (Approvals3RulesLists.patch(emptyList())["command_allowlist"] as JsonArray).size)
    }

    @Test
    fun thePluginsNotesAndExpiryAreRead() {
        val extras = Approvals3RulesLists.extras(json("""{"rules":{"git push *":{"note":"deploys","expires_at":1767225600},"x":{"note":" "},"bad":3}}"""))
        assertEquals("deploys" to 1767225600L, extras["git push *"])
        assertEquals(null to null, extras["x"])
        assertFalse("bad" in extras)
    }

    @Test
    fun eachRuleSaysWhatItLetsThrough() {
        assertEquals(Approvals3RuleKind.Pattern, Approvals3Rule("recursive delete").kind)
        assertEquals(Approvals3RuleKind.Pattern, Approvals3Rule("Recursive delete").kind)
        assertEquals(Approvals3RuleKind.Glob, Approvals3Rule("git push *").kind)
        assertEquals(Approvals3RuleKind.Command, Approvals3Rule("rm -rf /tmp/build").kind)
        assertEquals(Approvals3RuleKind.Command, Approvals3Rule("reboot").kind)
        // A pattern newer than the table still reads like words.
        assertEquals(Approvals3RuleKind.Pattern, Approvals3Rule("brand new risky thing").kind)
    }

    @Test
    fun reasonsAreShownInChineseAndUnknownOnesAsSent() {
        assertEquals("递归删除", Approvals3DangerZh.translate("recursive delete"))
        assertEquals("递归删除", Approvals3DangerZh.translate("Recursive delete"))
        assertEquals("PowerShell 编码命令执行", Approvals3DangerZh.translate("PowerShell encoded command execution"))
        assertEquals("plugin rule 7", Approvals3DangerZh.translate("plugin rule 7"))
        assertEquals("允许 computer_use 执行「click」？", Approvals3DangerZh.translate("Allow computer_use to perform `click`?"))
        val ssh = Approvals3DangerZh.translate("Write to SSH client config file(s): ~/.ssh/config. SSH config can run commands.")
        assertTrue(ssh.startsWith("写入 SSH 客户端配置文件：~/.ssh/config。"), ssh)
        assertTrue(Approvals3DangerZh.isKnownPattern("fork bomb"))
        assertFalse(Approvals3DangerZh.isKnownPattern("rm -rf /"))
    }
}
