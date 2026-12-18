package dev.hermeskotlin.android.sensitivecontrol

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import dev.hermeskotlin.ui.sensitivecontrol.SensitiveTermuxContract
import dev.hermeskotlin.ui.sensitivecontrol.sensitiveTermuxCommand
import dev.hermeskotlin.ui.sensitivecontrol.sensitiveTermuxIntent
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class SensitiveTermuxAndroidTest {
    private val context = RuntimeEnvironment.getApplication()
    private val android = "http://schemas.android.com/apk/res/android"

    @Test
    fun aRunGoesToTermuxsServiceAsAVisibleSession() {
        val command = sensitiveTermuxCommand("echo hi", "bash")
        assertNotNull(command)
        command!!
        val intent: Intent = sensitiveTermuxIntent(command)
        assertEquals("com.termux.RUN_COMMAND", intent.action)
        assertEquals(ComponentName("com.termux", "com.termux.app.RunCommandService"), intent.component)
        assertEquals("/data/data/com.termux/files/usr/bin/bash", intent.getStringExtra("com.termux.RUN_COMMAND_PATH"))
        assertArrayEquals(arrayOf("-c", "echo hi"), intent.getStringArrayExtra("com.termux.RUN_COMMAND_ARGUMENTS"))
        assertFalse(intent.getBooleanExtra("com.termux.RUN_COMMAND_BACKGROUND", true))
        // Termux reads the session action as a String.
        assertEquals("0", intent.getStringExtra("com.termux.RUN_COMMAND_SESSION_ACTION"))
        assertEquals(SensitiveTermuxContract.HOME, intent.getStringExtra("com.termux.RUN_COMMAND_WORKDIR"))
    }

    @Test
    fun termuxsPermissionIsAskedForInTheManifest() {
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        assertTrue(info.requestedPermissions.orEmpty().contains(SensitiveTermuxContract.PERMISSION))
    }

    /** The root element's android: attributes of an XML resource, as written (flags stay names or numbers). */
    private fun rootAttributes(id: Int, root: String): Map<String, String> {
        val parser = context.resources.getXml(id)
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType == XmlPullParser.START_TAG && parser.name == root) {
                return (0 until parser.attributeCount)
                    .filter { parser.getAttributeNamespace(it) == android || parser.getAttributeNamespace(it).isNullOrEmpty() }
                    .associate { parser.getAttributeName(it) to parser.getAttributeValue(it) }
            }
        }
        error("no <$root> in the resource")
    }

    private fun flagValue(raw: String): Int = when {
        raw == "flagRequestFilterKeyEvents" -> FLAG_REQUEST_FILTER_KEY_EVENTS
        raw.startsWith("0x") -> raw.removePrefix("0x").toInt(16)
        else -> raw.toIntOrNull() ?: -1
    }

    private companion object {
        const val FLAG_REQUEST_FILTER_KEY_EVENTS = 0x20
    }
}
