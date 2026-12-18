package dev.hermeskotlin.android.sensitivecontrol

import android.app.Application
import android.content.ComponentName
import android.content.pm.PackageManager
import android.text.InputType
import android.view.inputmethod.EditorInfo
import dev.hermeskotlin.android.R
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.SensitiveControlSettings
import dev.hermeskotlin.ui.sensitivecontrol.SensitiveKeyboardInputBits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class SensitiveKeyboardAndroidTest {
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
    fun theKeyboardCanAlwaysHandOverToTheNextOne() {
        val attrs = rootAttributes(R.xml.sc_keyboard_method, "input-method")
        assertEquals("true", attrs["supportsSwitchingToNextInputMethod"])
    }

    @Test
    fun theKeyboardsServiceStaysOffUntilItsSwitch() {
        assertEquals(false, sensitiveControlComponents(AppSettings())[SensitiveKeyboardService::class.java])
        assertEquals(true, sensitiveControlComponents(AppSettings(sensitiveControl = SensitiveControlSettings(keyboard = true)))[SensitiveKeyboardService::class.java])
        val keyboard = context.packageManager.getServiceInfo(ComponentName(context, SensitiveKeyboardService::class.java), PackageManager.MATCH_DISABLED_COMPONENTS)
        assertFalse(keyboard.enabled)
        assertEquals("android.permission.BIND_INPUT_METHOD", keyboard.permission)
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
