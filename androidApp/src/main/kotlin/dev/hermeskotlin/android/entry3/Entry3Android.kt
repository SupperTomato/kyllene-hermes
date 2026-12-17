package dev.hermeskotlin.android.entry3

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import dev.hermeskotlin.android.widget.HomeWidget
import dev.hermeskotlin.core.chat.AttentionTracker
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.ui.entry3.Entry3OverApps
import dev.hermeskotlin.ui.entry3.Entry3ShortcutPublisher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.koin.android.ext.koin.androidContext
import org.koin.core.Koin
import org.koin.dsl.bind
import org.koin.dsl.module

/** The Android app's round-3 entry objects; added to the app's modules. */
val entry3AndroidModule = module {
    single { Entry3AndroidOverApps(androidContext()) } bind Entry3OverApps::class
    single { Entry3Shortcuts(androidContext()) } bind Entry3ShortcutPublisher::class
}

/**
 * Starts round 3's entry points with the app (HermesApplication, one line): each part that listens for something is
 * off until its switch, and its manifest components are disabled meanwhile, so Android doesn't even wake the app for them.
 */
@OptIn(FlowPreview::class)
fun startEntryAutomation3(app: Application, koin: Koin) {
    val settings = koin.get<SettingsStore>()
    val scope = koin.get<CoroutineScope>()
    Entry3Triggers.followCharging(app, settings, scope)
    Entry3TaskerEvents.follow(app, koin.get(), koin.get(), scope)
    Entry3FloatingChat(app, koin.get(), koin.get(), settings).start()
    scope.launch(Dispatchers.Default) {
        settings.settings.filterNotNull().map(::entry3Components).distinctUntilChanged().collect { states ->
            for ((component, on) in states) enable(app, component, on)
            if (states[Entry3TaskerEventActivity::class.java] == false) Entry3TaskerHosts(app).forgetAll()
            Entry3Triggers.scheduleMeeting(app)
        }
    }
    // Shortcuts and widgets follow their switches (and App lock).
    scope.launch(Dispatchers.Default) {
        settings.settings.filterNotNull().map { Triple(it.entryAutomation3.copy(carDevices = emptyList(), carDeviceNames = emptyList()), it.appLock, 0) }
            .distinctUntilChanged().collect {
                koin.getOrNull<Entry3Shortcuts>()?.settingsChanged()
                runCatching { HomeWidget.redraw(app, koin.get()) }
                Entry3BotWidget.schedule(app)
            }
    }
    // The bot widget, when a chat starts or stops waiting on the user, or the connection comes back.
    scope.launch(Dispatchers.Default) {
        val attention = koin.get<AttentionTracker>()
        attention.waiting.map { it.keys }.distinctUntilChanged().debounce(3_000).collect { Entry3BotWidget.redraw(app) }
    }
    scope.launch(Dispatchers.Default) {
        koin.get<GatewayConnection>().state.map { it is ConnectionState.Connected }.distinctUntilChanged().collect { if (it) Entry3BotWidget.redraw(app) }
    }
}

/** Each listening component and whether [settings] turns it on. */
internal fun entry3Components(settings: AppSettings): Map<Class<*>, Boolean> {
    val own = settings.entryAutomation3
    return mapOf(
        Entry3BluetoothReceiver::class.java to own.carTrigger,
        Entry3CalendarChangedReceiver::class.java to own.meetingTrigger,
        Entry3ScreenReaderService::class.java to own.screenReadFallback,
        Entry3TaskerEventActivity::class.java to own.taskerEvents,
        Entry3TaskerQueryReceiver::class.java to own.taskerEvents,
    )
}

private fun enable(context: Context, component: Class<*>, on: Boolean) {
    val name = ComponentName(context, component)
    val state = if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
    if (context.packageManager.getComponentEnabledSetting(name) == state) return
    runCatching { context.packageManager.setComponentEnabledSetting(name, state, PackageManager.DONT_KILL_APP) }
}
