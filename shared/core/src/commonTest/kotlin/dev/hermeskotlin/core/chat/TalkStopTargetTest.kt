package dev.hermeskotlin.core.chat

import dev.hermeskotlin.core.rpc.GatewayEvent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

/** The watch's Stop for its own request (talkwatch4, upstream PR #644): what it may stop, and that its reply is let go. */
class TalkStopTargetTest {
    private val socket = Any()
    private val runtime = "rt-1"
    private val same: (Any, String) -> Boolean = { client, id -> client === socket && id == runtime }

    private fun event(type: String, admission: String? = null, payload: String = "{}") =
        GatewayEvent(type, Json.parseToJsonElement(payload).jsonObject, runtime, null, admissionId = admission)

    @Test
    fun onTheSessionAuthorityStopNamesItsOwnAdmissionAndRetiresTheReceipt() {
        val tracker = TalkReceiptTracker()
        val receipt = TalkReceipt()
        tracker.arm(receipt, socket, runtime, canonical = true, followable = true)
        tracker.acknowledge(receipt, "queued", "adm-mine")
        val target = tracker.stop(receipt)
        assertEquals("adm-mine", target?.admissionId)
        assertSame(socket, target?.client)
        assertEquals(TalkReceipt.Settlement.Uncertain, receipt.settlement.value)
        // Its final, should it still come, is never read.
        tracker.observe(event("message.complete", "adm-mine", """{"text":"Late.","status":"complete"}"""), same, 1, false, false)
        assertNull(tracker.take(receipt, same))
    }

    @Test
    fun onTheLegacyGatewayStopTakesOnlyItsOwnTurnOnceItStarted() {
        val tracker = TalkReceiptTracker()
        val waiting = TalkReceipt()
        tracker.arm(waiting, socket, runtime, canonical = false, followable = true)
        tracker.acknowledge(waiting, "streaming", null)
        // Not started yet: nothing running is its own.
        assertNull(tracker.stop(waiting))

        val running = TalkReceipt()
        tracker.arm(running, socket, runtime, canonical = false, followable = true)
        tracker.acknowledge(running, "streaming", null)
        tracker.observe(event("message.start"), same, 1, false, false)
        val target = tracker.stop(running)
        assertEquals(runtime, target?.runtimeId)
        assertNull(target?.admissionId)
    }

    @Test
    fun anEndedOrForeignReceiptHasNothingToStop() {
        val tracker = TalkReceiptTracker()
        val done = TalkReceipt()
        tracker.arm(done, socket, runtime, canonical = true, followable = true)
        tracker.acknowledge(done, "queued", "adm-1")
        tracker.observe(event("message.complete", "adm-1", """{"text":"Done.","status":"complete"}"""), same, 1, false, false)
        assertNull(tracker.stop(done))
        // A receipt this session doesn't hold.
        assertNull(tracker.stop(TalkReceipt()))
    }
}
