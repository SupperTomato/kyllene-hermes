package dev.hermeskotlin.android.phonetools4

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import dev.hermeskotlin.android.R
import dev.hermeskotlin.android.phone.LocationTool
import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.phone.enabledPhoneTools
import dev.hermeskotlin.core.phonetools4.AntiTheftStore
import dev.hermeskotlin.core.phonetools4.TrailPoint
import dev.hermeskotlin.core.phonetools4.simPrint
import dev.hermeskotlin.core.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.core.Koin
import org.koin.core.context.GlobalContext

/**
 * Locking the phone for `phone_theft_lock` (round 4, phonetools4 [R4-1-27]): Android lets an app lock the screen only
 * as a device admin with the force-lock policy, which the user turns on in Android's own screen from Settings › Phone ›
 * Anti-theft. The receiver stays disabled in the manifest until then, and Luna gives the admin up again when the lock
 * tool or anti-theft is turned off. It asks for nothing else (no wipe, no password rules).
 */
class TheftAdminReceiver : DeviceAdminReceiver()

object TheftAdmin {
    const val RECEIVER = "dev.hermeskotlin.android.phonetools4.TheftAdminReceiver"

    fun component(context: Context) = ComponentName(context.packageName, RECEIVER)

    fun active(context: Context): Boolean =
        runCatching { context.getSystemService(DevicePolicyManager::class.java)?.isAdminActive(component(context)) == true }.getOrDefault(false)

    /** Locks the screen now; false when Luna isn't a device admin. */
    fun lock(context: Context): Boolean {
        val dpm = context.getSystemService(DevicePolicyManager::class.java) ?: return false
        if (!active(context)) return false
        return runCatching { dpm.lockNow() }.isSuccess
    }

    /** Gives the admin up and disables the receiver: the lock tool or anti-theft went off. */
    fun release(context: Context) {
        runCatching {
            val dpm = context.getSystemService(DevicePolicyManager::class.java)
            if (dpm?.isAdminActive(component(context)) == true) dpm.removeActiveAdmin(component(context))
        }
        setReceiverEnabled(context, false)
    }

    fun setReceiverEnabled(context: Context, on: Boolean) {
        runCatching {
            context.packageManager.setComponentEnabledSetting(
                component(context),
                if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP,
            )
        }
    }
}

/**
 * The trail of places: while it runs (until its hours are up, or the agent or the user stops it), the phone notes where
 * it is every few minutes (the user's choice: 15, 30 or 60), kept on the phone for 7 days. Driven by an inexact alarm
 * that may wait for the phone to wake; it needs location "all the time".
 */
object TheftTrail {
    private const val ACTION = "dev.hermeskotlin.android.phonetools4.TRAIL"

    private fun pending(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, 0x7035, Intent(context, TheftTrailReceiver::class.java).setAction(ACTION),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun schedule(context: Context, minutes: Int) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + minutes * 60_000L, pending(context))
    }

    fun cancel(context: Context) {
        context.getSystemService(AlarmManager::class.java)?.cancel(pending(context))
    }

    /** Notes one place now, when the trail runs and anti-theft still allows it; schedules the next. */
    suspend fun tick(context: Context, koin: Koin) {
        val store = koin.getOrNull<AntiTheftStore>() ?: return
        store.state()
        val settings = withTimeoutOrNull(5_000) { koin.get<SettingsStore>().settings.filterNotNull().first() } ?: return
        val own = settings.phoneTools4
        val allowed = own.theftArmed && PhoneTool.TheftLocation in settings.enabledPhoneTools()
        if (!allowed || !store.trailRunning()) {
            if (!allowed) store.stopTrail()
            cancel(context)
            return
        }
        runCatching { LocationTool(context).locate(fresh = true, old = false) }.getOrNull()?.let { place ->
            store.addPoint(TrailPoint(System.currentTimeMillis(), place.latitude, place.longitude, place.accuracy.takeIf { place.hasAccuracy() }))
        }
        schedule(context, own.theftTrailMinutes)
    }
}

class TheftTrailReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val koin = GlobalContext.getOrNull() ?: return
        val pending = goAsync()
        koin.get<CoroutineScope>().launch {
            try {
                TheftTrail.tick(context.applicationContext, koin)
            } finally {
                pending.finish()
            }
        }
    }
}

/**
 * The SIM watch: Luna notes which SIMs are in the phone (carrier ids, countries and slots, hashed, never a number) when
 * it starts and whenever Android says the SIMs changed, and tells the user, and the trail, when they differ from the
 * last look. Needs "phone state" access, asked for when the user turns the watch on.
 */
object TheftSimWatch {
    private var listening: SubscriptionManager.OnSubscriptionsChangedListener? = null

    fun start(context: Context, koin: Koin) {
        if (listening != null) return
        check(context, koin)
        val manager = context.getSystemService(SubscriptionManager::class.java) ?: return
        if (!granted(context)) return
        val listener = object : SubscriptionManager.OnSubscriptionsChangedListener() {
            override fun onSubscriptionsChanged() = check(context, koin)
        }
        runCatching {
            @Suppress("DEPRECATION") // The executor form needs Android 11; this one works on all.
            manager.addOnSubscriptionsChangedListener(listener)
            listening = listener
        }
    }

    fun stop(context: Context) {
        val listener = listening ?: return
        listening = null
        runCatching { context.getSystemService(SubscriptionManager::class.java)?.removeOnSubscriptionsChangedListener(listener) }
    }

    fun granted(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED

    /** The SIMs as the phone sees them now, one string each, nothing that identifies the user. */
    @android.annotation.SuppressLint("MissingPermission") // Checked.
    fun cards(context: Context): List<String> {
        if (granted(context)) {
            val subs = runCatching { context.getSystemService(SubscriptionManager::class.java)?.activeSubscriptionInfoList }.getOrNull()
            if (subs != null) {
                return subs.map {
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                        "${it.simSlotIndex}:${it.subscriptionId}:${it.carrierId}:${it.mccString}${it.mncString}"
                    } else {
                        "${it.simSlotIndex}:${it.subscriptionId}"
                    }
                }
            }
        }
        val phone = context.getSystemService(TelephonyManager::class.java) ?: return emptyList()
        return if (phone.simState == TelephonyManager.SIM_STATE_READY) listOf("op:" + phone.simOperator) else emptyList()
    }

    private fun check(context: Context, koin: Koin) {
        val store = koin.getOrNull<AntiTheftStore>() ?: return
        koin.get<CoroutineScope>().launch {
            store.state()
            if (store.simSeen(simPrint(cards(context)))) {
                TheftNotices.tell(context, "sim", context.getString(R.string.ptl4_theft_sim_changed))
            }
        }
    }
}

/**
 * Starts Luna after a restart while anti-theft has something to keep doing (the SIM watch, a running trail): the app's
 * start (startPhoneTools4) does the rest. Disabled in the manifest, and turned on only for as long as that's so.
 */
class TheftBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Unit
}

object TheftBoot {
    fun setEnabled(context: Context, on: Boolean) {
        runCatching {
            context.packageManager.setComponentEnabledSetting(
                ComponentName(context, TheftBootReceiver::class.java),
                if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP,
            )
        }
    }
}
