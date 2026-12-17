package dev.hermeskotlin.core.rooms

import dev.hermeskotlin.core.rpc.FakeGateway
import dev.hermeskotlin.core.rpc.RpcException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class RoomControlsApiTest {

    private val requests = mutableListOf<Pair<String, JsonObject>>()

    private suspend fun api(scope: CoroutineScope, answer: (String, JsonObject) -> String): RoomControlsApi {
        val gateway = FakeGateway(scope, reconnects = false)
        gateway.answer = { call ->
            if (call.method.startsWith("groups.")) requests += call.method to call.params
            answer(call.method, call.params)
        }
        return RoomControlsApi(gateway.start())
    }

    private fun sent(method: String): JsonObject = requests.last { it.first == method }.second

    @Test
    fun settingsGoOutWithTheirRoutingAndComeBack() = runTest {
        val api = api(backgroundScope) { _, _ -> """{"context":{"purpose":"Plan","notes":"n","routing":"lead","lead_member_id":"m1"},"event":{}}""" }
        val context = api.setContext("r1", "ev1", "Plan", "n", RoomRouting.LEAD, "m1")
        assertEquals(RoomContext("Plan", "n", "lead", "m1"), context)
        val params = sent("groups.context")
        assertEquals("ev1", params["event_id"]!!.jsonPrimitive.content)
        assertEquals("lead", params["routing"]!!.jsonPrimitive.content)
        assertEquals("m1", params["lead_member_id"]!!.jsonPrimitive.content)
        // Routing left as it is: neither field goes, so a lead room isn't switched back to everyone.
        api.setContext("r1", "ev2", "Plan", "", null, null)
        assertFalse("routing" in sent("groups.context"))
        assertFalse("lead_member_id" in sent("groups.context"))
    }

    @Test
    fun continueDiscardAndDownloadSendTheExactCoordinates() = runTest {
        val api = api(backgroundScope) { method, _ ->
            if (method == "groups.attachment.download") """{"attachment_id":"a1","name":"notes.txt","mime":"text/plain","size":2,"data_base64":"aGk="}"""
            else """{"continued":true,"event":{}}"""
        }
        api.continueDiscussion("r1", "u1")
        assertEquals("u1", sent("groups.continue")["discussion_event_id"]!!.jsonPrimitive.content)
        api.discard("r1", RoomPendingAction(kind = "discard", memberId = "m1", taskId = "t1", executionGeneration = 2))
        val discard = sent("groups.discard")
        assertEquals("t1", discard["task_id"]!!.jsonPrimitive.content)
        assertEquals(2, discard["execution_generation"]!!.jsonPrimitive.int)
        val file = api.download("r1", "e1", "a1")
        assertEquals("notes.txt", file.name)
        assertContentEquals("hi".encodeToByteArray(), file.bytes)
        assertEquals("e1", sent("groups.attachment.download")["event_id"]!!.jsonPrimitive.content)
    }

    @Test
    fun aMemberEditSendsTheRevisionOnlyToTheMethodThatTakesIt() = runTest {
        val api = api(backgroundScope) { _, _ -> """{"room":{"room_id":"r1","name":"R","members":[],"revision":4}}""" }
        val roster = listOf(RoomMemberInput("m1", "ada", "ada", "Ada"), RoomMemberInput("cy", "cy", "cy", "Cy"))
        val room = api.updateMembers(RoomControlsApi.MEMBERS_UPDATE, "r1", "ev", 3, roster)
        assertEquals(4, room?.revision)
        val update = sent(RoomControlsApi.MEMBERS_UPDATE)
        assertEquals(3, update["expected_revision"]!!.jsonPrimitive.int)
        assertEquals(listOf("m1", "cy"), update["members"]!!.jsonArray.map { it.jsonObject["member_id"]!!.jsonPrimitive.content })
        api.updateMembers(RoomControlsApi.SET_MEMBERS, "r1", "ev", 3, roster)
        assertFalse("expected_revision" in sent(RoomControlsApi.SET_MEMBERS))
        assertEquals(RoomControlsApi.MEMBERS_UPDATE, RoomControlsApi.membersMethod(listOf("groups.send", RoomControlsApi.MEMBERS_UPDATE, RoomControlsApi.SET_MEMBERS)))
        assertEquals(RoomControlsApi.SET_MEMBERS, RoomControlsApi.membersMethod(listOf(RoomControlsApi.SET_MEMBERS)))
        assertNull(RoomControlsApi.membersMethod(listOf("groups.send")))
    }

    @Test
    fun refusalsAreToldApart() {
        assertEquals(RoomControlRefusal.Unsupported, roomControlRefusal(RpcException(-32601, "Method not found")))
        assertEquals(RoomControlRefusal.Busy, roomControlRefusal(RpcException(4129, "Finish the current work", reason = "room_membership_busy")))
        assertEquals(RoomControlRefusal.Busy, roomControlRefusal(RpcException(4129, "busy", reason = "room_busy")))
        assertEquals(RoomControlRefusal.Changed, roomControlRefusal(RpcException(4129, "changed", reason = "room_membership_conflict")))
        assertEquals(RoomControlRefusal.Other, roomControlRefusal(RpcException(4129, "nope")))
        assertEquals(RoomControlRefusal.Other, roomControlRefusal(IllegalStateException()))
    }

    @Test
    fun stateCarriesTheRoomsSettingsAndTheGatewaysModes() {
        val state = dev.hermeskotlin.core.network.HermesJson.decodeFromString(RoomState.serializer(), """{"room":{"room_id":"r","name":"R"},
            "driver_status":{"running":true,"working":false,"blocked":false,"counts":{},"pending_actions":[],"max_continues":2,"routing_modes":["everyone","lead","auto"],"peer_routes":[]},
            "context":{"purpose":"p","notes":"","routing":"auto","lead_member_id":""}}""")
        assertEquals("auto", state.context?.routing)
        assertEquals(listOf("everyone", "lead", "auto"), state.driverStatus?.routingModes)
        assertEquals(2, state.driverStatus?.maxContinues)
    }
}
