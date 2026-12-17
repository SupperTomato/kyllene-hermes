package dev.hermeskotlin.core.chat

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Which background processes will wake Hermes: `notify_on_complete` / `watch_patterns` on `process.list` rows. */
class ProcessWakeTest {

    private fun list(rows: String) = BackgroundProcess.parseList(Json.parseToJsonElement("""{"processes":[$rows]}""").jsonObject)

    @Test
    fun aProcessStartedToNotifyWakesHermes() {
        val process = list("""{"session_id":"proc_1","command":"npm test","status":"running","notify_on_complete":true}""").single()

        assertTrue(process.notifyOnComplete)
        assertTrue(process.wakesHermes)
    }

    @Test
    fun watchPatternsAreReadAndWakeHermes() {
        val process = list("""{"session_id":"proc_2","command":"tail -f log","status":"running","watch_patterns":["ERROR","ready on"]}""").single()

        assertEquals(listOf("ERROR", "ready on"), process.watchPatterns)
        assertTrue(process.wakesHermes)
    }

    @Test
    fun aPlainJobOrAFinishedOneDoesNot() {
        val (plain, ended) = list(
            """{"session_id":"proc_3","command":"sleep 99","status":"running"},""" +
                """{"session_id":"proc_4","command":"make","status":"exited","exit_code":0,"notify_on_complete":true}""",
        )

        assertFalse(plain.wakesHermes)
        assertFalse(ended.wakesHermes)
    }

    @Test
    fun anOlderGatewayWithoutTheFieldsReadsAsPlain() {
        val process = list("""{"session_id":"proc_5","command":"x","status":"running","watch_patterns":null}""").single()

        assertFalse(process.notifyOnComplete)
        assertTrue(process.watchPatterns.isEmpty())
        assertFalse(process.wakesHermes)
    }
}
