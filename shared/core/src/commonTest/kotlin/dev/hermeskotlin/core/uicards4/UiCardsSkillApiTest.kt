package dev.hermeskotlin.core.uicards4

import dev.hermeskotlin.core.gateway.*
import dev.hermeskotlin.core.network.createHttpClient
import io.ktor.client.engine.mock.*
import io.ktor.http.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

class UiCardsSkillApiTest {
    @Test fun createsAndTogglesTheSkillInTheChosenProfile() = runTest {
        var enabled: Boolean? = null
        var installs = 0
        val json = headersOf(HttpHeaders.ContentType, "application/json")
        val client = createHttpClient(MockEngine { request ->
            assertEquals("worker", request.url.parameters["profile"])
            when (request.method) {
                HttpMethod.Post -> {
                    assertEquals("/api/skills", request.url.encodedPath)
                    val body = Json.parseToJsonElement(request.body.toByteArray().decodeToString()) as JsonObject
                    assertEquals(UiCardsSkill.NAME, body["name"]?.jsonPrimitive?.content)
                    assertEquals(UiCardsSkill.CONTENT, body["content"]?.jsonPrimitive?.content)
                    enabled = true
                    installs++
                    respond("{}", headers = json)
                }
                HttpMethod.Put -> {
                    assertEquals("/api/skills/toggle", request.url.encodedPath)
                    val body = Json.parseToJsonElement(request.body.toByteArray().decodeToString()) as JsonObject
                    enabled = body["enabled"]?.jsonPrimitive?.boolean
                    respond("{}", headers = json)
                }
                else -> {
                    val state = enabled
                    val list = if (state == null) "[]" else """[{"name":"${UiCardsSkill.NAME}","enabled":$state}]"""
                    respond(list, headers = json)
                }
            }
        })
        try {
            val api = UiCardsSkillApi(client)
            val gateway = GatewayUrl.parse("https://fixture.example")
            assertEquals(UiCardsSkillState.Missing, api.state(gateway, "worker"))
            assertEquals(UiCardsSkillState.Installed, api.install(gateway, "worker"))
            assertEquals(UiCardsSkillState.Installed, api.install(gateway, "worker"))
            assertEquals(1, installs)
            assertEquals(UiCardsSkillState.Disabled, api.setEnabled(gateway, "worker", false))
            assertEquals(UiCardsSkillState.Installed, api.setEnabled(gateway, "worker", true))
        } finally { client.close() }
    }
}
