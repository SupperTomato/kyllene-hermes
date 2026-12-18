package dev.hermeskotlin.android.phonetools4

import android.app.Application
import android.content.ComponentName
import android.content.pm.PackageManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Round 4, phonetools4 [R4-1-27]: anti-theft's powers stay off on Android until the user arms them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class AntiTheftAndroidTest {
    private val context = RuntimeEnvironment.getApplication()

    @Test
    fun theLockAndTheBootReceiverAreDisabledInTheManifest() {
        val packages = context.packageManager
        val admin = packages.getReceiverInfo(TheftAdmin.component(context), PackageManager.MATCH_DISABLED_COMPONENTS)
        assertFalse(admin.enabled)
        assertEquals(android.Manifest.permission.BIND_DEVICE_ADMIN, admin.permission)
        val boot = packages.getReceiverInfo(ComponentName(context, TheftBootReceiver::class.java), PackageManager.MATCH_DISABLED_COMPONENTS)
        assertFalse(boot.enabled)
        // Nothing else is exported.
        assertFalse(packages.getActivityInfo(ComponentName(context, TheftCaptureActivity::class.java), 0).exported)
        assertFalse(packages.getServiceInfo(ComponentName(context, TheftAudioService::class.java), 0).exported)
        assertFalse(packages.getReceiverInfo(ComponentName(context, TheftTrailReceiver::class.java), 0).exported)
        // Not a device admin until the user allows it on Android's own screen: locking refuses.
        assertFalse(TheftAdmin.active(context))
        assertFalse(TheftAdmin.lock(context))
    }

    @Test
    fun theBootReceiverFollowsAntiTheft() {
        val boot = ComponentName(context, TheftBootReceiver::class.java)
        TheftBoot.setEnabled(context, true)
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_ENABLED, context.packageManager.getComponentEnabledSetting(boot))
        TheftBoot.setEnabled(context, false)
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, context.packageManager.getComponentEnabledSetting(boot))
    }

    @Test
    fun photosAndClipsStayInLunasOwnFolder() {
        TheftFiles.deleteAll(context)
        val photo = TheftFiles.save(context, "front", "jpg", byteArrayOf(1, 2, 3))
        assertTrue(photo.path.startsWith(context.filesDir.path))
        assertTrue(photo.name.endsWith("-front.jpg"))
        assertEquals(listOf(photo), TheftFiles.list(context))
        assertEquals(1, TheftFiles.deleteAll(context))
        assertTrue(TheftFiles.list(context).isEmpty())
    }

    @Test
    fun withoutThePermissionTheSimWatchStillSeesWhetherASimIsIn() {
        assertFalse(TheftSimWatch.granted(context))
        // Robolectric's phone has no ready SIM: an empty list, never a crash.
        TheftSimWatch.cards(context)
    }
}
