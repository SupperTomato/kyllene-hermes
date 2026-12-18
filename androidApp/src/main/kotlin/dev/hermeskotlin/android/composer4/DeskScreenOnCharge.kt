package dev.hermeskotlin.android.composer4

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.ui.bedside.BedsideMode
import org.koin.core.context.GlobalContext

/**
 * Settings › Voice › Bedside mode › Open when charging (composer4, off by default): plugging the phone in while Luna is
 * in front opens the desk screen. Listens only while the activity is resumed, so it never starts anything in the
 * background.
 */
fun installDeskScreenOnCharge(activity: ComponentActivity) {
    activity.lifecycle.addObserver(DeskScreenOnCharge(activity))
}

private class DeskScreenOnCharge(private val activity: ComponentActivity) : DefaultLifecycleObserver {
    private var receiver: BroadcastReceiver? = null

    override fun onResume(owner: LifecycleOwner) {
        if (receiver != null) return
        val listening = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action != Intent.ACTION_POWER_CONNECTED) return
                val store = runCatching { GlobalContext.getOrNull()?.getOrNull<SettingsStore>() }.getOrNull()
                if (deskScreenOpensOnCharge(store?.settings?.value?.composer4?.deskOnCharge)) BedsideMode.show()
            }
        }
        runCatching {
            ContextCompat.registerReceiver(activity, listening, IntentFilter(Intent.ACTION_POWER_CONNECTED), ContextCompat.RECEIVER_NOT_EXPORTED)
            receiver = listening
        }
    }

    override fun onPause(owner: LifecycleOwner) {
        receiver?.let { runCatching { activity.unregisterReceiver(it) } }
        receiver = null
    }
}

/** Opens only with the setting known and on. */
internal fun deskScreenOpensOnCharge(setting: Boolean?): Boolean = setting == true
