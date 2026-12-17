package dev.hermeskotlin.android.automation.tasker

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import dev.hermeskotlin.core.automation.AutomationExit
import dev.hermeskotlin.core.automation.AutomationResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The reply goes back the way the host asks for it, as TaskerPlugin.Setting.signalFinish sends it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class TaskerCompletionTest {
    private val result = AutomationResult(AutomationExit.Ok, "Done", "chat-1")
    private val hostService = ComponentName("net.dinglisch.android.taskerm", "net.dinglisch.android.taskerm.ResultService")

    /** A completion intent as TaskerPlugin.Host.addCompletionIntent builds it, naming a service to call or not. */
    private fun completion(service: ComponentName?, foreground: Boolean = true): String {
        val intent = Intent("net.dinglisch.android.tasker.PLUGIN_RESULT").setPackage("net.dinglisch.android.taskerm")
        if (service != null) {
            intent.putExtra(TaskerContract.EXTRA_CALL_SERVICE_PACKAGE, service.packageName)
                .putExtra(TaskerContract.EXTRA_CALL_SERVICE, service.className)
                .putExtra(TaskerContract.EXTRA_CALL_SERVICE_FOREGROUND, foreground)
        }
        return intent.toUri(Intent.URI_INTENT_SCHEME)
    }

    @Test
    fun aHostThatNamesItsServiceGetsTheReplyThroughIt() {
        val (intent, delivery) = taskerCompletion(completion(hostService), result, sdk = 33)
        assertEquals(CompletionDelivery.ForegroundService, delivery)
        assertEquals(hostService, intent.component)
        assertEquals(TaskerContract.RESULT_OK, intent.getIntExtra(TaskerContract.EXTRA_RESULT_CODE, 0))
        assertEquals("Done", intent.getBundleExtra(TaskerContract.EXTRA_VARIABLES)?.getString(TaskerContract.VAR_RESULT))
    }

    @Test
    fun theServiceStartsInTheBackgroundWhenTheHostAsksSoOrBeforeAndroid8() {
        assertEquals(CompletionDelivery.Service, taskerCompletion(completion(hostService, foreground = false), result, sdk = 33).second)
        assertEquals(CompletionDelivery.Service, taskerCompletion(completion(hostService), result, sdk = 25).second)
    }

    @Test
    fun aHostThatNamesNoServiceGetsABroadcast() {
        val (intent, delivery) = taskerCompletion(completion(null), result, sdk = 33)
        assertEquals(CompletionDelivery.Broadcast, delivery)
        assertNull(intent.component)
        assertEquals("net.dinglisch.android.taskerm", intent.`package`)
        assertEquals("chat-1", intent.getBundleExtra(TaskerContract.EXTRA_VARIABLES)?.getString(TaskerContract.VAR_CHAT))
    }

    @Test
    fun theContractHasTaskerPluginJavasValues() {
        assertEquals(2, TaskerContract.CAPABILITY_RETURN_VARIABLES)
        assertEquals(16, TaskerContract.CAPABILITY_RELEVANT_VARIABLES)
        assertEquals(32, TaskerContract.CAPABILITY_SYNCHRONOUS)
        assertEquals(3, TaskerContract.RESULT_PENDING)
        assertEquals("net.dinglisch.android.tasker.extras.COMPLETION_INTENT", TaskerContract.EXTRA_COMPLETION_INTENT)
        assertEquals("net.dinglisch.android.tasker.EXTRA_CALL_SERVICE_FOREGROUND", TaskerContract.EXTRA_CALL_SERVICE_FOREGROUND)
    }
}
