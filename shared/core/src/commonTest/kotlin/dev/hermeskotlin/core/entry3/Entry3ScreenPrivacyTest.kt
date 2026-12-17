package dev.hermeskotlin.core.entry3

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class Entry3ScreenPrivacyTest {

    @Test
    fun aCodeIsMaskedWhereItsLineOrTheOneAboveSpeaksOfOne() {
        assertEquals("Your verification code is ••••••", Entry3ScreenPrivacy.maskCodes("Your verification code is 482913", null))
        assertEquals("••••••", Entry3ScreenPrivacy.maskCodes("482913", "Enter the one-time code"))
        assertEquals("•••-•••", Entry3ScreenPrivacy.maskCodes("482-913", "OTP"))
    }

    @Test
    fun numbersWithoutACodeNearbyStay() {
        assertEquals("Meeting at 1530 in room 2041", Entry3ScreenPrivacy.maskCodes("Meeting at 1530 in room 2041", "Agenda"))
        assertEquals("Total 12.50", Entry3ScreenPrivacy.maskCodes("Total 12.50", "Your code is below"))
    }

    @Test
    fun linesAreMaskedAgainstWhatWasOnScreenAboveThemDeduplicatedAndCapped() {
        val lines = listOf("Bank", "Bank", "", "Security code", "771204", "Balance 1200", "Balance 1200")
        assertEquals(listOf("Bank", "Security code", "••••••", "Balance 1200"), Entry3ScreenPrivacy.clean(lines))
        val long = List(1_000) { "line number $it with some text" }
        val capped = Entry3ScreenPrivacy.clean(long)
        assertTrue(capped.joinToString("\n").length <= Entry3ScreenPrivacy.MAX_CHARS)
        assertTrue(capped.size < long.size)
    }

    @Test
    fun aLineCrossingTheCapIsCutShortWhenThereIsRoom() {
        val out = Entry3ScreenPrivacy.clean(listOf("a".repeat(50), "b".repeat(100)), maxChars = 120)
        assertEquals(2, out.size)
        assertTrue(out[1].endsWith("…"))
        assertTrue(out.joinToString("\n").length <= 120)
    }

    @Test
    fun passwordFieldsAreToldByTheirHintsAndInputTypes() {
        assertTrue(Entry3ScreenPrivacy.isSecret(arrayOf("username", "password")))
        assertTrue(Entry3ScreenPrivacy.isSecret(arrayOf("newPassword")))
        assertTrue(Entry3ScreenPrivacy.isSecret(arrayOf("smsOTPCode")))
        assertFalse(Entry3ScreenPrivacy.isSecret(arrayOf("emailAddress")))
        assertFalse(Entry3ScreenPrivacy.isSecret(null))
        // TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_PASSWORD, VISIBLE_PASSWORD, WEB_PASSWORD; TYPE_CLASS_NUMBER | NUMBER_PASSWORD.
        assertTrue(Entry3ScreenPrivacy.isPasswordInput(0x81))
        assertTrue(Entry3ScreenPrivacy.isPasswordInput(0x91))
        assertTrue(Entry3ScreenPrivacy.isPasswordInput(0xe1))
        assertTrue(Entry3ScreenPrivacy.isPasswordInput(0x12))
        // Plain text and an email address aren't.
        assertFalse(Entry3ScreenPrivacy.isPasswordInput(0x01))
        assertFalse(Entry3ScreenPrivacy.isPasswordInput(0x21))
    }
}
