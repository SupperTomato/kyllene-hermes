package dev.hermeskotlin.core.uicards4

import dev.hermeskotlin.core.gateway.*
import dev.hermeskotlin.core.network.createHttpClient
import io.ktor.client.engine.mock.*
import io.ktor.http.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

class OpenUiApiTest {
    private val url = GatewayUrl.parse("https://fixture.example")
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    @Test fun loadsAndMergesStateOnTheOwningProfile() = runTest {
        var state = """{"checklist:trip":{"Rail":false}}"""
        val client = createHttpClient(MockEngine { request ->
            assertEquals("worker", request.url.parameters["profile"])
            val route = request.url.encodedPath
            when {
                route == "/api/plugins/hermes-openui/doc/trip" -> respond(buildJsonObject {
                    put("id", "trip")
                    put("source", "root = Stack([Text('Trip')])")
                }.toString(), headers = json)
                route == "/api/plugins/hermes-openui/state/trip" -> {
                    if (request.method == HttpMethod.Put) state = request.body.toByteArray().decodeToString()
                    respond(state, headers = json)
                }
                else -> error("Unexpected route $route")
            }
        })
        try {
            val api = OpenUiApi(client)
            val card = assertIs<OpenUiLoad.Ready>(api.load(url, "worker", "trip"))
            assertEquals("Trip", card.card.children(0).single().string(0))
            assertTrue(api.save(url, "worker", "trip", "form:trip", JsonPrimitive(true)))
            assertEquals(setOf("checklist:trip", "form:trip"), (Json.parseToJsonElement(state) as JsonObject).keys)
            assertEquals(OpenUiLoad.Failed, api.load(url, "worker", "../trip"))
        } finally { client.close() }
    }

    @Test fun missingAndInvalidDocumentsNeverLoadState() = runTest {
        val client = createHttpClient(MockEngine { request ->
            assertTrue(request.url.encodedPath.contains("/doc/"))
            if (request.url.encodedPath.endsWith("/missing")) respond("{}", HttpStatusCode.NotFound, json)
            else respond("""{"id":"invalid","source":"root = Stack([Unknown()])"}""", headers = json)
        })
        try {
            val api = OpenUiApi(client)
            assertEquals(OpenUiLoad.Missing, api.load(url, null, "missing"))
            assertIs<OpenUiLoad.Invalid>(api.load(url, null, "invalid"))
        } finally { client.close() }
    }
}
