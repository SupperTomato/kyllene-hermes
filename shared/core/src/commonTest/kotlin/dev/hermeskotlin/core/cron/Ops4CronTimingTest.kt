package dev.hermeskotlin.core.cron

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Ops4CronTimingTest {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }

    @Test
    fun readsTheJobsFieldsAndOddValuesAsDefaults() {
        val job = json.decodeFromString<CronJob>("""{"id":"a","timezone":"Asia/Hong_Kong","grace_minutes":30,"catch_up":false}""")
        assertEquals(Ops4CronTiming("Asia/Hong_Kong", 30, Ops4CatchUp.Skip), Ops4CronTiming.of(job))
        val odd = json.decodeFromString<CronJob>("""{"id":"b","grace_minutes":"soon","catch_up":"yes"}""")
        assertEquals(Ops4CronTiming(), Ops4CronTiming.of(odd))
        assertFalse(Ops4CronTiming.of(odd).inUse)
        val zero = json.decodeFromString<CronJob>("""{"id":"c","grace_minutes":0,"catch_up":true}""")
        assertEquals(Ops4CronTiming("", 0, Ops4CatchUp.RunOnce), Ops4CronTiming.of(zero))
    }

    @Test
    fun createSendsOnlyWhatIsSet() {
        val draft = CronJobDraft(prompt = "p", schedule = "0 9 * * *")
        val plain = json.encodeToJsonElement(CronJobDraft.serializer(), Ops4CronTiming().applyTo(draft)).jsonObject
        assertFalse("timezone" in plain || "grace_minutes" in plain || "catch_up" in plain)
        val set = json.encodeToJsonElement(CronJobDraft.serializer(), Ops4CronTiming(" Europe/Berlin ", 0, Ops4CatchUp.RunOnce).applyTo(draft)).jsonObject
        assertEquals(JsonPrimitive("Europe/Berlin"), set["timezone"])
        assertEquals(JsonPrimitive(0), set["grace_minutes"])
        assertEquals(JsonPrimitive(true), set["catch_up"])
    }

    @Test
    fun anEditSendsOnlyTheChangesAndClearsWithEmptyOrNull() {
        val opened = Ops4CronTiming("Europe/Berlin", 30, Ops4CatchUp.Skip)
        assertEquals(emptyMap(), opened.changes(opened))
        assertEquals(mapOf("grace_minutes" to JsonPrimitive(0)), opened.copy(graceMinutes = 0).changes(opened))
        val cleared = Ops4CronTiming().changes(opened)
        assertEquals(JsonPrimitive(""), cleared["timezone"])
        assertEquals(JsonNull, cleared["grace_minutes"])
        assertEquals(JsonNull, cleared["catch_up"])
    }

    @Test
    fun problemsTheGatewayWouldRefuse() {
        assertNull(Ops4CronTiming("America/Argentina/Buenos_Aires", 1440).problem())
        assertNull(Ops4CronTiming("Etc/GMT+3", 0).problem())
        assertEquals(Ops4CronTimingProblem.GraceOutOfRange, Ops4CronTiming(graceMinutes = 1441).problem())
        assertEquals(Ops4CronTimingProblem.GraceOutOfRange, Ops4CronTiming(graceMinutes = -1).problem())
        assertEquals(Ops4CronTimingProblem.ZoneName, Ops4CronTiming("Central European Time").problem())
        assertTrue(Ops4CronTiming.parseGrace("abc").isFailure)
        assertEquals(null, Ops4CronTiming.parseGrace("  ").getOrThrow())
        assertEquals(15, Ops4CronTiming.parseGrace(" 15 ").getOrThrow())
    }
}
