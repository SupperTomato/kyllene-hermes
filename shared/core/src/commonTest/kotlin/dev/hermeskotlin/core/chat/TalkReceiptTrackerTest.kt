package dev.hermeskotlin.core.chat

import dev.hermeskotlin.core.rpc.GatewayEvent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Talk's one-use receipt for its own final (upstream PR #638), on both gateways. */
class TalkReceiptTrackerTest {
    private val socket = Any()
    private val otherSocket = Any()
    private val runtime = "rt-1"
    private var attached: Pair<Any, String> = socket to runtime
    private val same: (Any, String) -> Boolean = { client, id -> attached.first === client && attached.second == id }

    private fun payload(raw: String): JsonObject = Json.parseToJsonElement(raw).jsonObject

    private fun complete(text: String, admission: String? = null, status: String = "complete", session: String = runtime) = GatewayEvent(
        "message.complete", payload("""{"text":"$text","status":"$status"}"""), session, null, admissionId = admission,
    )

    private fun start(admission: String? = null) = GatewayEvent("message.start", payload("{}"), runtime, null, admissionId = admission)

    private fun TalkReceiptTracker.see(event: GatewayEvent, pending: Int = 1, foreign: Boolean = false) =
        observe(event, same, pending, foreign, queuedSettlement = false)

    @Test
    fun theSessionAuthorityReadsOnlyTheFinalOfItsOwnAdmission() {
        val tracker = TalkReceiptTracker()
        val receipt = TalkReceipt()
        tracker.arm(receipt, socket, runtime, canonical = true, followable = true)
        assertEquals(TalkReceipt.Settlement.Pending, receipt.settlement.value)
        assertFalse(tracker.acknowledge(receipt, "queued", "adm-mine"))
        // Another device's turn ends first, while ours waits queued behind it.
        tracker.see(complete("Someone else's answer.", "adm-theirs"), foreign = true)
        assertEquals(TalkReceipt.Settlement.Pending, receipt.settlement.value)
        tracker.see(start("adm-mine"))
        tracker.see(complete("Your own answer.", "adm-mine"))
        assertEquals(TalkReceipt.Settlement.Settled, receipt.settlement.value)
        assertEquals("Your own answer.", tracker.take(receipt, same)?.body)
        // Once.
        assertNull(tracker.take(receipt, same))
    }

    @Test
    fun aShortTurnThatEndsBeforeTheAnswerIsKeptUntilTheAnswerNamesIt() {
        val tracker = TalkReceiptTracker()
        val receipt = TalkReceipt()
        tracker.arm(receipt, socket, runtime, canonical = true, followable = true)
        tracker.see(complete("Other.", "adm-theirs"))
        tracker.see(complete("Quick one.", "adm-mine"))
        assertTrue(tracker.acknowledge(receipt, "queued", "adm-mine"))
        assertEquals(TalkReceipt.Settlement.Settled, receipt.settlement.value)
        assertEquals("Quick one.", tracker.take(receipt, same)?.body)
    }

    @Test
    fun tooManyOtherFinalsBeforeTheAnswerLeaveItUncertain() {
        val tracker = TalkReceiptTracker()
        val receipt = TalkReceipt()
        tracker.arm(receipt, socket, runtime, canonical = true, followable = true)
        repeat(9) { tracker.see(complete("Other $it.", "adm-$it")) }
        assertFalse(tracker.acknowledge(receipt, "queued", "adm-mine"))
        assertEquals(TalkReceipt.Settlement.Uncertain, receipt.settlement.value)
    }

    @Test
    fun aStampAndAPayloadThatDisagreeAreNobodysFinal() {
        val tracker = TalkReceiptTracker()
        val receipt = TalkReceipt()
        tracker.arm(receipt, socket, runtime, canonical = true, followable = true)
        tracker.acknowledge(receipt, "queued", "adm-mine")
        val mixed = GatewayEvent(
            "message.complete", payload("""{"text":"Mixed.","admission_id":"adm-theirs"}"""), runtime, null, admissionId = "adm-mine",
        )
        tracker.see(mixed)
        assertEquals(TalkReceipt.Settlement.Pending, receipt.settlement.value)
    }

    @Test
    fun aNewSocketOrAReplayGapRetiresIt() {
        val tracker = TalkReceiptTracker()
        val receipt = TalkReceipt()
        tracker.arm(receipt, socket, runtime, canonical = true, followable = true)
        tracker.acknowledge(receipt, "queued", "adm-mine")
        tracker.connectionChanged(socket)
        assertEquals(TalkReceipt.Settlement.Pending, receipt.settlement.value)
        tracker.connectionChanged(otherSocket)
        assertEquals(TalkReceipt.Settlement.Uncertain, receipt.settlement.value)
        assertNull(tracker.take(receipt, same))

        val again = TalkReceipt()
        tracker.arm(again, socket, runtime, canonical = true, followable = true)
        tracker.acknowledge(again, "queued", "adm-2")
        tracker.see(GatewayEvent("session.replay_gap", payload("{}"), runtime, null))
        assertEquals(TalkReceipt.Settlement.Uncertain, again.settlement.value)
    }

    @Test
    fun anUnclearAnswerOrOneNotFollowableIsUncertainAtOnce() {
        val tracker = TalkReceiptTracker()
        val unclear = TalkReceipt()
        tracker.arm(unclear, socket, runtime, canonical = true, followable = true)
        tracker.acknowledge(unclear, "unknown", "adm-1")
        assertEquals(TalkReceipt.Settlement.Uncertain, unclear.settlement.value)

        val detached = TalkReceipt()
        tracker.arm(detached, socket, runtime, canonical = true, followable = false)
        assertEquals(TalkReceipt.Settlement.Uncertain, detached.settlement.value)
        assertFalse(tracker.armed)
    }

    @Test
    fun theLegacyGatewayFollowsTheOnlyPendingStartInAnIdleChat() {
        val tracker = TalkReceiptTracker()
        val receipt = TalkReceipt()
        tracker.arm(receipt, socket, runtime, canonical = false, followable = true)
        // The legacy gateway's own turns aren't told apart by admission: the chat's running flag settles it.
        assertEquals(TalkReceipt.Settlement.Shared, receipt.settlement.value)
        tracker.acknowledge(receipt, "streaming", null)
        tracker.see(start(), pending = 1)
        tracker.see(complete("Built and deployed."))
        assertEquals("Built and deployed.", tracker.take(receipt, same)?.body)
    }

    @Test
    fun onTheLegacyGatewayAnotherStartFirstMeansItCantBeTold() {
        val tracker = TalkReceiptTracker()
        val receipt = TalkReceipt()
        tracker.arm(receipt, socket, runtime, canonical = false, followable = true)
        tracker.acknowledge(receipt, "streaming", null)
        // Two of ours pending: whose turn this is can't be told.
        tracker.see(start(), pending = 2)
        tracker.see(complete("Whose?"))
        assertNull(tracker.take(receipt, same))
    }

    @Test
    fun aFinalOnAnotherAttachmentOrSessionIsntTaken() {
        val tracker = TalkReceiptTracker()
        val receipt = TalkReceipt()
        tracker.arm(receipt, socket, runtime, canonical = false, followable = true)
        tracker.acknowledge(receipt, "streaming", null)
        tracker.see(complete("Elsewhere.", session = "rt-other"))
        tracker.see(start())
        tracker.see(complete("Mine."))
        // The socket was replaced before it was read.
        attached = otherSocket to runtime
        assertNull(tracker.take(receipt, same))
    }

    @Test
    fun aFailedSilentOrUnansweredTurnHasNoWordsToRead() {
        val tracker = TalkReceiptTracker()
        val failed = TalkReceipt()
        tracker.arm(failed, socket, runtime, canonical = false, followable = true)
        tracker.acknowledge(failed, "streaming", null)
        tracker.see(start())
        tracker.see(complete("", status = "error"))
        val final = tracker.take(failed, same)
        assertNull(final?.body)
        assertEquals(true, final?.failed)

        val refused = TalkReceipt()
        tracker.arm(refused, socket, runtime, canonical = false, followable = true)
        // Folded into a running turn (a steer), not a turn of its own.
        tracker.acknowledge(refused, "steered", null)
        assertFalse(tracker.armed)
        assertNull(tracker.take(refused, same))
    }
}
