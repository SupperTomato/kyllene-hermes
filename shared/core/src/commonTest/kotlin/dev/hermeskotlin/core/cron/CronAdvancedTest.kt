package dev.hermeskotlin.core.cron

import dev.hermeskotlin.core.network.HermesJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CronAdvancedTest {

    private fun job(json: String): CronJob = HermesJson.decodeFromString(CronJob.serializer(), json)

    @Test
    fun aJobsAdvancedFieldsAreReadInEveryShape() {
        val fields = CronAdvanced.of(
            job(
                """{"id":"j1","script":" check.py ","no_agent":false,"skills":["news","news"," "],"context_from":["self","j0"],""" +
                    """"monitor_url":"https://example.com/status","monitor_script":null}""",
            ),
        )
        assertEquals(
            CronAdvanced(
                script = "check.py",
                skills = listOf("news"),
                continuity = true,
                otherContext = listOf("j0"),
                monitorMode = CronMonitorMode.Url,
                monitorUrl = "https://example.com/status",
            ),
            fields,
        )
        assertTrue(fields.inUse)
        // A legacy single skill and a context_from written as one string.
        val legacy = CronAdvanced.of(job("""{"id":"j2","skill":"briefing","context_from":"self"}"""))
        assertEquals(listOf("briefing"), legacy.skills)
        assertTrue(legacy.continuity)
        assertFalse(CronAdvanced.of(job("""{"id":"j3","prompt":"hi"}""")).inUse)
    }

    @Test
    fun aScriptOnlyJobHasNoMonitorEvenIfOneIsStored() {
        val fields = CronAdvanced.of(job("""{"id":"j","script":"ping.sh","no_agent":true,"monitor_script":"old.py"}"""))
        assertFalse(fields.runsAgent)
        assertEquals(CronMonitorMode.None, fields.monitorMode)
        assertEquals("" to "", fields.savedMonitor)
    }

    @Test
    fun validation() {
        assertEquals(CronAdvancedProblem.ScriptOnlyNeedsScript, CronAdvanced(runsAgent = false).problem("anything"))
        assertNull(CronAdvanced(runsAgent = false, script = "ping.sh").problem(""))
        assertEquals(CronAdvancedProblem.NeedsPrompt, CronAdvanced().problem("  "))
        assertNull(CronAdvanced(script = "pre.py").problem(""))
        assertNull(CronAdvanced(skills = listOf("news")).problem(""))
        assertEquals(CronAdvancedProblem.MonitorNeedsScript, CronAdvanced(monitorMode = CronMonitorMode.Script).problem("p"))
        assertEquals(CronAdvancedProblem.MonitorNeedsUrl, CronAdvanced(monitorMode = CronMonitorMode.Url, monitorUrl = "example.com").problem("p"))
        assertNull(CronAdvanced(monitorMode = CronMonitorMode.Url, monitorUrl = "https://example.com/x").problem("p"))
    }

    @Test
    fun createTakesScriptSkillsAndContextButNotTheMonitor() {
        val fields = CronAdvanced(
            script = "pre.py",
            skills = listOf("news"),
            continuity = true,
            monitorMode = CronMonitorMode.Script,
            monitorScript = "watch.py",
        )
        val draft = fields.applyTo(CronJobDraft(prompt = "Summarise", schedule = "every 1h"))
        assertEquals(
            """{"name":"","prompt":"Summarise","schedule":"every 1h","deliver":"local","script":"pre.py","skills":["news"],"context_from":["self"]}""",
            HermesJson.encodeToString(CronJobDraft.serializer(), draft),
        )
        assertEquals(mapOf("monitor_script" to JsonPrimitive("watch.py")), fields.followUp())
        assertNull(CronAdvanced().followUp())
    }

    @Test
    fun aScriptOnlyJobSendsNoPromptAndLeavesTheInbox() {
        val draft = CronAdvanced(script = "ping.sh", runsAgent = false)
            .applyTo(CronJobDraft(prompt = "typed before switching", schedule = "every 5m", deliver = "inbox,telegram"))
        assertEquals("", draft.prompt)
        assertEquals("telegram", draft.deliver)
        assertEquals(true, draft.noAgent)
        assertEquals("local", CronAdvanced(runsAgent = false).deliverToSave("inbox"))
        assertEquals("inbox", CronAdvanced().deliverToSave("inbox"))
    }

    @Test
    fun anEditSendsOnlyWhatChanged() {
        val opened = CronAdvanced(script = "pre.py", skills = listOf("a"), otherContext = listOf("j0"), monitorMode = CronMonitorMode.Script, monitorScript = "w.py")
        assertTrue(opened.changes(opened).isEmpty())
        val now = opened.copy(skills = listOf("a", "b"), continuity = true, monitorMode = CronMonitorMode.Url, monitorUrl = "https://x.test")
        assertEquals(
            mapOf(
                "skills" to JsonArray(listOf(JsonPrimitive("a"), JsonPrimitive("b"))),
                "context_from" to JsonArray(listOf(JsonPrimitive("j0"), JsonPrimitive("self"))),
                // Both sources together, so switching from one to the other clears the first.
                "monitor_script" to JsonPrimitive(""),
                "monitor_url" to JsonPrimitive("https://x.test"),
            ),
            now.changes(opened),
        )
        // Turning the agent off clears the monitor too, which the gateway refuses beside no_agent.
        val scriptOnly = opened.copy(runsAgent = false)
        assertEquals(
            mapOf("no_agent" to JsonPrimitive(true), "monitor_script" to JsonPrimitive(""), "monitor_url" to JsonPrimitive("")),
            scriptOnly.changes(opened),
        )
    }

    @Test
    fun skillsAreTypedAsAList() {
        assertEquals(listOf("news", "prices", "mail"), CronAdvanced.parseSkills(" news, prices,,\nmail, news "))
    }
}
