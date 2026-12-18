package dev.hermeskotlin.wearlink

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The watch's wake phrase (talkwatch4, upstream PR #661): matching, and phones and watches of other builds. */
class WatchWakeWordsTest {
    private val phrases = listOf("Hermes", "赫尔墨斯")

    @Test
    fun aPhraseAtTheStartCountsAsTheRecognizerWritesIt() {
        assertTrue(WatchWakeWords.heard("Hermes what's the weather", phrases))
        assertTrue(WatchWakeWords.heard("Hey, Her mes!", phrases))
        assertTrue(WatchWakeWords.heard("Hermès", phrases))
        assertTrue(WatchWakeWords.heard("嘿赫尔墨斯", phrases))
    }

    @Test
    fun aPhraseSaidInPassingOrNoneAtAllDoesNot() {
        assertFalse(WatchWakeWords.heard("I was reading about Hermes yesterday", phrases))
        assertFalse(WatchWakeWords.heard("", phrases))
        assertFalse(WatchWakeWords.heard("Hermes", emptyList()))
        assertFalse(WatchWakeWords.heard("Hermes", listOf(" , ")))
    }

    @Test
    fun anOlderPhoneSaysNothingOfTheWakePhraseAndOldFieldsStillRead() {
        val old = WearJson.decode<PhoneStatus>("""{"signedIn":true,"connected":true}""".encodeToByteArray())
        assertNull(old?.wake)
        val now = WearJson.decode<PhoneStatus>(WearJson.encode(PhoneStatus(true, true, wake = WatchWakeSettings(true, phrases))))
        assertEquals(WatchWakeSettings(true, phrases), now?.wake)
        // Off and empty is the default, so it's left out on the wire.
        assertFalse(WearJson.encode(WatchWakeSettings()).decodeToString().contains("on"))
        assertTrue(WatchWakePaths.CLAIM.startsWith(WearPaths.PREFIX) && WatchWakePaths.GRANT.startsWith(WearPaths.PREFIX))
        assertEquals(WakeGrant("c1", true), WearJson.decode<WakeGrant>("""{"id":"c1","granted":true,"later":1}""".encodeToByteArray()))
    }
}
