package dev.hermeskotlin.android.automation

import android.app.Application
import dev.hermeskotlin.android.automation.tasker.TaskerAction
import dev.hermeskotlin.android.automation.tasker.TaskerContract
import dev.hermeskotlin.android.automation.tasker.TaskerHosts
import dev.hermeskotlin.android.automation.tasker.taskerVariables
import dev.hermeskotlin.core.automation.AutomationExit
import dev.hermeskotlin.core.automation.AutomationResult
import dev.hermeskotlin.core.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class AutomationEntryTest {
    private val context = RuntimeEnvironment.getApplication()

    /** Package → signing certificate, as installed now. */
    private val installed = mutableMapOf("net.dinglisch.android.taskerm" to "tasker-cert", "com.example.other" to "other-cert")
    private fun hosts() = TaskerHosts(context) { installed[it] }

    @Test
    fun everyWayInIsOffUntilItsSwitchIsOn() {
        assertTrue(automationEntryStates(AppSettings()).values.none { it })
        val on = automationEntryStates(AppSettings(automationAskBar = true, automationTasker = true))
        assertEquals(true, on[AutomationEntry.AskBar])
        assertEquals(true, on[AutomationEntry.Tasker])
        assertEquals(false, on[AutomationEntry.HeadsetButton])
        assertEquals(false, on[AutomationEntry.SelectionMenu])
    }

    @Test
    fun theAskBarListensOnlyWhenToldVoice() {
        assertEquals(AskBarRequest("", listen = false), askBarRequest(null, null))
        assertEquals(AskBarRequest("Remind me", listen = true), askBarRequest(" Voice ", "Remind me"))
        // A typo opens a bar to type in, not a listening microphone.
        assertFalse(askBarRequest("voic", "x").listen)
        assertEquals("", askBarRequest("text", "   ").text)
    }

    @Test
    fun anApprovedHostsTokenIsTheOnlyOneThatCounts() {
        val hosts = hosts()
        assertNull(hosts.hostForToken(""))
        val token = hosts.approve("net.dinglisch.android.taskerm")!!
        assertEquals("net.dinglisch.android.taskerm", hosts.hostForToken(token))
        assertEquals(token, hosts.tokenFor("net.dinglisch.android.taskerm"))
        assertNull(hosts.hostForToken("0".repeat(64)))
        assertNull(hosts.tokenFor("com.example.other"))
    }

    @Test
    fun aHostReinstalledByAnotherSignerHasToBeApprovedAgain() {
        val hosts = hosts()
        val token = hosts.approve("net.dinglisch.android.taskerm")!!
        installed["net.dinglisch.android.taskerm"] = "someone-else"
        assertNull(hosts.hostForToken(token))
        assertFalse(hosts.isApproved("net.dinglisch.android.taskerm"))
    }

    @Test
    fun approvingAgainEndsTheOldTokenAndTurningOffForgetsEveryHost() {
        val hosts = hosts()
        val first = hosts.approve("net.dinglisch.android.taskerm")!!
        val second = hosts.approve("net.dinglisch.android.taskerm")!!
        assertNotEquals(first, second)
        assertNull(hosts.hostForToken(first))
        hosts.forgetAll()
        assertNull(hosts.hostForToken(second))
        assertNull(hosts().approve("not.installed"))
    }

    @Test
    fun theActionsSettingsSurviveTheHostsBundle() {
        val action = TaskerAction("Summarise %SMSRB", "work", "stored-1", 120, speak = true, token = "t")
        val bundle = action.toBundle()
        assertEquals(action, TaskerAction.from(bundle))
        // Tasker fills in its variables in the prompt, profile and chat before each fire.
        assertEquals(
            "${TaskerAction.KEY_PROMPT} ${TaskerAction.KEY_PROFILE} ${TaskerAction.KEY_CHAT}",
            bundle.getString(TaskerContract.BUNDLE_VARIABLE_REPLACE_KEYS),
        )
        assertEquals(TaskerAction(), TaskerAction.from(null))
    }

    @Test
    fun anUnsetTaskerVariableIsNoProfileOrChat() {
        val prompt = TaskerAction("Hi", profile = "%profile", chatId = "%hermes_chat_id", timeoutSeconds = 1).toPrompt()
        assertNull(prompt.profile)
        assertNull(prompt.chatId)
        // The wait is kept within its bounds.
        assertEquals(TaskerAction.MIN_TIMEOUT_S * 1000L, prompt.timeoutMs)
        assertEquals("work", TaskerAction("Hi", profile = " work ").toPrompt().profile)
    }

    @Test
    fun theHostWaitsForTheReplyAndALittleMoreAtMostAnHour() {
        assertEquals(80_000, TaskerAction.requestedTimeoutMs(60))
        // The longest wait asked for is the action's own longest, well within a host's hour.
        assertEquals((TaskerAction.MAX_TIMEOUT_S + 20) * 1000, TaskerAction.requestedTimeoutMs(TaskerAction.MAX_TIMEOUT_S * 10))
        assertTrue(TaskerAction.requestedTimeoutMs(Int.MAX_VALUE / 1000) <= TaskerContract.MAX_TIMEOUT_MS)
    }

    @Test
    fun theBlurbIsTheShortPrompt() {
        assertEquals("What's on today?", TaskerAction("What's on\ntoday?").blurb())
        assertTrue(TaskerAction("x".repeat(200)).blurb().endsWith("…"))
    }

    @Test
    fun theReplyGoesBackAsLocalVariables() {
        val vars = taskerVariables(AutomationResult(AutomationExit.TimedOut, "Not yet", "stored-1"))
        assertEquals("Not yet", vars.getString("%hermes_result"))
        assertEquals("2", vars.getString("%hermes_exit_code"))
        assertEquals("stored-1", vars.getString("%hermes_chat_id"))
        assertNotNull(taskerVariables(AutomationResult(AutomationExit.Ok, "Yes")).getString("%hermes_chat_id"))
    }
}
