package dev.hermeskotlin.core.phonecontrol4

import dev.hermeskotlin.core.phone.PhoneToolException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PhoneControl4RunnerTest {
    private class FakeBackend(var screen: ControlScreenState) : ControlBackend {
        override val way = ControlWay.Accessibility
        override val replaces = true
        val did = mutableListOf<String>()
        var under: String? = null

        override suspend fun screen() = screen
        override suspend fun appAt(screen: ControlScreenState, x: Float, y: Float): String? = under ?: screen.app
        override suspend fun tap(x: Float, y: Float, long: Boolean) = true.also { did += "tap ${x.toInt()},${y.toInt()}" }
        override suspend fun swipe(x: Float, y: Float, x2: Float, y2: Float, ms: Int) = true.also { did += "swipe" }
        override suspend fun scroll(direction: ControlDirection, x: Float?, y: Float?, screen: ControlScreenState) = true.also { did += "scroll ${direction.wire}" }
        override suspend fun type(text: String) = true.also { did += "type $text" }
        override suspend fun key(key: ControlKey) = true.also { did += key.wire }
        override suspend fun wake() { did += "wake" }
        override suspend fun screenshot(): Pair<String, Float> = "/uploads/screen.jpg" to 0.5f
    }

    private class FakeHost(val backend: FakeBackend) : ControlHost {
        var settings = PhoneControl4Settings(accessibility = true)
        var locked = false
        var allowSession = true
        var allowRisk = true
        val asked = mutableListOf<String>()
        override fun backend(): ControlBackend = backend
        override fun settings() = settings
        override val lunaApp = "io.github.fixture.luna.dev"
        override fun locked() = locked
        override suspend fun askSession(minutes: Int, way: ControlWay) {
            asked += "session $minutes"
            if (!allowSession) throw PhoneToolException("The user said no on the phone.")
        }
        override suspend fun askRisk(risk: ControlRisk, what: String, app: String?) {
            asked += "${risk.name}: $what"
            if (!allowRisk) throw PhoneToolException("The user said no on the phone.")
        }
    }

    private val chatScreen = ControlScreenState(
        app = "org.fixture.chat",
        nodes = listOf(
            ControlNode("Hello there", null, "android.widget.TextView", null, "org.fixture.chat", ControlBounds(0, 100, 1080, 200)),
            ControlNode(null, null, "android.widget.EditText", "org.fixture.chat:id/compose", "org.fixture.chat", ControlBounds(0, 2000, 900, 2100), editable = true, focused = true, hint = "Message"),
            ControlNode("Send", null, "android.widget.ImageButton", null, "org.fixture.chat", ControlBounds(900, 2000, 1080, 2100), clickable = true),
        ),
        secure = false,
    )

    private var now = 0L
    private val sessions = PhoneControl4Sessions { now }

    private fun args(vararg steps: Pair<String, Map<String, Any>>): JsonObject = buildJsonObject {
        putJsonArray("steps") {
            for ((action, extra) in steps) addJsonObject {
                put("action", action)
                for ((k, v) in extra) when (v) {
                    is Number -> put(k, v)
                    else -> put(k, v.toString())
                }
            }
        }
    }

    @Test
    fun theFirstCallAsksForASessionThenStepsRunWithoutAsking() = runTest {
        val backend = FakeBackend(chatScreen)
        val host = FakeHost(backend)
        val runner = PhoneControl4Runner(host, sessions)
        val read = runner.run(buildJsonObject { put("action", "read") }, "chat-a")
        assertEquals(listOf("session 10"), host.asked)
        assertEquals("org.fixture.chat", read["app"]!!.jsonPrimitive.content)
        assertTrue(read["lines"]!!.jsonArray.any { "Hello there" in it.jsonPrimitive.content })
        runner.run(args("tap" to mapOf("x" to 10, "y" to 150), "type" to mapOf("text" to "on my way")), "chat-a")
        assertEquals(listOf("session 10"), host.asked)
        assertEquals(listOf("tap 10,150", "type on my way"), backend.did)
        assertEquals(3, sessions.active.value?.steps)
        // Another chat asks for its own.
        runner.run(buildJsonObject { put("action", "back") }, "chat-b")
        assertEquals(listOf("session 10", "session 10"), host.asked)
    }

    @Test
    fun noSessionNoSteps() = runTest {
        val backend = FakeBackend(chatScreen)
        val host = FakeHost(backend).apply { allowSession = false }
        assertFailsWith<PhoneToolException> { PhoneControl4Runner(host, sessions).run(buildJsonObject { put("action", "home") }, "chat-a") }
        assertTrue(backend.did.isEmpty())
        assertNull(sessions.active.value)
    }

    @Test
    fun sendAsksEachTimeAndNoStopsIt() = runTest {
        val backend = FakeBackend(chatScreen)
        val host = FakeHost(backend)
        val runner = PhoneControl4Runner(host, sessions)
        runner.run(buildJsonObject { put("action", "tap"); put("text", "Send") }, "chat-a")
        runner.run(buildJsonObject { put("action", "tap"); put("x", 990); put("y", 2050) }, "chat-a")
        assertEquals(listOf("session 10", "Send: tap \"Send\"", "Send: tap \"Send\""), host.asked)
        assertEquals(listOf("tap 990,2050", "tap 990,2050"), backend.did)
        host.allowRisk = false
        // Enter in a chat's field sends too.
        val result = runner.run(args("type" to mapOf("text" to "hi"), "enter" to emptyMap()), "chat-a")
        assertEquals(listOf("tap 990,2050", "tap 990,2050", "type hi"), backend.did)
        assertNotNull(result["stopped"])
        assertEquals(2, result["steps"]!!.jsonArray.size)
    }

    @Test
    fun aLockEndsControlAndNothingRuns() = runTest {
        val backend = FakeBackend(chatScreen)
        val host = FakeHost(backend)
        val runner = PhoneControl4Runner(host, sessions)
        runner.run(buildJsonObject { put("action", "read") }, "chat-a")
        host.locked = true
        val e = assertFailsWith<PhoneToolException> { runner.run(buildJsonObject { put("action", "home") }, "chat-a") }
        assertEquals(PhoneControl4Runner.LOCKED, e.message)
        assertNull(sessions.active.value)
        assertEquals(ControlEnd.Locked, sessions.ended.value)
        assertTrue(backend.did.isEmpty())
    }

    @Test
    fun stopMidwayLeavesTheRestUndone() = runTest {
        val backend = object : ControlBackend by FakeBackend(chatScreen) {
            override suspend fun key(key: ControlKey): Boolean {
                // The user presses Stop while the first step runs.
                sessions.end(ControlEnd.Stopped)
                return true
            }
        }
        val host = object : ControlHost by FakeHost(FakeBackend(chatScreen)) {
            override fun backend(): ControlBackend = backend
        }
        val result = PhoneControl4Runner(host, sessions).run(args("home" to emptyMap(), "back" to emptyMap()), "chat-a")
        assertEquals(1, result["steps"]!!.jsonArray.size)
        assertTrue("Stop" in result["stopped"]!!.jsonPrimitive.content)
    }

    @Test
    fun privateAppsAndLunasOwnWindowsAreRefused() = runTest {
        val bank = FakeBackend(chatScreen.copy(app = "com.fixture.mybank", nodes = chatScreen.nodes.map { it.copy(app = "com.fixture.mybank") }))
        val runner = PhoneControl4Runner(FakeHost(bank), sessions)
        val read = runner.run(buildJsonObject { put("action", "read") }, "chat-a")
        assertNotNull(read["refused"])
        assertNull(read["lines"])
        assertFailsWith<PhoneToolException> { runner.run(buildJsonObject { put("action", "tap"); put("x", 5); put("y", 150) }, "chat-a") }
        // Leaving is always allowed.
        runner.run(buildJsonObject { put("action", "home") }, "chat-a")
        assertEquals(listOf("home"), bank.did)

        // A tap that would land on the shade (where Luna's own question waits) is refused, whatever app is in front.
        val chat = FakeBackend(chatScreen).apply { under = "com.android.systemui" }
        assertFailsWith<PhoneToolException> { PhoneControl4Runner(FakeHost(chat), sessions).run(buildJsonObject { put("action", "tap"); put("x", 5); put("y", 5) }, "chat-a") }
        assertTrue(chat.did.isEmpty())
    }

    @Test
    fun secureWindowsAndPasswordFieldsAreNeverTyped() = runTest {
        val secure = FakeBackend(chatScreen.copy(secure = true))
        assertFailsWith<PhoneToolException> { PhoneControl4Runner(FakeHost(secure), sessions).run(buildJsonObject { put("action", "type"); put("text", "x") }, "chat-a") }
        val password = FakeBackend(chatScreen.copy(passwordFocused = true))
        assertFailsWith<PhoneToolException> { PhoneControl4Runner(FakeHost(password), sessions).run(buildJsonObject { put("action", "type"); put("text", "x") }, "chat-a") }
        assertTrue(secure.did.isEmpty() && password.did.isEmpty())
    }

    @Test
    fun screenshotsOnlyWhenAllowed() = runTest {
        val backend = FakeBackend(chatScreen)
        val host = FakeHost(backend)
        val runner = PhoneControl4Runner(host, sessions)
        assertFailsWith<PhoneToolException> { runner.run(buildJsonObject { put("action", "screenshot") }, "chat-a") }
        host.settings = host.settings.copy(screenshots = true)
        val shot = runner.run(buildJsonObject { put("action", "screenshot") }, "chat-a")
        assertEquals("/uploads/screen.jpg", shot["path"]!!.jsonPrimitive.content)
    }

    @Test
    fun theAgentCanEndItsSession() = runTest {
        val host = FakeHost(FakeBackend(chatScreen))
        val runner = PhoneControl4Runner(host, sessions)
        runner.run(buildJsonObject { put("action", "read") }, "chat-a")
        val ended = runner.run(buildJsonObject { put("action", "end") }, "chat-a")
        assertEquals("true", ended["ended"]!!.jsonPrimitive.content)
        assertEquals(ControlEnd.Agent, sessions.ended.value)
        assertFalse(sessions.active.value != null)
        // Waiting is a step like the others and keeps the session.
        runner.run(buildJsonObject { put("action", "wait"); put("ms", 10) }, "chat-a")
        assertEquals(listOf("session 10", "session 10"), host.asked)
        assertTrue(JsonArray(emptyList()).isEmpty())
        assertNull(ended["steps"]?.jsonObject)
    }
}
