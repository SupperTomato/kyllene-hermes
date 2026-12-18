package dev.hermeskotlin.core.phonecontrol4

import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.phone.access.PhoneApprovalGrants
import dev.hermeskotlin.core.phone.access.PhoneDataGuard
import dev.hermeskotlin.core.phone.enabledPhoneTools
import dev.hermeskotlin.core.phone.requiresPhoneToolPermission
import dev.hermeskotlin.core.phone.tools3.PhoneTools3
import dev.hermeskotlin.core.settings.*
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.addJsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PhoneControl4LogicTest {

    // ---- Defaults and the tool's place among the phone tools ----

    @Test
    fun everythingIsOffByDefault() {
        val settings = AppSettings()
        assertFalse(settings.phoneControl4.accessibility)
        assertFalse(settings.phoneControl4.shizuku)
        assertFalse(settings.phoneControl4.screenshots)
        assertTrue(settings.phoneControl4.blockedApps.isEmpty())
        assertEquals(10, settings.phoneControl4.minutes)
        assertFalse(PhoneTool.Control in settings.enabledPhoneTools())
    }

    @Test
    fun controlAsksEveryTimeAndNeedsItsOwnGrant() {
        assertTrue(PhoneTool.Control in PhoneTools3.TOOLS)
        assertTrue(PhoneTools3.confirms(PhoneTool.Control))
        assertTrue(PhoneTools3.alwaysAsks(PhoneTool.Control))
        assertTrue(PhoneApprovalGrants.alwaysAsks(PhoneTool.Control))
        // "Don't ask" counts for nothing: every session asks.
        assertTrue(AppSettings(phoneToolsAsk = mapOf(PhoneTool.Control.id to false)).requiresPhoneToolPermission(PhoneTool.Control))
        val grant = PhoneTools3.GRANT_PREFIX + "control"
        assertEquals(grant, PhoneTools3.grantFor(PhoneTool.Control))
        assertEquals(PhoneTool.Control, PhoneTools3.toolForGrant(grant))
        // What it reads of the screen counts as phone data for the link guard.
        assertTrue("phone_control" in PhoneDataGuard.READS)
    }

    @Test
    fun sessionMinutesStayWithinTheChoices() {
        assertEquals(5, PhoneControl4Settings(sessionMinutes = 1).minutes)
        assertEquals(30, PhoneControl4Settings(sessionMinutes = 600).minutes)
        assertEquals(30, PhoneControl4Settings(sessionMinutes = 30).minutes)
    }

    // ---- Arguments ----

    @Test
    fun oneActionOrAListOfSteps() {
        assertEquals(listOf<ControlStep>(ControlStep.Read(DEFAULT_READ_LINES)), parsePhoneControlArgs(JsonObject(emptyMap())).steps)
        val tap = parsePhoneControlArgs(buildJsonObject { put("action", "tap"); put("x", 540); put("y", "1200.5") }).steps.single()
        assertEquals(ControlStep.Tap(540f, 1200.5f, null, long = false), tap)
        val byText = parsePhoneControlArgs(buildJsonObject { put("action", "long_press"); put("text", " Archive ") }).steps.single()
        assertEquals(ControlStep.Tap(null, null, "Archive", long = true), byText)
        val steps = parsePhoneControlArgs(
            buildJsonObject {
                putJsonArray("steps") {
                    addJsonObject { put("action", "home") }
                    addJsonObject { put("action", "scroll"); put("direction", "up") }
                    addJsonObject { put("action", "type"); put("text", "milk") }
                    addJsonObject { put("action", "wait"); put("ms", 99_999) }
                    addJsonObject { put("action", "enter") }
                }
            },
        ).steps
        assertEquals(
            listOf(
                ControlStep.Key(ControlKey.Home), ControlStep.Scroll(ControlDirection.Up, null, null), ControlStep.Type("milk"),
                ControlStep.Wait(MAX_WAIT_MS), ControlStep.Key(ControlKey.Enter),
            ),
            steps,
        )
        assertTrue(parsePhoneControlArgs(buildJsonObject { put("action", "end") }).end)
    }

    @Test
    fun badArgumentsAreToldPlainly() {
        assertFailsWith<PhoneToolException> { parsePhoneControlArgs(buildJsonObject { put("action", "tap"); put("x", 3) }) }
        assertFailsWith<PhoneToolException> { parsePhoneControlArgs(buildJsonObject { put("action", "tap"); put("x", -3); put("y", 4) }) }
        assertFailsWith<PhoneToolException> { parsePhoneControlArgs(buildJsonObject { put("action", "fly") }) }
        assertFailsWith<PhoneToolException> { parsePhoneControlArgs(buildJsonObject { put("action", "scroll"); put("direction", "sideways") }) }
        assertFailsWith<PhoneToolException> { parsePhoneControlArgs(buildJsonObject { put("action", "read"); put("limit", 0) }) }
        assertFailsWith<PhoneToolException> {
            parsePhoneControlArgs(buildJsonObject { putJsonArray("steps") { repeat(MAX_CONTROL_STEPS + 1) { addJsonObject { put("action", "back") } } } })
        }
        assertFailsWith<PhoneToolException> { parsePhoneControlArgs(buildJsonObject { putJsonArray("steps") { addJsonObject { put("action", "end") } } }) }
        assertFailsWith<PhoneToolException> { parsePhoneControlArgs(buildJsonObject { put("action", "type"); put("text", "x".repeat(MAX_TYPE_CHARS + 1)) }) }
    }

    // ---- The guard ----

    @Test
    fun lunaTheSystemAndPrivateAppsAreNeverTouched() {
        val luna = "io.github.fixture.luna.dev"
        assertEquals(ControlRefusal.Luna, PhoneControl4Guard.refusal(luna, luna, emptyList(), false))
        assertEquals(ControlRefusal.System, PhoneControl4Guard.refusal("com.android.systemui", luna, emptyList(), null))
        assertEquals(ControlRefusal.Sensitive, PhoneControl4Guard.refusal("com.fixture.mybank", luna, emptyList(), null))
        assertEquals(ControlRefusal.Sensitive, PhoneControl4Guard.refusal("com.x8bit.bitwarden", luna, emptyList(), null))
        assertEquals(ControlRefusal.Blocked, PhoneControl4Guard.refusal("org.fixture.chat", luna, listOf("org.fixture.chat"), null))
        assertEquals(ControlRefusal.Secure, PhoneControl4Guard.refusal("org.fixture.notes", luna, emptyList(), true))
        assertNull(PhoneControl4Guard.refusal("org.fixture.notes", luna, emptyList(), false))
        assertNull(PhoneControl4Guard.refusal("org.fixture.notes", luna, emptyList(), null))
    }

    @Test
    fun sendingPayingDeletingAndInstallingAskAgain() {
        val tap = ControlStep.Tap(10f, 10f, null, long = false)
        assertEquals(ControlRisk.Send, PhoneControl4Guard.risk(tap, "org.fixture.chat", "Send"))
        assertEquals(ControlRisk.Send, PhoneControl4Guard.risk(tap, "org.fixture.chat", "btnSend"))
        assertEquals(ControlRisk.Send, PhoneControl4Guard.risk(tap, "org.fixture.chat", "send_button"))
        assertEquals(ControlRisk.Send, PhoneControl4Guard.risk(tap, "org.fixture.chat", "发送"))
        assertEquals(ControlRisk.Pay, PhoneControl4Guard.risk(tap, "org.fixture.shop", "Place order"))
        assertEquals(ControlRisk.Pay, PhoneControl4Guard.risk(tap, "org.fixture.shop", "Jetzt kaufen"))
        assertEquals(ControlRisk.Pay, PhoneControl4Guard.risk(tap, "org.fixture.bank", "Send money"))
        assertEquals(ControlRisk.Delete, PhoneControl4Guard.risk(tap, "org.fixture.notes", "Delete note"))
        assertEquals(ControlRisk.Delete, PhoneControl4Guard.risk(tap, "org.fixture.notes", "Supprimer"))
        assertEquals(ControlRisk.Install, PhoneControl4Guard.risk(tap, "com.android.vending", "Open"))
        assertEquals(ControlRisk.Install, PhoneControl4Guard.risk(tap, "org.fixture.store", "Install"))
        assertEquals(ControlRisk.SystemSettings, PhoneControl4Guard.risk(tap, "com.android.settings", "Wi-Fi"))
        // A swipe in Settings only scrolls; harmless words don't ask; "sender" and "resend" aren't "send".
        assertNull(PhoneControl4Guard.risk(ControlStep.Swipe(1f, 1f, 1f, 300f, 300), "com.android.settings", "Wi-Fi"))
        assertNull(PhoneControl4Guard.risk(tap, "org.fixture.chat", "Sender name"))
        assertNull(PhoneControl4Guard.risk(tap, "org.fixture.chat", "Open the menu"))
        assertNull(PhoneControl4Guard.risk(tap, "org.fixture.chat", null))
    }

    @Test
    fun enterSendsUnlessTheFieldIsASearch() {
        val enter = ControlStep.Key(ControlKey.Enter)
        assertEquals(ControlRisk.Send, PhoneControl4Guard.risk(enter, "org.fixture.chat", null, "Message"))
        assertEquals(ControlRisk.Send, PhoneControl4Guard.risk(enter, "org.fixture.chat", null, null))
        assertNull(PhoneControl4Guard.risk(enter, "org.fixture.browser", null, "Search or type URL"))
        assertNull(PhoneControl4Guard.risk(enter, "org.fixture.maps", null, "search_src_text"))
        assertNull(PhoneControl4Guard.risk(ControlStep.Key(ControlKey.Back), "org.fixture.chat", null, "Message"))
        assertNull(PhoneControl4Guard.risk(ControlStep.Type("hello"), "org.fixture.chat", "Send", "Message"))
    }

    // ---- Sessions ----

    @Test
    fun aSessionIsForOneChatAndEndsWhenItsTimeIsUp() {
        var now = 1_000L
        val sessions = PhoneControl4Sessions { now }
        assertNull(sessions.current("chat-a"))
        val s = sessions.start("chat-a", ControlWay.Accessibility, 5)
        assertEquals(s, sessions.current("chat-a"))
        // Another chat never uses it.
        assertNull(sessions.current("chat-b"))
        sessions.stepped(s)
        assertEquals(1, sessions.active.value?.steps)
        now += 5 * 60_000L - 1
        assertNotNull(sessions.current("chat-a"))
        now += 1
        assertNull(sessions.current("chat-a"))
        assertNull(sessions.active.value)
        assertEquals(ControlEnd.TimeUp, sessions.ended.value)
    }

    @Test
    fun stopAndAnotherChatEndTheSession() {
        val sessions = PhoneControl4Sessions { 0L }
        val a = sessions.start("chat-a", ControlWay.Shizuku, 10)
        sessions.start("chat-b", ControlWay.Shizuku, 10)
        assertEquals("chat-b", sessions.active.value?.chat)
        // An old session's end can't end the new one.
        sessions.end(ControlEnd.Locked, onlyId = a.id)
        assertNotNull(sessions.active.value)
        sessions.end(ControlEnd.Stopped)
        assertNull(sessions.active.value)
        assertEquals(ControlEnd.Stopped, sessions.ended.value)
        assertEquals(0, sessions.remainingMs())
    }

    // ---- The screen as the agent reads it ----

    @Test
    fun linesSayWhereThingsAreAndMaskCodes() {
        val nodes = listOf(
            node("Your code is", 0, 0, 1080, 100),
            node("482913", 0, 100, 1080, 200),
            node("Send", 900, 2000, 1080, 2100, clickable = true),
            ControlNode(null, null, "android.widget.EditText", null, "org.fixture.chat", ControlBounds(0, 2000, 900, 2100), editable = true, focused = true, hint = "Message"),
            node("Send", 900, 2000, 1080, 2100, clickable = true),
        )
        val (lines, cut) = PhoneControl4Screen.lines(nodes, 10)
        assertFalse(cut)
        assertEquals(
            listOf(
                "540,50 TextView \"Your code is\"",
                "540,150 TextView \"••••••\"",
                "990,2050 TextView \"Send\" [tap]",
                "450,2050 EditText (hint \"Message\") [type, focused]",
            ),
            lines,
        )
        assertTrue(PhoneControl4Screen.lines(nodes, 2).second)
    }

    @Test
    fun theThingUnderAFingerAndByItsText() {
        val row = node(null, 0, 0, 1080, 200, clickable = true)
        val label = node("Pay now", 20, 20, 400, 180)
        val nodes = listOf(node("Page", 0, 0, 1080, 2400), row, label)
        assertEquals(row, PhoneControl4Screen.nodeAt(nodes, 100f, 100f))
        assertEquals("Pay now", PhoneControl4Screen.labelAt(nodes, 100f, 100f))
        assertEquals(ControlRisk.Pay, PhoneControl4Guard.risk(ControlStep.Tap(100f, 100f, null, false), "org.fixture.shop", PhoneControl4Screen.labelAt(nodes, 100f, 100f)))
        assertEquals(label, PhoneControl4Screen.findByText(nodes, "pay now"))
        assertEquals(label, PhoneControl4Screen.findByText(nodes, "Pay"))
        assertNull(PhoneControl4Screen.findByText(nodes, "Refund"))
    }

    @Test
    fun shizukusUiDumpIsReadWithoutPasswordFields() {
        val xml = """<?xml version='1.0' encoding='UTF-8' standalone='yes' ?><hierarchy rotation="0">""" +
            """<node index="0" text="" resource-id="" class="android.widget.FrameLayout" package="org.fixture.app" content-desc="" clickable="false" password="false" bounds="[0,0][1080,2400]">""" +
            """<node index="0" text="Sign in &amp; go" resource-id="org.fixture.app:id/title" class="android.widget.TextView" package="org.fixture.app" content-desc="" clickable="false" password="false" bounds="[0,100][1080,200]" />""" +
            """<node index="1" text="" resource-id="" class="android.widget.LinearLayout" package="org.fixture.app" content-desc="" clickable="false" password="true" bounds="[0,200][1080,400]">""" +
            """<node index="0" text="hunter2" resource-id="" class="android.widget.EditText" package="org.fixture.app" content-desc="" password="false" bounds="[0,200][1080,300]" />""" +
            """</node>""" +
            """<node index="2" text="Next" resource-id="" class="android.widget.Button" package="org.fixture.app" content-desc="" clickable="true" focused="false" password="false" bounds="[800,2200][1080,2300]" />""" +
            """<node index="3" text="" resource-id="" class="android.widget.EditText" package="org.fixture.app" content-desc="" clickable="true" focused="true" password="false" hint="Name" bounds="[0,500][1080,600]" />""" +
            """</node></hierarchy>"""
        val nodes = PhoneControl4UiXml.parse(xml)
        assertEquals(listOf(null, "Sign in & go", "Next", null), nodes.map { it.text })
        assertTrue(nodes.none { it.text == "hunter2" })
        assertEquals(ControlBounds(800, 2200, 1080, 2300), nodes[2].bounds)
        assertTrue(nodes[2].clickable)
        assertEquals("Name", PhoneControl4Screen.focusedField(nodes)?.hint)
        assertEquals("org.fixture.app", nodes.first().app)
        // A broken dump gives what it could read, never an exception.
        assertEquals(1, PhoneControl4UiXml.parse("""<node text="a" bounds="[0,0][1,1]"><node text="b" bounds="[0,0"""").size)
        assertEquals("<é😀>", PhoneControl4UiXml.unescape("&lt;&#233;&#x1F600;&gt;"))
    }

    // ---- Shizuku's commands ----

    @Test
    fun shizukuRunsOnlyTheseCommands() {
        assertEquals(listOf("input", "tap", "540", "1200"), PhoneControl4Shell.tap(540.7f, 1200f))
        assertEquals(listOf("input", "text", "milk%sand%seggs"), PhoneControl4Shell.text("milk and eggs"))
        assertFailsWith<PhoneToolException> { PhoneControl4Shell.text("café") }
        assertFailsWith<PhoneToolException> { PhoneControl4Shell.text("two\nlines") }
        for (argv in listOf(
            PhoneControl4Shell.tap(1f, 2f), PhoneControl4Shell.longPress(1f, 2f), PhoneControl4Shell.swipe(1f, 2f, 3f, 4f, 300),
            PhoneControl4Shell.key(ControlKey.Back), PhoneControl4Shell.key(ControlKey.Notifications), PhoneControl4Shell.wake(),
            PhoneControl4Shell.text("hello world"), PhoneControl4Shell.scroll(ControlDirection.Down, null, 1080, 2400),
        )) assertTrue(PhoneControl4Shell.allowed(argv), argv.toString())
        for (argv in listOf(
            listOf("sh", "-c", "input tap 1 2"), listOf("input", "tap", "1"), listOf("input", "tap", "1", "-2"),
            listOf("input", "keyevent", "26"), listOf("input", "text", "a b"), listOf("am", "start", "x"),
            listOf("cmd", "package", "uninstall", "x"), listOf("/system/bin/input", "tap", "1", "2"), emptyList(),
            listOf("input", "swipe", "1", "2", "3", "4", "999999"),
        )) assertFalse(PhoneControl4Shell.allowed(argv), argv.toString())
    }

    @Test
    fun theFocusedWindowsSecureFlagIsReadFromDumpsys() {
        val dump = """
            WINDOW MANAGER WINDOWS (dumpsys window windows)
              Window #3 Window{aa11 u0 org.fixture.notes/org.fixture.notes.Main}:
                mDisplayId=0 rootTaskId=12
                mAttrs={(0,0)(fillxfill) sim={adjust=resize} ty=BASE_APPLICATION fmt=TRANSPARENT
                  fl=LAYOUT_IN_SCREEN LAYOUT_INSET_DECOR SECURE SPLIT_TOUCH HARDWARE_ACCELERATED
                  pfl=NO_MOVE_ANIMATION
              Window #2 Window{bb22 u0 org.fixture.chat/org.fixture.chat.Home}:
                mAttrs={(0,0)(fillxfill) ty=BASE_APPLICATION fl=LAYOUT_IN_SCREEN SPLIT_TOUCH pfl=X
            mCurrentFocus=Window{aa11 u0 org.fixture.notes/org.fixture.notes.Main}
        """.trimIndent()
        assertEquals("org.fixture.notes" to true, PhoneControl4Shell.focusedWindow(dump))
        assertEquals("org.fixture.chat" to false, PhoneControl4Shell.focusedWindow(dump.replace("mCurrentFocus=Window{aa11 u0 org.fixture.notes/org.fixture.notes.Main}", "mCurrentFocus=Window{bb22 u0 org.fixture.chat/org.fixture.chat.Home}")))
        assertEquals(null to null, PhoneControl4Shell.focusedWindow("nothing here"))
    }

    private fun node(text: String?, l: Int, t: Int, r: Int, b: Int, clickable: Boolean = false) =
        ControlNode(text, null, "android.widget.TextView", null, "org.fixture.app", ControlBounds(l, t, r, b), clickable = clickable)

    @Test
    fun aRequestIsAKnownShape() {
        assertIs<ControlStep.Screenshot>(parsePhoneControlArgs(buildJsonObject { put("action", "screenshot") }).steps.single())
        assertFalse(ControlStep.Screenshot.acts)
        assertTrue(ControlStep.Key(ControlKey.Back).acts)
    }
}
