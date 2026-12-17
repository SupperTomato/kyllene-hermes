package dev.hermeskotlin.desktop

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.freedesktop.dbus.types.Variant

class LinuxSystemAccentTest {
    @Test
    fun thePortalsTupleIsUnwrappedAndRoundedToEightBits() {
        assertEquals(0xFF8040FF.toInt(), LinuxSystemAccent.argb(Variant(Variant(arrayOf(0.5, 0.25, 1.0), "(ddd)"))))
        assertEquals(0xFF000000.toInt(), LinuxSystemAccent.argb(listOf(0.0, 0.0, 0.0)))
    }

    @Test
    fun anythingElseIsNoColour() {
        assertNull(LinuxSystemAccent.argb(listOf(1.5, 0.0, 0.0)))
        assertNull(LinuxSystemAccent.argb(listOf(0.1, 0.2)))
        assertNull(LinuxSystemAccent.argb("blue"))
        assertNull(LinuxSystemAccent.argb(null))
    }
}
