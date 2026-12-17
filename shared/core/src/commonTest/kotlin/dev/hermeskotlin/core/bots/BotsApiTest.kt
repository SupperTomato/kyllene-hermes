package dev.hermeskotlin.core.bots

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.profiles.ProfilesApi
import dev.hermeskotlin.core.rpc.FakeGateway
import dev.hermeskotlin.core.rpc.RpcException
import dev.hermeskotlin.core.rpc.json
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class BotsApiTest {

    /** Every `profiles.configure` the gateway was sent. */
    private val configured = mutableListOf<JsonObject>()

    /** Every `profiles.set_asset` the gateway was sent. */
    private val assets = mutableListOf<JsonObject>()

    /** Answers every call's params with [answer]. */
    private suspend fun api(scope: CoroutineScope, answer: (JsonObject) -> String): BotsApi {
        val gateway = FakeGateway(scope, reconnects = false)
        gateway.answer = { call ->
            if (call.method == "profiles.configure") configured += call.params
            if (call.method == "profiles.set_asset") assets += call.params
            answer(call.params)
        }
        return BotsApi(gateway.start())
    }

    @Test
    fun aCallReadsTheSelectedOrLaunchProfilesPictureFromTheResolvedGateway() = runTest {
        val requested = mutableListOf<String?>()
        var launchLookups = 0
        var activeProfile = """{"current":"scribe"}"""
        val gateway = FakeGateway(backgroundScope, reconnects = false)
        gateway.http = { request ->
            assertEquals("/api/profiles/active", request.url.encodedPath)
            launchLookups++
            json(activeProfile)
        }
        gateway.answer = { call ->
            when (call.method) {
                "profiles.list" -> """{"profiles":[{"name":"default","has_avatar":true},{"name":"scribe","has_avatar":true,"canonical_session":{"id":"old","resolved_id":"scribe-chat"}},{"name":"other"}]}"""
                "profiles.get_asset" -> {
                    requested += call.param("name")
                    """{"found":true,"data":"AQID"}"""
                }
                "client.capabilities" -> "{}"
                else -> error(call.method)
            }
        }
        val api = BotsApi(gateway.start())
        val profiles = ProfilesApi(gateway.client)
        val url = FakeGateway.URL

        assertEquals(listOf<Byte>(1, 2, 3), api.callPicture(url, "default", profiles)?.toList())
        assertNull(api.callPicture(url, "other", profiles))
        assertNull(api.callPicture(GatewayUrl.parse("https://different.example"), null, profiles))
        assertEquals(0, launchLookups)
        assertEquals(listOf<Byte>(1, 2, 3), api.callPicture(url, null, profiles)?.toList())
        activeProfile = "{}"
        assertNull(api.callPicture(url, null, profiles))
        assertEquals(2, launchLookups)
        assertEquals(listOf<String?>("default", "scribe"), requested.toList())
    }

    @Test
    fun aModelIsSetOnTheBotsProfile() = runTest {
        val api = api(backgroundScope) { """{"ok":true,"applied":{"model":true}}""" }

        assertNull(api.setModel("scribe", "claude-sonnet-5-5", "anthropic"))

        val sent = configured.single()
        assertEquals("scribe", sent["name"]?.jsonPrimitive?.contentOrNull)
        assertEquals("claude-sonnet-5-5", sent["model"]?.jsonPrimitive?.contentOrNull)
        assertEquals("anthropic", sent["provider"]?.jsonPrimitive?.contentOrNull)
        assertNull(sent["confirm_expensive_model"])
    }

    @Test
    fun aGuardedModelIsAskedAboutAndSentAgainOnceConfirmed() = runTest {
        val api = api(backgroundScope) { params ->
            if (params["confirm_expensive_model"] == null) {
                """{"ok":true,"applied":{},"confirm_required":true,"confirm_message":"This model costs $15 per million tokens."}"""
            } else {
                """{"ok":true,"applied":{"model":true}}"""
            }
        }

        assertEquals("This model costs $15 per million tokens.", api.setModel("scribe", "big", "openrouter"))
        assertNull(api.setModel("scribe", "big", "openrouter", confirmed = true))

        assertEquals("true", configured.last()["confirm_expensive_model"]?.jsonPrimitive?.contentOrNull)
    }

    @Test
    fun aModelTheGatewayDidntSaveIsAnError() = runTest {
        val api = api(backgroundScope) { """{"ok":false,"applied":{"model":false}}""" }

        assertFailsWith<RpcException> { api.setModel("scribe", "x", "y") }
    }

    @Test
    fun aPictureGoesUpAsTheBotsAvatarInADataUrl() = runTest {
        val api = api(backgroundScope) { """{"ok":true,"asset":"avatar","size":4}""" }

        api.setAvatar("scribe", byteArrayOf(1, 2, 3, 4))

        val sent = assets.single()
        assertEquals("scribe", sent["name"]?.jsonPrimitive?.contentOrNull)
        assertEquals("avatar", sent["asset"]?.jsonPrimitive?.contentOrNull)
        assertEquals("data:image/png;base64,AQIDBA==", sent["data"]?.jsonPrimitive?.contentOrNull)
        assertNull(sent["clear"])
    }

    @Test
    fun takingThePictureAwayClearsTheAsset() = runTest {
        val api = api(backgroundScope) { """{"ok":true,"asset":"avatar","size":0,"removed":true}""" }

        api.setAvatar("scribe", null)

        val sent = assets.single()
        assertEquals("true", sent["clear"]?.jsonPrimitive?.contentOrNull)
        assertNull(sent["data"])
    }

    @Test
    fun aPictureTheGatewayDidntKeepIsAnError() = runTest {
        val api = api(backgroundScope) { """{"ok":false}""" }

        assertFailsWith<RpcException> { api.setAvatar("scribe", byteArrayOf(1)) }
    }

    /** The order the gateway was sent the picture and the look in, and the look's fields. */
    private val order = mutableListOf<String>()
    private val looks = mutableListOf<JsonObject>()

    /** A gateway with one bot, `scribe`, whose picture write answers [asset]. */
    private suspend fun editor(scope: CoroutineScope, asset: () -> String): BotsApi {
        val gateway = FakeGateway(scope, reconnects = false)
        gateway.answer = { call ->
            when (call.method) {
                "profiles.list" -> """{"profiles":[{"name":"scribe","ui_meta":{"hermes-bots":{"shape":"pill","imageKind":"shape"}},"ui_meta_revisions":{"hermes-bots":1}}]}"""
                "profiles.set_asset" -> {
                    order += if (call.params["clear"] != null) "clear" else "picture"
                    asset()
                }
                "profiles.configure" -> {
                    call.params["ui_meta"]?.let {
                        order += "look"
                        looks += it.jsonObject["hermes-bots"]!!.jsonObject
                    }
                    """{"ok":true,"applied":{"ui_meta":true}}"""
                }
                else -> "{}"
            }
        }
        return BotsApi(gateway.start())
    }

    private val photoLook = mapOf("custom" to JsonPrimitive(true), "imageKind" to JsonPrimitive("photo"))

    @Test
    fun aNewPictureGoesUpBeforeTheLookThatDrawsIt() = runTest {
        val api = editor(backgroundScope) { """{"ok":true,"asset":"avatar","size":4}""" }

        assertNull(api.editBotWithAvatar("scribe", null, null, photoLook, byteArrayOf(1, 2, 3, 4)))

        assertEquals(listOf("picture", "look"), order)
        assertEquals("photo", looks.single()["imageKind"]?.jsonPrimitive?.contentOrNull)
    }

    @Test
    fun aPictureTakenAwayGoesOnceTheLookNoLongerDrawsIt() = runTest {
        val api = editor(backgroundScope) { """{"ok":true,"asset":"avatar","size":0,"removed":1}""" }
        val shapeLook = mapOf("custom" to JsonPrimitive(true), "imageKind" to JsonPrimitive("shape"))

        assertNull(api.editBotWithAvatar("scribe", null, null, shapeLook, null))

        assertEquals(listOf("look", "clear"), order)
    }

    @Test
    fun aLookThatFailsLeavesThePictureInPlace() = runTest {
        val gateway = FakeGateway(backgroundScope, reconnects = false)
        gateway.answer = { call ->
            when (call.method) {
                "profiles.list" -> """{"profiles":[{"name":"scribe"}]}"""
                "profiles.set_asset" -> { order += "clear"; """{"ok":true,"asset":"avatar"}""" }
                else -> "error:5000"
            }
        }
        val api = BotsApi(gateway.start())

        assertFailsWith<RpcException> { api.editBotWithAvatar("scribe", "new", null, mapOf("imageKind" to JsonPrimitive("shape")), null) }

        assertEquals(emptyList(), order)
    }

    @Test
    fun aPictureTheGatewayTurnsDownKeepsTheRestOfTheLookAndSaysWhy() = runTest {
        val api = editor(backgroundScope) { "error:4069:asset too large" }
        val look = photoLook + ("shape" to JsonPrimitive("circle"))

        val problem = api.editBotWithAvatar("scribe", null, null, look, byteArrayOf(1))

        assertNotNull(problem)
        val saved = looks.single()
        // The shape the user also picked still holds on the default bot, which needs `custom` for it.
        assertEquals("true", saved["custom"]?.jsonPrimitive?.contentOrNull)
        assertEquals("circle", saved["shape"]?.jsonPrimitive?.contentOrNull)
        // Not "photo" for a picture that didn't go up: the bot keeps being drawn as it was.
        assertEquals("shape", saved["imageKind"]?.jsonPrimitive?.contentOrNull)
    }

    @Test
    fun dismissingAnOlderRunStillWritesAfterAMissedFireWasDismissed() = runTest {
        val api = api(backgroundScope) { params ->
            if (params["ui_meta"] == null) {
                """{"profiles":[{"name":"scribe","ui_meta":{"kyllene-routine-dismissals":{"scribe:job":"missed:2026-12-11T10:00:00Z"}},"ui_meta_revisions":{"kyllene-routine-dismissals":1}}]}"""
            } else {
                """{"ok":true,"applied":{"ui_meta":true}}"""
            }
        }
        api.dismissRoutineFailure(FakeGateway.URL, "scribe", "scribe:job", "run:2026-12-11T09:00:00Z")
        val written = configured.single()["ui_meta"]!!.jsonObject[ROUTINE_DISMISSALS_META_KEY]!!.jsonObject
        assertEquals(JsonPrimitive("run:2026-12-11T09:00:00Z"), written["scribe:job:run"])
        assertEquals(JsonPrimitive("missed:2026-12-11T10:00:00Z"), written["scribe:job"])
        assertEquals(JsonPrimitive(1), configured.single()["ui_meta_expected_revisions"]!!.jsonObject[ROUTINE_DISMISSALS_META_KEY])
    }

    @Test
    fun aConflictingDismissalRetriesWithoutOverwritingOtherJobsAndRepeatedClicksDontWrite() = runTest {
        val url = FakeGateway.URL
        val jobKey = "scribe:job"
        val slot = "$jobKey:run"
        val occurrence = "run:2026-12-11T09:00:00Z"
        val preserved = "run:2026-12-11T08:00:00Z"
        var reads = 0
        val gateway = FakeGateway(backgroundScope, reconnects = false)
        gateway.answer = { call ->
            when (call.method) {
                "profiles.list" -> when (reads++) {
                    0 -> """{"profiles":[{"name":"scribe","ui_meta_revisions":{}}]}"""
                    1 -> """{"profiles":[{"name":"scribe","ui_meta":{"kyllene-routine-dismissals":{"scribe:other":"$preserved"}},"ui_meta_revisions":{"kyllene-routine-dismissals":1}}]}"""
                    else -> """{"profiles":[{"name":"scribe","ui_meta":{"kyllene-routine-dismissals":{"$slot":"$occurrence","scribe:other":"$preserved"}},"ui_meta_revisions":{"kyllene-routine-dismissals":2}}]}"""
                }
                "profiles.configure" -> {
                    configured += call.params
                    if (configured.size == 1) """{"ok":false,"applied":{"ui_meta_conflicts":{"kyllene-routine-dismissals":1}}}"""
                    else """{"ok":true,"applied":{"ui_meta":true}}"""
                }
                else -> "{}"
            }
        }
        val api = BotsApi(gateway.start())
        assertFailsWith<RpcException> {
            api.dismissRoutineFailure(GatewayUrl.parse("https://different.example"), "scribe", jobKey, occurrence)
        }
        api.dismissRoutineFailure(url, "scribe", jobKey, occurrence)
        api.dismissRoutineFailure(url, "scribe", jobKey, occurrence)
        gateway.connection.stop()
        assertFailsWith<RpcException> { api.dismissRoutineFailure(url, "scribe", jobKey, occurrence) }

        assertEquals(3, reads)
        assertEquals(2, configured.size)
        val last = configured.last()
        assertEquals(JsonPrimitive(1), last["ui_meta_expected_revisions"]!!.jsonObject[ROUTINE_DISMISSALS_META_KEY])
        assertEquals(
            JsonObject(mapOf(slot to JsonPrimitive(occurrence), "scribe:other" to JsonPrimitive(preserved))),
            last["ui_meta"]!!.jsonObject[ROUTINE_DISMISSALS_META_KEY],
        )
    }

    @Test
    fun theAssistantsToolsetsArePinnedToExactlyThoseOn() = runTest {
        val api = api(backgroundScope) { """{"ok":true,"applied":{"toolsets":true}}""" }

        api.pinToolsets(ASSISTANT_PROFILE, ASSISTANT_TOOLSETS.toSet())

        val sent = configured.single()
        assertEquals(ASSISTANT_PROFILE, sent["name"]?.jsonPrimitive?.contentOrNull)
        assertEquals(ASSISTANT_TOOLSETS.sorted(), sent["enabled_toolsets"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertNull(sent["model"])
    }

    @Test
    fun toolsetsTheGatewayDidntSaveAreAnError() = runTest {
        val api = api(backgroundScope) { """{"ok":false,"applied":{"toolsets":false}}""" }

        assertFailsWith<RpcException> { api.pinToolsets(ASSISTANT_PROFILE, setOf("web")) }
    }

    @Test
    fun anAssistantWithNoToolsetsIsRefusedBeforeAnythingIsSent() = runTest {
        val api = api(backgroundScope) { """{"ok":true,"applied":{"toolsets":true}}""" }
        val rolledBack = mutableListOf<String>()

        assertFailsWith<IllegalArgumentException> {
            api.createAssistant(ASSISTANT_PROFILE, emptySet()) { rolledBack += it }
        }

        // Nothing went out: no profile created, no empty pin sent, and nothing to roll back.
        assertEquals(emptyList<JsonObject>(), configured)
        assertEquals(emptyList<String>(), rolledBack)
    }

    @Test
    fun anEmptyPinIsRefusedBeforeAnythingIsSent() = runTest {
        val api = api(backgroundScope) { """{"ok":true,"applied":{"toolsets":true}}""" }

        assertFailsWith<IllegalArgumentException> { api.pinToolsets(ASSISTANT_PROFILE, emptySet()) }

        assertEquals(emptyList<JsonObject>(), configured)
    }

    @Test
    fun aPinTheGatewayDidntConfirmIsAnError() = runTest {
        val api = api(backgroundScope) { """{"ok":true}""" }

        assertFailsWith<RpcException> { api.pinToolsets(ASSISTANT_PROFILE, setOf("web")) }
    }

    @Test
    fun aBotMadeButNotPinnedIsRolledBack() = runTest {
        val gateway = FakeGateway(backgroundScope, reconnects = false)
        gateway.answer = { call ->
            when (call.method) {
                "profiles.list" -> """{"profiles":[{"name":"assistant"}]}"""
                // The pin the setup ends with is the one the gateway refuses.
                "profiles.configure" -> """{"ok":true,"applied":{"toolsets":false}}"""
                else -> """{"ok":true}"""
            }
        }
        val api = BotsApi(gateway.start())
        val rolledBack = mutableListOf<String>()

        assertFailsWith<RpcException> {
            api.createAssistant(ASSISTANT_PROFILE, ASSISTANT_TOOLSETS.toSet()) { rolledBack += it }
        }

        assertEquals(listOf(ASSISTANT_PROFILE), rolledBack)
    }

    @Test
    fun aBotMadeWithAnUnconfirmedPinIsRolledBack() = runTest {
        val gateway = FakeGateway(backgroundScope, reconnects = false)
        gateway.answer = { call ->
            when (call.method) {
                "profiles.list" -> """{"profiles":[{"name":"assistant"}]}"""
                // The pin's reply says nothing about toolsets: that is not a save.
                "profiles.configure" -> """{"ok":true}"""
                else -> """{"ok":true}"""
            }
        }
        val api = BotsApi(gateway.start())
        val rolledBack = mutableListOf<String>()

        assertFailsWith<RpcException> {
            api.createAssistant(ASSISTANT_PROFILE, ASSISTANT_TOOLSETS.toSet()) { rolledBack += it }
        }

        assertEquals(listOf(ASSISTANT_PROFILE), rolledBack)
    }

    @Test
    fun aBotMadeAndPinnedIsNotRolledBack() = runTest {
        val gateway = FakeGateway(backgroundScope, reconnects = false)
        gateway.answer = { call ->
            when (call.method) {
                "profiles.list" -> """{"profiles":[{"name":"assistant"}]}"""
                else -> """{"ok":true,"applied":{"toolsets":true}}"""
            }
        }
        val api = BotsApi(gateway.start())
        val rolledBack = mutableListOf<String>()

        api.createAssistant(ASSISTANT_PROFILE, ASSISTANT_TOOLSETS.toSet()) { rolledBack += it }

        assertEquals(emptyList<String>(), rolledBack)
    }

    @Test
    fun anAssistantCreateDroppedOnceIsRetriedTransparently() = runTest {
        val gateway = FakeGateway(backgroundScope)
        gateway.ready = { FakeGateway.QUIET_READY }
        val created = mutableListOf<String>()
        val rolledBack = mutableListOf<String>()
        gateway.answer = { call ->
            when (call.method) {
                "profiles.create" -> {
                    val name = call.param("name").orEmpty()
                    if (created.isEmpty()) {
                        // The gateway got the create; the socket dies before its reply reaches the phone.
                        created += name
                        call.socket.serverClose(null, "Connection reset")
                        null
                    } else {
                        """{"ok":true}"""
                    }
                }
                "profiles.list" -> """{"profiles":[{"name":"assistant"}]}"""
                "profiles.configure" -> """{"ok":true,"applied":{"toolsets":true}}"""
                else -> """{"ok":true}"""
            }
        }
        val api = BotsApi(gateway.start())

        val made = api.createAssistant(ASSISTANT_PROFILE, ASSISTANT_TOOLSETS.toSet()) { rolledBack += it }

        assertEquals(BotCreated(ASSISTANT_PROFILE, readyToChat = true, problem = null), made)
        assertEquals(2, gateway.sent("profiles.create").size)
        assertEquals(emptyList<String>(), rolledBack)
    }

    @Test
    fun anAssistantCreatedBeforeTheDropIsAdoptedNotFailed() = runTest {
        val gateway = FakeGateway(backgroundScope)
        gateway.ready = { FakeGateway.QUIET_READY }
        val existing = mutableSetOf<String>()
        val rolledBack = mutableListOf<String>()
        gateway.answer = { call ->
            when (call.method) {
                "profiles.create" -> {
                    val name = call.param("name").orEmpty()
                    if (existing.add(name)) {
                        // Created server-side, then the socket drops: the retry sees "already exists".
                        call.socket.serverClose(null, "Connection reset")
                        null
                    } else {
                        call.error(4062, "Profile already exists")
                    }
                }
                "profiles.list" -> """{"profiles":[{"name":"assistant"}]}"""
                "profiles.configure" -> """{"ok":true,"applied":{"toolsets":true}}"""
                else -> """{"ok":true}"""
            }
        }
        val api = BotsApi(gateway.start())

        val made = api.createAssistant(ASSISTANT_PROFILE, ASSISTANT_TOOLSETS.toSet()) { rolledBack += it }

        // The half-made profile is adopted, not failed: one create tried again, the pin landed, no rollback.
        assertEquals(2, gateway.sent("profiles.create").size)
        assertEquals(1, gateway.sent("profiles.configure").size)
        assertEquals(BotCreated(ASSISTANT_PROFILE, readyToChat = true, problem = null), made)
        assertEquals(emptyList<String>(), rolledBack)
    }
}
