package dev.hermeskotlin.core.settings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReplyLengthTest {

    @Test
    fun theDefaultTellsNothing() {
        val (line, next) = ModelsUsageSettings().newChatReplyLength()
        assertNull(line)
        assertEquals(ModelsUsageSettings(), next)
    }

    @Test
    fun balancedAndDetailedAreAlwaysTold() {
        for (length in listOf(ReplyLength.Balanced, ReplyLength.Detailed)) {
            val settings = ModelsUsageSettings(replyLength = length)
            repeat(5) { assertTrue(settings.newChatReplyLength().first!!.startsWith(REPLY_LENGTH_TAG)) }
        }
    }

    @Test
    fun conciseLeavesEveryThirdChatOutWhileTheModelIsMeasured() {
        var settings = ModelsUsageSettings(replyLength = ReplyLength.Concise)
        val told = (1..6).map {
            val (line, next) = settings.newChatReplyLength()
            settings = next
            line != null
        }
        assertEquals(listOf(true, true, false, true, true, false), told)
    }

    @Test
    fun aModelMeasuredBriefIsNotToldAnyMore() {
        var meter = ReplyLengthMeterState()
        repeat(3) { meter = meter.observe("small", 120, probe = true) }
        assertEquals(true, meter.models["small"]?.brief)
        val settings = ModelsUsageSettings(replyLength = ReplyLength.Concise, replyLengthMeter = meter)
        repeat(4) { assertNull(settings.newChatReplyLength().first) }
    }

    @Test
    fun aVerboseModelIsAlwaysToldAndOnlyProbesCount() {
        var meter = ReplyLengthMeterState()
        meter = meter.observe("big", 50, probe = false)
        assertNull(meter.models["big"])
        repeat(3) { meter = meter.observe("big", 900, probe = true) }
        assertEquals(false, meter.models["big"]?.brief)
        // The verdict is final.
        meter = meter.observe("big", 10, probe = true)
        assertEquals(3, meter.models["big"]?.probes)
        val settings = ModelsUsageSettings(replyLength = ReplyLength.Concise, replyLengthMeter = meter)
        repeat(4) { assertNotNull(settings.newChatReplyLength().first) }
    }

    @Test
    fun withAutoOffOffConciseIsAlwaysTold() {
        val settings = ModelsUsageSettings(replyLength = ReplyLength.Concise, replyLengthAutoOff = false)
        repeat(4) { assertNotNull(settings.newChatReplyLength().first) }
    }
}
