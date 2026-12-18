package dev.hermeskotlin.core.portal4

import dev.hermeskotlin.core.network.HermesJson
import dev.hermeskotlin.core.network.createHttpClient
import dev.hermeskotlin.core.rpc.GatewayEvent
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.http.content.TextContent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Portal4Test {

    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val origin = "https://portal.fixture.example"

    @Test
    fun deviceSignInStoresTheTokensOnlyInTheStore() = runTest {
        val seen = mutableListOf<String>()
        var polls = 0
        val store = InMemoryKeyValueStore()
        val signIn = PortalSignIn(createHttpClient(MockEngine { request ->
            seen += request.url.encodedPath
            val form = (request.body as? TextContent)?.text.orEmpty()
            when (request.url.encodedPath) {
                "/api/oauth/device/code" -> {
                    assertTrue(form.contains("client_id=hermes-cli"))
                    respond("""{"device_code":"dc","user_code":"ABCD-1234","verification_uri":"$origin/device","verification_uri_complete":"$origin/device?c=ABCD-1234","expires_in":600,"interval":5}""", HttpStatusCode.OK, json)
                }
                "/api/oauth/token" -> if (polls++ == 0) respond("""{"error":"authorization_pending"}""", HttpStatusCode.BadRequest, json)
                    else respond("""{"access_token":"at-1","refresh_token":"rt-1","expires_in":3600,"scope":"inference:invoke"}""", HttpStatusCode.OK, json)
                else -> respond("", HttpStatusCode.NotFound)
            }
        }), store, origin = origin, nowSeconds = { 1000 })

        assertFalse(signIn.signedIn())
        val code = signIn.startDeviceSignIn()
        assertEquals("ABCD-1234", code.userCode)
        assertEquals(PortalPoll.Pending, signIn.poll(code))
        val done = assertIs<PortalPoll.Done>(signIn.poll(code))
        assertEquals(4600, done.tokens.expiresAt)
        assertTrue(signIn.signedIn())
        assertTrue(store.get(PortalSignIn.KEY)!!.contains("at-1"))
        signIn.signOut()
        assertNull(store.get(PortalSignIn.KEY))
    }

    @Test
    fun anExpiringTokenIsRefreshedAndTheRotatedOneKept() = runTest {
        val store = InMemoryKeyValueStore()
        store.put(PortalSignIn.KEY, HermesJson.encodeToString(PortalTokens.serializer(), PortalTokens("old", "rt-old", "", expiresAt = 1050)))
        var refreshHeader: String? = null
        val signIn = PortalSignIn(createHttpClient(MockEngine { request ->
            refreshHeader = request.headers["x-nous-refresh-token"]
            respond("""{"access_token":"new","refresh_token":"rt-new","expires_in":3600}""", HttpStatusCode.OK, json)
        }), store, origin = origin, nowSeconds = { 1000 })

        assertEquals("new", signIn.accessToken())
        assertEquals("rt-old", refreshHeader)
        assertEquals("rt-new", signIn.tokens()!!.refreshToken)
    }

    @Test
    fun aRefusedRefreshSignsOut() = runTest {
        val store = InMemoryKeyValueStore()
        store.put(PortalSignIn.KEY, HermesJson.encodeToString(PortalTokens.serializer(), PortalTokens("old", "rt", "", expiresAt = 1)))
        val signIn = PortalSignIn(createHttpClient(MockEngine { respond("""{"error":"invalid_grant"}""", HttpStatusCode.BadRequest, json) }), store, origin = origin, nowSeconds = { 1000 })
        assertNull(signIn.accessToken())
        assertFalse(signIn.signedIn())
    }

    @Test
    fun cloudAgentsListOrgPickerAndSignedOut() = runTest {
        val store = InMemoryKeyValueStore()
        store.put(PortalSignIn.KEY, HermesJson.encodeToString(PortalTokens.serializer(), PortalTokens("at")))
        var auth: String? = null
        val signIn = PortalSignIn(createHttpClient(MockEngine { request ->
            auth = request.headers[HttpHeaders.Authorization]
            if (request.url.parameters["org"] == null) {
                respond("""{"error":"org_selection_required","orgs":[{"id":"o1","slug":"team","name":"Team","isPersonal":false,"role":"OWNER"}]}""", HttpStatusCode.Conflict, json)
            } else {
                respond("""{"agents":[{"id":"a1","name":"Helper","status":"running","dashboardUrl":"https://a1.fixture.example","dashboardGatewayState":"active"},
                    {"id":"a2","name":"New","status":"provisioning","dashboardUrl":null},{"name":"no id"}],"org":{"id":"o1","name":"Team"}}""", HttpStatusCode.OK, json)
            }
        }), store, origin = origin)

        val pick = assertIs<CloudAgents.PickOrg>(signIn.cloudAgents())
        assertEquals("team", pick.orgs.single().slug)
        assertEquals("Bearer at", auth)
        val listed = assertIs<CloudAgents.Listed>(signIn.cloudAgents("team"))
        assertEquals(listOf("a1", "a2"), listed.agents.map { it.id })
        assertTrue(listed.agents[0].connectable)
        assertFalse(listed.agents[1].connectable)

        signIn.signOut()
        assertEquals(CloudAgents.SignInAgain, signIn.cloudAgents())
    }

    @Test
    fun billingAndPlanParseFromTheContractShapes() {
        val billing = HermesJson.decodeFromString(
            BillingState.serializer(),
            """{"ok":true,"logged_in":true,"org_name":"Fixture Org","role":"ADMIN","is_admin":true,"can_charge":true,"balance_display":"$12.50",
               "charge_presets":["10","25"],"charge_presets_display":["$10","$25"],"card":{"brand":"visa","last4":"4242","masked":"Visa •••• 4242"},
               "auto_reload":{"enabled":true,"threshold_usd":"5","threshold_display":"$5","reload_to_usd":"20","reload_to_display":"$20"},"portal_url":"https://portal.fixture.example/billing"}""",
        )
        assertTrue(billing.loggedIn)
        assertEquals(listOf("10", "25"), billing.chargePresets)
        assertEquals("$20", billing.autoReload!!.reloadToDisplay)
        val plan = HermesJson.decodeFromString(
            SubscriptionState.serializer(),
            """{"ok":true,"logged_in":true,"current":{"tier_name":"Plus","monthly_credits":"20","credits_remaining":"$8.10","cancel_at_period_end":false},
               "tiers":[{"tier_id":"t1","name":"Plus","tier_order":1,"dollars_per_month_display":"$20","is_current":true,"is_enabled":true}]}""",
        )
        assertEquals("Plus", plan.current!!.tierName)
        assertTrue(plan.tiers.single().current)
        val logged = HermesJson.decodeFromString(BillingState.serializer(), """{"ok":true,"logged_in":false,"error":"not_logged_in"}""")
        assertFalse(logged.loggedIn)
        assertTrue(HermesJson.decodeFromString(BillingResult.serializer(), """{"ok":false,"error":"insufficient_scope"}""").needsStepUp)
    }

    @Test
    fun stepUpCodeAndPolicy() {
        val event = GatewayEvent("billing.step_up.verification", HermesJson.parseToJsonElement("""{"verification_url":"https://portal.fixture.example/d","user_code":"WXYZ"}"""), null, null)
        assertEquals(StepUpCode("https://portal.fixture.example/d", "WXYZ"), PortalGatewayApi.stepUpCode(event))
        val bad = GatewayEvent("billing.step_up.verification", HermesJson.parseToJsonElement("""{"verification_url":"javascript:x"}"""), null, null)
        assertNull(PortalGatewayApi.stepUpCode(bad))
        val deny = ConnectorPolicy.parse(HermesJson.parseToJsonElement("""{"layers":[],"effective":{"version":1,"revision":"R1","issued_at_ms":1,"mode":"deny","disabled_connectors":[],"tools":{"gmail":["send"]}}}"""))
        assertEquals("R1", deny.revision)
        assertEquals(listOf("send"), deny.disabledTools["gmail"])
        val allow = ConnectorPolicy.parse(HermesJson.parseToJsonElement("""{"effective":{"revision":"R2","mode":"allow","connectors":["gmail"],"tools":{"gmail":["read"]}}}"""))
        assertTrue(allow.disabledTools.isEmpty())
    }
}
