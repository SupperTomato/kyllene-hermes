package dev.hermeskotlin.android.messages4

import android.app.Application
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.BatteryManager
import androidx.core.content.ContextCompat
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.messages4.Messages4Settings
import dev.hermeskotlin.core.messages4.NoticeForwarder
import dev.hermeskotlin.core.messages4.RelayQueue
import dev.hermeskotlin.core.messages4.SmsQuota
import dev.hermeskotlin.core.messages4.SmsRelay
import dev.hermeskotlin.core.messages4.WatchRule
import dev.hermeskotlin.core.messages4.WatchRules
import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.phone.enabledPhoneTools
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.storage.KeyValueStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.koin.android.ext.koin.androidContext
import org.koin.core.Koin
import org.koin.dsl.module
import java.time.LocalDate

/** The messages4 pieces that live as long as the app: one line in NotifyModule includes it. */
val messages4AndroidModule = module {
    single { WatchRules(get<KeyValueStore>(), System::currentTimeMillis) }
    single { SmsQuota(get<KeyValueStore>()) { LocalDate.now().toEpochDay() } }
    single { RelayQueue(get<KeyValueStore>(), System::currentTimeMillis) }
    single { Messages4Alerts(androidContext()) }
    single { Messages4Chats(getKoin()) }
    single {
        val settings = get<SettingsStore>()
        NoticeForwarder(get<KeyValueStore>(), { settings.messages4() }, get<Messages4Chats>().forwardSink(), System::currentTimeMillis)
    }
    single {
        val settings = get<SettingsStore>()
        SmsRelay(get(), get(), { settings.messages4() }, AndroidRelayPhone(androidContext(), getKoin()), System::currentTimeMillis)
    }
    single { Messages4Events(androidContext(), getKoin()) }
    single { Messages4ReplyDrafts(androidContext(), getKoin()) }
}

/** The settings once read: a process just woken by a text or a notification is still reading them. */
internal suspend fun SettingsStore.messages4(): Messages4Settings? = settings.filterNotNull().first().messages4

/**
 * Starts them with the app (HermesApplication, one line): the SMS receiver follows its switches (while they're off
 * Android doesn't deliver a single text to Luna), the battery is watched only while a battery rule exists, waiting
 * notifications go once the gateway is reachable, and the relay's queue is worked through.
 */
fun startMessages4(app: Application, koin: Koin) {
    val settings = koin.get<SettingsStore>()
    val scope = koin.get<CoroutineScope>()
    val rules = koin.get<WatchRules>()
    scope.launch(Dispatchers.Default) {
        rules.load()
        combine(settings.settings.filterNotNull(), rules.rules) { s, r -> messages4SmsReceiverOn(s.messages4, PhoneTool.Watch in s.enabledPhoneTools(), r) }
            .distinctUntilChanged()
            .collect { on -> messages4Enable(app, Messages4SmsReceiver::class.java, on) }
    }
    scope.launch(Dispatchers.Main) {
        rules.load()
        var receiver: BroadcastReceiver? = null
        combine(settings.settings.filterNotNull(), rules.rules) { s, r -> PhoneTool.Watch in s.enabledPhoneTools() && r.any { it.kind == WatchRule.Kind.BatteryBelow } }
            .distinctUntilChanged()
            .collect { on ->
                receiver?.let { runCatching { app.unregisterReceiver(it) } }
                receiver = null
                if (on) {
                    val watch = object : BroadcastReceiver() {
                        override fun onReceive(context: Context, intent: Intent) {
                            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).takeIf { it > 0 } ?: 100
                            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
                            if (level >= 0) koin.get<Messages4Events>().battery(level * 100 / scale, charging)
                        }
                    }
                    runCatching { ContextCompat.registerReceiver(app, watch, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED) }
                    receiver = watch
                }
            }
    }
    // Off means off: what waits to be forwarded goes, and nothing more is kept.
    scope.launch {
        settings.settings.filterNotNull().map { it.messages4.forward }.distinctUntilChanged().collect { on ->
            if (!on) runCatching { koin.get<NoticeForwarder>().clear() }
        }
    }
    scope.launch {
        settings.settings.filterNotNull().map { it.messages4.relay }.distinctUntilChanged().collect { on ->
            if (!on) runCatching { koin.get<RelayQueue>().clear() }
        }
    }
    // Once connected: forwarded notifications waiting, texts for Hermes waiting, and the texts kept on the gateway.
    scope.launch {
        val connection = koin.get<GatewayConnection>()
        var job: Job? = null
        connection.state.map { it is dev.hermeskotlin.core.connection.ConnectionState.Connected }.distinctUntilChanged().collect { up ->
            job?.cancel()
            if (up) job = launch {
                delay(3_000)
                koin.get<Messages4Events>().onConnected()
            }
        }
    }
}

/** Whether texts reach Luna at all: the relay is on, or the Watch rules tool is on with a rule for texts. */
internal fun messages4SmsReceiverOn(own: Messages4Settings, watchOn: Boolean, rules: List<WatchRule>): Boolean =
    own.relay || (watchOn && rules.any { it.kind == WatchRule.Kind.Sms })

internal fun messages4Enable(context: Context, component: Class<*>, on: Boolean) {
    val name = ComponentName(context, component)
    val state = if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
    if (context.packageManager.getComponentEnabledSetting(name) == state) return
    runCatching { context.packageManager.setComponentEnabledSetting(name, state, PackageManager.DONT_KILL_APP) }
}
