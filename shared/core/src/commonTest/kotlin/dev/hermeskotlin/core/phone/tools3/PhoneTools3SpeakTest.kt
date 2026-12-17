package dev.hermeskotlin.core.phone.tools3

import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.phone.hasWriteConfirmation
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class PhoneTools3SpeakTest {

    @Test
    fun aLineIsSaidQueuedUnlessItInterrupts() {
        assertEquals(PhoneSpeakRequest(false, "Build finished", false), parseSpeakArgs(buildJsonObject { put("text", "  Build finished ") }))
        assertEquals(PhoneSpeakRequest(false, "Now", true), parseSpeakArgs(buildJsonObject { put("text", "Now"); put("interrupt", true) }))
        assertEquals(PhoneSpeakRequest(true), parseSpeakArgs(buildJsonObject { put("action", "stop") }))
        assertFalse(PhoneTool.Speak.hasWriteConfirmation)
    }

    @Test
    fun emptyLongOrHiddenTextIsRefused() {
        assertFailsWith<PhoneToolException> { parseSpeakArgs(buildJsonObject { }) }
        assertFailsWith<PhoneToolException> { parseSpeakArgs(buildJsonObject { put("text", "   ") }) }
        assertFailsWith<PhoneToolException> { parseSpeakArgs(buildJsonObject { put("text", "a".repeat(MAX_SPEAK + 1)) }) }
        assertFailsWith<PhoneToolException> { parseSpeakArgs(buildJsonObject { put("text", "hi\u200Bthere") }) }
        assertFailsWith<PhoneToolException> { parseSpeakArgs(buildJsonObject { put("action", "sing"); put("text", "la") }) }
    }
}
