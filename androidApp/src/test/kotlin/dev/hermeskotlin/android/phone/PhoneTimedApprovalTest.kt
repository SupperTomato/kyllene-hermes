package dev.hermeskotlin.android.phone

import android.app.Activity
import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.phone.access.PhoneApprovalGrants
import dev.hermeskotlin.core.phone.access.PhoneApprovalSpan
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.storage.InMemoryKeyValueStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Allow for a while: the tool's next changes run without asking until it ends; destructive ones always ask. */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [35], manifest = Config.NONE)
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class PhoneTimedApprovalTest {
    @After fun reset() {
        PhoneConfirmations.asking.value = emptyList()
        PhoneConfirmations.waiting.clear()
        PhoneConfirmations.inApp.value = false
        Dispatchers.resetMain()
    }

    private var now = 1_000L

    private suspend fun TestScope.fixture(): Pair<PhoneApprovalGrants, PhoneConfirmations> {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val settings = SettingsStore(InMemoryKeyValueStore(), backgroundScope)
        settings.settings.filterNotNull().first()
        settings.update {
            it.copy(phoneTools = true, phoneToolsOn = PhoneTool.entries.map { tool -> tool.id },
                phoneToolsAsk = PhoneTool.entries.associate { tool -> tool.id to true })
        }
        PhoneConfirmations.inApp.value = true
        val grants = PhoneApprovalGrants(InMemoryKeyValueStore(), backgroundScope) { now }
        grants.loaded.first { it }
        return grants to PhoneConfirmations(org.robolectric.RuntimeEnvironment.getApplication(), settings, grants)
    }

    private fun activity(): Activity = org.robolectric.Robolectric.buildActivity(Activity::class.java).setup().get()

    @Test fun allowForTenMinutesSkipsTheNextQuestionsUntilItEnds() = runTest {
        val (grants, confirmations) = fixture()
        var runs = 0
        val first = async { confirmations.confirm(PhoneTool.Alarms, "Set an alarm") { runs++ } }
        runCurrent()
        val question = PhoneConfirmations.asking.value.single()
        assertTrue(question.timed)
        assertTrue(PhoneConfirmations.allow(question.key, activity(), PhoneApprovalSpan.TenMinutes))
        first.await()
        assertTrue(grants.allows(PhoneTool.Alarms))
        // The next one runs without a question.
        confirmations.confirm(PhoneTool.Alarms, "Set another") { runs++ }
        assertEquals(2, runs)
        assertTrue(PhoneConfirmations.asking.value.isEmpty())
        // Another tool still asks.
        val other = async { runCatching { confirmations.confirm(PhoneTool.Clipboard, "Copy") { runs++ } } }
        runCurrent()
        PhoneConfirmations.deny(PhoneConfirmations.asking.value.single().key)
        assertTrue(other.await().isFailure)
        // Ten minutes on, it asks again.
        now += 10 * 60_000L + 1
        val later = async { runCatching { confirmations.confirm(PhoneTool.Alarms, "Again") { runs++ } } }
        runCurrent()
        assertEquals(1, PhoneConfirmations.asking.value.size)
        PhoneConfirmations.deny(PhoneConfirmations.asking.value.single().key)
        later.await()
        assertEquals(2, runs)
    }

    @Test fun aDestructiveChangeAlwaysAsksAndOffersNoSpan() = runTest {
        val (grants, confirmations) = fixture()
        grants.grant(PhoneTool.Calendar, PhoneApprovalSpan.UntilRevoked)
        var runs = 0
        val moved = async { confirmations.confirm(PhoneTool.Calendar, "Move the event", always = true) { runs++ } }
        runCurrent()
        val question = PhoneConfirmations.asking.value.single()
        assertFalse(question.timed)
        assertTrue(PhoneConfirmations.allow(question.key, activity()))
        moved.await()
        // Adding still runs on the grant.
        confirmations.confirm(PhoneTool.Calendar, "Add an event") { runs++ }
        assertEquals(2, runs)
    }

    @Test fun recordingAndTheCameraNeverRunOnAGrant() = runTest {
        val (grants, confirmations) = fixture()
        grants.grant(PhoneTool.Camera, PhoneApprovalSpan.UntilRevoked)
        assertFalse(grants.allows(PhoneTool.Camera))
        val shot = async { runCatching { confirmations.confirm(PhoneTool.Camera, "Take a photo") {} } }
        runCurrent()
        assertFalse(PhoneConfirmations.asking.value.single().timed)
        PhoneConfirmations.deny(PhoneConfirmations.asking.value.single().key)
        assertTrue(shot.await().isFailure)
    }
}
