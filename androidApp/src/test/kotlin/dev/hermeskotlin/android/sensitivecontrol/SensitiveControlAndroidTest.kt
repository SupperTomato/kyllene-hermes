package dev.hermeskotlin.android.sensitivecontrol

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.text.InputType
import android.view.inputmethod.EditorInfo
import dev.hermeskotlin.android.R
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.SensitiveControlSettings
import dev.hermeskotlin.ui.sensitivecontrol.SensitiveKeyboardInputBits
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
class SensitiveControlAndroidTest {
    private val context = RuntimeEnvironment.getApplication()
    private val android = "http://schemas.android.com/apk/res/android"

    @Test
    fun theKeyboardsFieldBitsAreAndroids() {
        val bits = SensitiveKeyboardInputBits
        assertEquals(InputType.TYPE_MASK_CLASS, bits.TYPE_MASK_CLASS)
        assertEquals(InputType.TYPE_MASK_VARIATION, bits.TYPE_MASK_VARIATION)
        assertEquals(InputType.TYPE_CLASS_TEXT, bits.TYPE_CLASS_TEXT)
        assertEquals(InputType.TYPE_CLASS_NUMBER, bits.TYPE_CLASS_NUMBER)
        assertEquals(InputType.TYPE_CLASS_PHONE, bits.TYPE_CLASS_PHONE)
        assertEquals(InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, bits.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        assertEquals(InputType.TYPE_TEXT_VARIATION_PASSWORD, bits.TYPE_TEXT_VARIATION_PASSWORD)
        assertEquals(InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, bits.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)
        assertEquals(InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS, bits.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS)
        assertEquals(InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD, bits.TYPE_TEXT_VARIATION_WEB_PASSWORD)
        assertEquals(InputType.TYPE_NUMBER_VARIATION_PASSWORD, bits.TYPE_NUMBER_VARIATION_PASSWORD)
        assertEquals(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING, bits.IME_FLAG_NO_PERSONALIZED_LEARNING)
    }

    @Test
    fun bothServicesStayOffUntilTheirSwitches() {
        val off = sensitiveControlComponents(AppSettings())
        assertEquals(setOf(SensitiveKeyboardService::class.java, SensitiveTalkKeyService::class.java), off.keys)
        assertTrue(off.values.none { it })
        val keyboard = sensitiveControlComponents(AppSettings(sensitiveControl = SensitiveControlSettings(keyboard = true)))
        assertEquals(true, keyboard[SensitiveKeyboardService::class.java])
        assertEquals(false, keyboard[SensitiveTalkKeyService::class.java])
        val key = sensitiveControlComponents(AppSettings(sensitiveControl = SensitiveControlSettings(talkKey = true)))
        assertEquals(false, key[SensitiveKeyboardService::class.java])
        assertEquals(true, key[SensitiveTalkKeyService::class.java])
    }

    @Test
    fun theManifestDisablesBothAndOnlyTheSystemMayBindThem() {
        val pm = context.packageManager
        val keyboard = pm.getServiceInfo(ComponentName(context, SensitiveKeyboardService::class.java), PackageManager.MATCH_DISABLED_COMPONENTS)
        assertFalse(keyboard.enabled)
        assertEquals("android.permission.BIND_INPUT_METHOD", keyboard.permission)
        val key = pm.getServiceInfo(ComponentName(context, SensitiveTalkKeyService::class.java), PackageManager.MATCH_DISABLED_COMPONENTS)
        assertFalse(key.enabled)
        assertFalse(key.exported)
        assertEquals("android.permission.BIND_ACCESSIBILITY_SERVICE", key.permission)
        // A switch turns its component on, and off again.
        sensitiveControlEnable(context, SensitiveTalkKeyService::class.java, true)
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_ENABLED, pm.getComponentEnabledSetting(ComponentName(context, SensitiveTalkKeyService::class.java)))
        sensitiveControlEnable(context, SensitiveTalkKeyService::class.java, false)
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, pm.getComponentEnabledSetting(ComponentName(context, SensitiveTalkKeyService::class.java)))
    }

    @Test
    fun theTalkKeyCanOnlyFilterKeysNeverReadTheScreen() {
        val attrs = rootAttributes(R.xml.sc_talk_key, "accessibility-service")
        assertEquals("true", attrs["canRequestFilterKeyEvents"])
        assertEquals("false", attrs["canRetrieveWindowContent"])
        // No event types at all, and only the key-filter flag.
        assertFalse(attrs.containsKey("accessibilityEventTypes"))
        assertEquals(FLAG_REQUEST_FILTER_KEY_EVENTS, attrs["accessibilityFlags"]?.let(::flagValue))
        // The entry3 screen reader is the one that reads; this one never shares its config.
        assertTrue(R.xml.sc_talk_key != R.xml.ea3_screen_reader)
    }

    @Test
    fun theKeyboardCanAlwaysHandOverToTheNextOne() {
        val attrs = rootAttributes(R.xml.sc_keyboard_method, "input-method")
        assertEquals("true", attrs["supportsSwitchingToNextInputMethod"])
    }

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
