package dev.hermeskotlin.android.phonecontrol4

import android.app.Application
import android.content.ComponentName
import android.content.pm.PackageManager
import dev.hermeskotlin.android.R
import dev.hermeskotlin.android.entry3.Entry3ScreenReaderService
import dev.hermeskotlin.android.sensitivecontrol.SensitiveTalkKeyService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class PhoneControl4AndroidTest {
    private val context = RuntimeEnvironment.getApplication()
    private val android = "http://schemas.android.com/apk/res/android"

    @Test
    fun theControlServiceIsOffUntilItsSwitchAndOnlyTheSystemMayBindIt() {
        val pm = context.packageManager
        val name = ComponentName(context, PhoneControl4Service::class.java)
        val info = pm.getServiceInfo(name, PackageManager.MATCH_DISABLED_COMPONENTS)
        assertFalse(info.enabled)
        assertFalse(info.exported)
        assertEquals("android.permission.BIND_ACCESSIBILITY_SERVICE", info.permission)
        phoneControl4Enable(context, PhoneControl4Service::class.java, true)
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_ENABLED, pm.getComponentEnabledSetting(name))
        phoneControl4Enable(context, PhoneControl4Service::class.java, false)
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, pm.getComponentEnabledSetting(name))
    }

    @Test
    fun itIsAServiceOfItsOwnApartFromTheScreenReaderAndTheTalkKey() {
        assertNotEquals(PhoneControl4Service::class.java, Entry3ScreenReaderService::class.java)
        assertNotEquals(PhoneControl4Service::class.java, SensitiveTalkKeyService::class.java)
        assertNotEquals(R.xml.pc4_control_service, R.xml.ea3_screen_reader)
        assertNotEquals(R.xml.pc4_control_service, R.xml.sc_talk_key)
        val attrs = rootAttributes(R.xml.pc4_control_service)
        assertEquals("true", attrs["canPerformGestures"])
        assertEquals("true", attrs["canRetrieveWindowContent"])
        // It never filters keys: that's the talk key's alone.
        assertFalse(attrs["canRequestFilterKeyEvents"] == "true")
    }

    @Test
    fun stopAndTheWakeScreenAreNotOpenToOtherApps() {
        val pm = context.packageManager
        val stop = pm.getReceiverInfo(ComponentName(context, PhoneControl4StopReceiver::class.java), 0)
        assertFalse(stop.exported)
        val wake = pm.getActivityInfo(ComponentName(context, PhoneControl4WakeActivity::class.java), 0)
        assertFalse(wake.exported)
    }

    private fun rootAttributes(id: Int): Map<String, String> {
        val parser = context.resources.getXml(id)
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType == XmlPullParser.START_TAG && parser.name == "accessibility-service") {
                return (0 until parser.attributeCount)
                    .filter { parser.getAttributeNamespace(it) == android || parser.getAttributeNamespace(it).isNullOrEmpty() }
                    .associate { parser.getAttributeName(it) to parser.getAttributeValue(it) }
            }
        }
        error("no <accessibility-service> in the resource")
    }
}
