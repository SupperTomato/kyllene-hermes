package dev.hermeskotlin.core.entry3

import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.EntryAutomation3CarAction
import dev.hermeskotlin.core.settings.EntryAutomation3Settings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Entry3TriggersTest {

    @Test
    fun everyTriggerIsOffByDefault() {
        val s = AppSettings().entryAutomation3
        Entry3Trigger.entries.forEach { assertFalse(s.entry3On(it), it.name) }
        assertNull(s.entry3CarConnected())
        assertFalse(s.taskerEvents)
        assertFalse(s.agentSettings)
        assertFalse(s.floatingChat)
        assertFalse(s.screenReadFallback)
    }

    @Test
    fun theNightWindowCrossesMidnight() {
        val s = EntryAutomation3Settings(chargingFrom = 21 * 60, chargingUntil = 2 * 60)
        assertTrue(s.entry3InChargingWindow(22 * 60))
        assertTrue(s.entry3InChargingWindow(1 * 60 + 59))
        assertFalse(s.entry3InChargingWindow(2 * 60))
        assertFalse(s.entry3InChargingWindow(12 * 60))
        assertTrue(EntryAutomation3Settings(chargingFrom = 600, chargingUntil = 600).entry3InChargingWindow(12 * 60))
    }

    @Test
    fun aTriggerKeepsQuietForItsCooldown() {
        val now = 10_000_000L
        assertTrue(entry3CooledDown(null, now, 30))
        assertFalse(entry3CooledDown(now - 29 * 60_000L, now, 30))
        assertTrue(entry3CooledDown(now - 30 * 60_000L, now, 30))
        // A clock set back doesn't keep it quiet for good.
        assertTrue(entry3CooledDown(now + 60_000L, now, 30))
    }

    @Test
    fun theCarIsAPickedDeviceOrAnyCarKitWhenNoneIsPicked() {
        val any = EntryAutomation3Settings(carTrigger = true)
        assertTrue(any.entry3IsCar("AA:BB", CLASS_CAR_AUDIO))
        assertTrue(any.entry3IsCar("AA:BB", CLASS_HANDSFREE))
        // Headphones (AUDIO_VIDEO_HEADPHONES) never count unless picked.
        assertFalse(any.entry3IsCar("AA:BB", 0x0418))
        assertFalse(any.entry3IsCar("AA:BB", null))
        val picked = any.copy(carDevices = listOf("aa:bb:cc:dd:ee:ff"))
        assertTrue(picked.entry3IsCar("AA:BB:CC:DD:EE:FF", 0x0418))
        assertFalse(picked.entry3IsCar("11:22:33:44:55:66", CLASS_CAR_AUDIO))
    }

    @Test
    fun onlyAVoiceChatTheCarStartedEndsWhenItDisconnects() {
        val s = EntryAutomation3Settings(carTrigger = true, carAction = EntryAutomation3CarAction.VoiceChat)
        assertTrue(s.entry3EndsOnDisconnect(startedByCar = true, voiceChatOn = true))
        assertFalse(s.entry3EndsOnDisconnect(startedByCar = false, voiceChatOn = true))
        assertFalse(s.entry3EndsOnDisconnect(startedByCar = true, voiceChatOn = false))
        assertFalse(s.copy(carEndOnDisconnect = false).entry3EndsOnDisconnect(startedByCar = true, voiceChatOn = true))
        assertFalse(s.copy(carTrigger = false).entry3EndsOnDisconnect(startedByCar = true, voiceChatOn = true))
    }

    @Test
    fun promptsFallBackToTheBuiltInOnesAndNameTheMeeting() {
        val s = EntryAutomation3Settings()
        assertEquals(Entry3TriggerPrompts.CHARGING, s.entry3Prompt(Entry3Trigger.Charging))
        assertEquals(Entry3TriggerPrompts.CAR, s.copy(carPrompt = "  ").entry3Prompt(Entry3Trigger.Car))
        assertTrue(s.entry3Prompt(Entry3Trigger.Meeting, "Standup").contains("\"Standup\""))
        assertEquals("Notes for Standup please", s.copy(meetingPrompt = "Notes for %s please").entry3Prompt(Entry3Trigger.Meeting, "Standup"))
        assertEquals("Follow up\n\nMeeting: Standup", s.copy(meetingPrompt = "Follow up").entry3Prompt(Entry3Trigger.Meeting, "Standup"))
        assertTrue(s.entry3Prompt(Entry3Trigger.Meeting, null).contains("untitled"))
    }

    @Test
    fun theMeetingTriggerWaitsForTheNextTimedEventToEnd() {
        val now = 1_000_000_000L
        val events = listOf(
            Entry3Event(1, "All day", now + 3_600_000L, allDay = true),
            Entry3Event(2, "Ended", now - 60_000L),
            Entry3Event(3, "Later", now + 7_200_000L),
            Entry3Event(4, "Next", now + 1_800_000L),
            Entry3Event(5, "Next week", now + 7 * 24 * 3_600_000L),
        )
        assertEquals(4L, entry3NextMeetingEnd(events, now)?.id)
        assertNull(entry3NextMeetingEnd(listOf(events[0], events[1], events[4]), now))
        val next = events[3]
        assertTrue(entry3MeetingEndedNow(next, next.endMs + 5_000L))
        assertFalse(entry3MeetingEndedNow(next, next.endMs - 10 * 60_000L))
        assertFalse(entry3MeetingEndedNow(next, next.endMs + 60 * 60_000L))
    }
}
