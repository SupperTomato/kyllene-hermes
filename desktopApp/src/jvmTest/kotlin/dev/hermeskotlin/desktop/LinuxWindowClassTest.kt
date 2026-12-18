package dev.hermeskotlin.desktop

import java.lang.reflect.Modifier
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LinuxWindowClassTest {
    @Test fun theFlatpakNamesItsWindowsAfterItsDesktopEntry() {
        assertEquals("io.github.suppertomato.Luna", x11WindowClass("io.github.suppertomato.Luna", inFlatpak = true))
        assertEquals("io.github.suppertomato.Luna.Devel", x11WindowClass("io.github.suppertomato.Luna.Devel", inFlatpak = true))
    }

    @Test fun outsideAFlatpakAwtKeepsItsName() {
        for (id in listOf(null, "", "  ")) assertNull(x11WindowClass(id, inFlatpak = true), "'$id'")
        // A host install launched from a Flatpak terminal or IDE inherits FLATPAK_ID without /.flatpak-info.
        for (id in listOf("com.example.Terminal", "io.github.suppertomato.Luna")) {
            assertNull(x11WindowClass(id, inFlatpak = false), "'$id'")
        }
    }

    @Test fun settingTheClassNeverCrashesWhenUnavailable() {
        useX11WindowClass(null)
        useX11WindowClass("io.github.suppertomato.Luna")
    }

    /** The private field the class is set in, as the JDK the app runs on has it; it's renamed or made final, the fix stops working. */
    @Test fun theJdkStillKeepsTheClassInThatField() {
        if (System.getProperty("os.name") != "Linux") return
        val toolkit = Class.forName(X11_TOOLKIT, false, ClassLoader.getPlatformClassLoader())
        val field = toolkit.getDeclaredField(APP_CLASS_FIELD)
        assertEquals(String::class.java, field.type)
        assertTrue(Modifier.isStatic(field.modifiers))
        assertFalse(Modifier.isFinal(field.modifiers))
    }
}
