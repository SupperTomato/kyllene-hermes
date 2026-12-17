package dev.hermeskotlin.core.phone

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PhoneTools2ArgsTest {

    private fun args(vararg pairs: Pair<String, Any?>): JsonObject = buildJsonObject {
        for ((key, value) in pairs) {
            when (value) {
                is String -> put(key, value)
                is Int -> put(key, value)
                is Boolean -> put(key, value)
                is List<*> -> put(key, JsonArray(value.map { JsonPrimitive(it as String) }))
                null -> Unit
            }
        }
    }

    @Test
    fun musicPlaysASearchOrPressesAKey() {
        assertEquals(
            MusicRequest(MusicRequest.Action.Play, "Kind of Blue", MusicRequest.Kind.Album, "Miles Davis"),
            parseMusicArgs(args("query" to "Kind of Blue", "kind" to "album", "artist" to "Miles Davis")),
        )
        assertTrue(parseMusicArgs(args("query" to "jazz", "app" to "spotify")).spotify)
        val next = parseMusicArgs(args("action" to "next"))
        assertEquals(MusicRequest.Action.Next, next.action)
        assertFalse(next.opensApp)
        // Playing needs something to play, and only the known kinds and apps go.
        assertFailsWith<PhoneToolException> { parseMusicArgs(args()) }
        assertFailsWith<PhoneToolException> { parseMusicArgs(args("query" to "x", "kind" to "podcast")) }
        assertFailsWith<PhoneToolException> { parseMusicArgs(args("query" to "x", "app" to "tidal")) }
        assertFailsWith<PhoneToolException> { parseMusicArgs(args("action" to "rewind")) }
        // What the user is asked about is what plays: nothing hidden in it.
        assertFailsWith<PhoneToolException> { parseMusicArgs(args("query" to "jazz\u202Eevil")) }
        assertFailsWith<PhoneToolException> { parseMusicArgs(args("query" to "x".repeat(201))) }
    }

    @Test
    fun cameraAlwaysCountsDownAndKeepsVideosShort() {
        assertEquals(CameraRequest(), parseCameraArgs(args()))
        assertEquals(
            CameraRequest(video = true, front = true, countdownSeconds = 5, videoSeconds = 20, send = true),
            parseCameraArgs(args("mode" to "video", "camera" to "front", "countdown_seconds" to 5, "video_seconds" to 20, "send" to true)),
        )
        assertFailsWith<PhoneToolException> { parseCameraArgs(args("countdown_seconds" to 0)) }
        assertFailsWith<PhoneToolException> { parseCameraArgs(args("countdown_seconds" to 11)) }
        assertFailsWith<PhoneToolException> { parseCameraArgs(args("video_seconds" to 31)) }
        assertFailsWith<PhoneToolException> { parseCameraArgs(args("camera" to "wide")) }
        assertFailsWith<PhoneToolException> { parseCameraArgs(args("send" to "yes")) }
    }

    @Test
    fun recordingStartsWithACapAndHandsTheFileOverOnStop() {
        assertEquals(RecordRequest(RecordRequest.Action.Start, 300, true), parseRecordArgs(args("action" to "start")))
        assertEquals(RecordRequest(RecordRequest.Action.Start, 1800, true), parseRecordArgs(args("action" to "start", "max_seconds" to 1800)))
        assertEquals(RecordRequest(RecordRequest.Action.Stop, send = false), parseRecordArgs(args("action" to "stop", "send" to false)))
        assertEquals(RecordRequest.Action.Status, parseRecordArgs(args("action" to "status")).action)
        assertFailsWith<PhoneToolException> { parseRecordArgs(args()) }
        assertFailsWith<PhoneToolException> { parseRecordArgs(args("action" to "start", "max_seconds" to 1801)) }
        assertFailsWith<PhoneToolException> { parseRecordArgs(args("action" to "stop", "max_seconds" to 60)) }
    }

    @Test
    fun sensorsAreAllByDefaultOrTheOnesNamed() {
        assertEquals(PhoneSensor.entries, parseSensorArgs(args()))
        assertEquals(PhoneSensor.entries, parseSensorArgs(args("sensors" to emptyList<String>())))
        assertEquals(listOf(PhoneSensor.Light, PhoneSensor.Pressure), parseSensorArgs(args("sensors" to listOf("light", "pressure", "light"))))
        assertFailsWith<PhoneToolException> { parseSensorArgs(args("sensors" to listOf("thermometer"))) }
        assertFailsWith<PhoneToolException> { parseSensorArgs(args("sensors" to "light")) }
    }

    @Test
    fun notificationsNeedATitleAndHideNothing() {
        assertEquals(
            NotifyRequest("Build failed", "The nightly job stopped.", NotifyRequest.Urgency.High, reply = true),
            parseNotifyArgs(args("title" to " Build failed ", "body" to "The nightly job stopped.", "urgency" to "high")),
        )
        assertEquals(NotifyRequest.Urgency.Normal, parseNotifyArgs(args("title" to "Hi")).urgency)
        assertFalse(parseNotifyArgs(args("title" to "Hi", "reply" to false)).reply)
        // A body may run over lines; a title may not, and neither may hide anything.
        parseNotifyArgs(args("title" to "Hi", "body" to "one\ntwo"))
        assertFailsWith<PhoneToolException> { parseNotifyArgs(args("body" to "no title")) }
        assertFailsWith<PhoneToolException> { parseNotifyArgs(args("title" to "two\nlines")) }
        assertFailsWith<PhoneToolException> { parseNotifyArgs(args("title" to "Hi", "body" to "a\u200Bb")) }
        assertFailsWith<PhoneToolException> { parseNotifyArgs(args("title" to "x".repeat(81))) }
        assertFailsWith<PhoneToolException> { parseNotifyArgs(args("title" to "Hi", "urgency" to "critical")) }
    }

    @Test
    fun notificationsAreLimitedPerChatAndInAll() {
        val limiter = PhoneNotifyLimiter(perChat = 2, total = 3, windowMs = 1_000)
        assertTrue(limiter.allow("a", 0))
        assertTrue(limiter.allow("a", 10))
        assertFalse(limiter.allow("a", 20), "a third from one chat")
        assertTrue(limiter.allow("b", 30))
        assertFalse(limiter.allow("c", 40), "a fourth in all")
        // An hour (here a second) later, the first ones no longer count.
        assertTrue(limiter.allow("a", 1_005))
        assertTrue(limiter.allow("c", 1_020))
    }

    @Test
    fun theNewToolsAskWhereTheyStartSomethingAndNotWhereTheyOnlyRead() {
        for (tool in listOf(PhoneTool.Music, PhoneTool.Camera, PhoneTool.Record)) assertTrue(tool.hasWriteConfirmation, tool.id)
        for (tool in listOf(PhoneTool.Notify, PhoneTool.Sensors)) assertFalse(tool.hasWriteConfirmation, tool.id)
        assertEquals(
            listOf("phone_notify", "phone_music", "phone_camera", "phone_record_audio", "phone_sensors"),
            listOf(PhoneTool.Notify, PhoneTool.Music, PhoneTool.Camera, PhoneTool.Record, PhoneTool.Sensors).map { it.id },
        )
    }
}
