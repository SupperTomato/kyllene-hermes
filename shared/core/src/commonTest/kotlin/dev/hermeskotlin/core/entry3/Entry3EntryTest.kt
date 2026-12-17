package dev.hermeskotlin.core.entry3

import dev.hermeskotlin.core.chat.AppLink
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class Entry3EntryTest {

    @Test
    fun theSideKeysHoldIsToldFromASwipe() {
        assertEquals(Entry3AssistGesture.SideKey, entry3AssistGesture(setOf(KEY_POWER_HOLD, "android.intent.extra.ASSIST_INPUT_DEVICE_ID"), 4))
        assertEquals(Entry3AssistGesture.Other, entry3AssistGesture(setOf(KEY_TRIGGERED_BY), 0))
        assertEquals(Entry3AssistGesture.Other, entry3AssistGesture(emptySet(), SHOW_SOURCE_ASSIST_GESTURE or 1))
        // The wake phrase's own show and the panel's reopening: none of the gestures.
        assertEquals(Entry3AssistGesture.Unknown, entry3AssistGesture(setOf("resume"), 0))
    }

    @Test
    fun thePanelOpensAsBeforeUntilTheGesturesAreOn() {
        Entry3AssistGesture.entries.forEach { assertEquals(Entry3PanelOpening.AsBefore, entry3PanelOpening(false, it)) }
        assertEquals(Entry3PanelOpening.Listening, entry3PanelOpening(true, Entry3AssistGesture.SideKey))
        assertEquals(Entry3PanelOpening.Quiet, entry3PanelOpening(true, Entry3AssistGesture.Other))
        assertEquals(Entry3PanelOpening.AsBefore, entry3PanelOpening(true, Entry3AssistGesture.Unknown))
    }

    @Test
    fun aShareActionPutsItsInstructionAboveWhatWasShared() {
        assertEquals("Summarize this.\n\nhttps://example.com/a", entry3ShareMessage(Entry3ShareAction.Summarize, " https://example.com/a ", 0))
        assertEquals("Remember this for later. (the attached file)", entry3ShareMessage(Entry3ShareAction.Remember, null, 1))
        assertEquals("Summarize this. (the attached files)", entry3ShareMessage(Entry3ShareAction.Summarize, "  ", 3))
    }

    @Test
    fun aCaptureShortcutOpensANewChatWithItsWordsUnsent() {
        val link = AppLink.parse(entry3CaptureLink(Entry3Capture.Remind))
        assertTrue(link is AppLink.NewChatWith)
        assertEquals("Remind me ", link.text)
        assertEquals(false, link.send)
        val watch = AppLink.parse(entry3CaptureLink(Entry3Capture.Watch)) as AppLink.NewChatWith
        assertEquals(Entry3Capture.Watch.start, watch.text)
    }

    @Test
    fun linkTextIsEncodedAsUtf8() {
        assertEquals("a%20b%C3%A9%3A", entry3Encode("a bé:"))
    }
}
