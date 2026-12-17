package dev.hermeskotlin.core.admin

import dev.hermeskotlin.core.gateway.GatewayUrl
import dev.hermeskotlin.core.network.ApiResult
import dev.hermeskotlin.core.network.createHttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Webhook subscriptions against a fake gateway: the routes, the bodies sent, a test post and a new secret. */
class WebhooksApiTest {
    private val url = GatewayUrl.parse("https://hermes.example.ts.net")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    private class Seen(val method: HttpMethod, val path: String, val query: String, val body: String)

    private fun fake(seen: MutableList<Seen>, answer: MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) =
        createHttpClient(MockEngine { request ->
            seen += Seen(request.method, request.url.encodedPath, request.url.encodedQuery, request.body.toByteArray().decodeToString())
            answer(request)
        })

    private fun Seen.json(): JsonObject = Json.parseToJsonElement(body).jsonObject

    @Test
    fun webhooksListReadsThePlatformAndItsSubscriptions() = runTest {
        val seen = mutableListOf<Seen>()
        val api = WebhooksApi(fake(seen) {
            respond(
                """{"enabled":true,"base_url":"http://h:8644","subscriptions":[{"name":"gh","description":"","events":["push"],"deliver":"log",
                   "deliver_only":false,"prompt":"Summarise","script":"","skills":[],"created_at":null,"url":"http://h:8644/webhooks/gh",
                   "signature":"github","secret_set":true,"enabled":false}]}""",
                HttpStatusCode.OK, json,
            )
        })

        val list = assertIs<ApiResult.Success<WebhookList>>(api.list(url, "work")).value

        assertTrue(list.enabled)
        val sub = list.subscriptions.single()
        assertEquals("gh", sub.name)
        assertEquals("github", sub.signature)
        assertFalse(sub.enabled)
        assertNull(sub.secret)
        assertEquals("/api/webhooks", seen.single().path)
        assertEquals("profile=work", seen.single().query)
    }

    @Test
    fun aNewWebhookIsNormalizedAndLeavesTheSignatureToTheGatewayUnlessPicked() = runTest {
        val seen = mutableListOf<Seen>()
        val api = WebhooksApi(fake(seen) { respond("""{"name":"home-alarm","secret":"s3cr3t","url":"u"}""", HttpStatusCode.OK, json) })
        val draft = WebhookDraft(name = " Home Alarm ", prompt = " Tell me ", events = listOf("a", " ", "b "), deliver = "")

        assertTrue(draft.nameValid)
        val made = assertIs<ApiResult.Success<WebhookSubscription>>(api.create(url, null, draft)).value

        assertEquals("s3cr3t", made.secret)
        val body = seen.single().json()
        assertEquals("home-alarm", body["name"]!!.jsonPrimitive.content)
        assertEquals("Tell me", body["prompt"]!!.jsonPrimitive.content)
        assertEquals(listOf("a", "b"), body["events"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals("log", body["deliver"]!!.jsonPrimitive.content)
        assertFalse("signature" in body)
        assertFalse("secret" in body)
        assertFalse(WebhookDraft(name = "-bad").nameValid)
        assertFalse(WebhookDraft(name = "a/b").nameValid)
    }

    @Test
    fun rotatingASecretSendsTheSubscriptionAgainWithoutASecret() = runTest {
        val seen = mutableListOf<Seen>()
        val api = WebhooksApi(fake(seen) { respond("""{"name":"gh","secret":"new"}""", HttpStatusCode.OK, json) })
        val sub = WebhookSubscription(name = "gh", prompt = "p", events = listOf("push"), skills = listOf("s"), deliver = "telegram", signature = "github")

        api.rotateSecret(url, null, sub)

        val body = seen.single().json()
        assertEquals(HttpMethod.Post, seen.single().method)
        assertEquals("github", body["signature"]!!.jsonPrimitive.content)
        assertEquals("telegram", body["deliver"]!!.jsonPrimitive.content)
        assertFalse("secret" in body)
    }

    @Test
    fun webhookToggleAndDeleteUseTheNameInThePath() = runTest {
        val seen = mutableListOf<Seen>()
        val api = WebhooksApi(fake(seen) { respond("""{"ok":true}""", HttpStatusCode.OK, json) })

        api.setEnabled(url, "p", "gh", false)
        assertIs<ApiResult.Success<Unit>>(api.delete(url, "p", "gh"))
        api.enablePlatform(url, "p")

        assertEquals(listOf(HttpMethod.Put, HttpMethod.Delete, HttpMethod.Post), seen.map { it.method })
        assertEquals(listOf("/api/webhooks/gh/enabled", "/api/webhooks/gh", "/api/webhooks/enable"), seen.map { it.path })
        assertFalse(seen[0].json()["enabled"]!!.jsonPrimitive.boolean)
    }

    @Test
    fun aWebhookTestGoesThroughTheCliAndReadsTheStatus() {
        assertEquals(listOf("webhook", "test", "gh"), WebhooksApi.testArgv("gh", "  "))
        assertEquals(listOf("webhook", "test", "gh", "--payload", "{\"a\":1}"), WebhooksApi.testArgv("gh", "{\"a\":1}"))
        assertEquals(202, WebhooksApi.testStatus("  Sending test POST to http://h/webhooks/gh\n  Response (202): {\"ok\":true}"))
        assertNull(WebhooksApi.testStatus("  Error: refused"))
    }
}
