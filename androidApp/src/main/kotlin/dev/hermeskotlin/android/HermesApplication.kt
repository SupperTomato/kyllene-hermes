package dev.hermeskotlin.android

import android.app.Application
import android.content.Intent
import android.content.res.Configuration
import androidx.core.content.edit
import dev.hermeskotlin.android.assist.KEY_ASSISTANT_LAUNCH
import dev.hermeskotlin.android.assist.PREF_WINDOW_NAME
import dev.hermeskotlin.android.notify.AppVisibility
import dev.hermeskotlin.android.notify.BatterySaver
import dev.hermeskotlin.android.notify.BotNotifier
import dev.hermeskotlin.android.notify.ChatNotifications
import dev.hermeskotlin.android.notify.ChatNotifier
import dev.hermeskotlin.android.notify.RoomNotifier
import dev.hermeskotlin.android.notify.VoiceCallKeeper
import dev.hermeskotlin.android.notify.WatchNotifier
import dev.hermeskotlin.android.phone.PhoneConfirmations
import dev.hermeskotlin.android.notify.notifyModule
import dev.hermeskotlin.android.notify.notify3Module
import dev.hermeskotlin.android.notify.startNotifications3
import dev.hermeskotlin.android.notify.Notify3Gate
import dev.hermeskotlin.android.phone.Geofences
import dev.hermeskotlin.android.push.PushListener
import dev.hermeskotlin.android.wear.WearCompanion
import dev.hermeskotlin.android.wear.WearRequests
import dev.hermeskotlin.android.wear.wearModule
import dev.hermeskotlin.android.wear.wearPlatformModule
import dev.hermeskotlin.android.speech.speechEnginesPlatformModule
import dev.hermeskotlin.core.chat.ChatHost
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.android.widget.HomeWidgets
import dev.hermeskotlin.android.wake.PhoneWake
import dev.hermeskotlin.android.wake.startLaterRepliesAloud
import dev.hermeskotlin.core.phone.PhoneToolsBridge
import dev.hermeskotlin.core.push.PushSetup
import dev.hermeskotlin.core.settings.AppLockTimer
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.core.wear.WatchRelay
import dev.hermeskotlin.ui.applyAppLanguage
import dev.hermeskotlin.ui.di.sharedModules
import dev.hermeskotlin.ui.handOverStoredLanguage
import kotlinx.coroutines.flow.first
import dev.hermeskotlin.ui.systemKeepsAppLanguage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.koin.android.ext.android.get
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.GlobalContext
import org.koin.core.context.startKoin

class HermesApplication : Application() {

    /** App lock's state lives as long as the process, so a recreated activity isn't a cold start. */
    val appLock = AppLockTimer()

    /**
     * A link or share that came in while App lock was locked; it opens once the user unlocks. Kept here,
     * not on the activity, so a rotation or theme change under the lock doesn't drop it.
     */
    var heldIntent: Intent? = null

    /**
     * In-process handoff flag for direct assistant voice launches: ensures [LunaActivity] still starts
     * a fresh voice conversation if Android brings the existing `singleTask` activity forward without
     * delivering `onNewIntent` extras (e.g. via `startAssistantActivity` on an alias-launched task).
     */
    @Volatile
    var pendingAssistantFreshVoice: Boolean = false

    override fun onCreate() {
        super.onCreate()
        val koin = startKoin {
            androidContext(this@HermesApplication)
            modules(sharedModules + notifyModule + notify3Module + dev.hermeskotlin.android.approvals3.approvals3AndroidModule + wearModule + wearPlatformModule + speechEnginesPlatformModule + dev.hermeskotlin.android.proactive.proactiveAndroidModule + dev.hermeskotlin.android.entry3.entry3AndroidModule + dev.hermeskotlin.android.push4.push4AndroidModule + dev.hermeskotlin.android.listen4.listen4AndroidModule + dev.hermeskotlin.android.listen4.listen4PlatformModule + dev.hermeskotlin.android.car4.car4Module)
        }.koin
        // Crashes kept on the phone for the next launch to show (AndroidCrashCatcher.kt); first, to catch the rest.
        installAndroidCrashCatcher(this, koin, BuildConfig.VERSION_NAME)
        slowHeartbeatWhenUnused(koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get(), koin.get())
        koin.get<WearRequests>().start()
        val wear = koin.get<WearCompanion>()
        wear.start()
        // Wear OS watches (in `full`) ring along with the phone.
        koin.get<ChatNotifications>().alsoRings = ChatNotifications.AllRings(listOfNotNull(wear.ringer))
        koin.get<ChatNotifier>().start()
        koin.get<BotNotifier>().start()
        koin.get<RoomNotifier>().start()
        koin.get<WatchNotifier>().start()
        // Round 3: categories, quiet hours, bubbles, Stop/Steer, Kanban and hook alerts (Notify3Module.kt).
        startNotifications3(koin)
        // push4: the connector's push, the profile list, the push log, proposal buttons (push4/Push4Android.kt).
        dev.hermeskotlin.android.push4.startPush4(koin)
        // Round 3 approvals and calls: emergency stop, reminders, call extras (approvals3/Approvals3Android.kt).
        dev.hermeskotlin.android.approvals3.startApprovals3(koin)
        koin.get<PushSetup>().start()
        koin.get<PushListener>().start()
        koin.get<PhoneToolsBridge>().start()
        // Phone tools through the official connector, the people list, daily Health summaries (all off until turned on).
        dev.hermeskotlin.android.phone.startPhoneAccess(this, koin)
        // Round-3 phone tools: alarms Luna keeps are set again after a restart (PhoneTools3Android.kt).
        dev.hermeskotlin.android.phone.startPhoneTools3(this, koin)
        // Android forgets proximity alerts on a restart; a restart or an update wakes Luna to arm them again.
        koin.get<Geofences>().start()
        HomeWidgets(this, koin.get(), koin.get()).start()
        // The wake phrase: off unless turned on in Settings › Voice.
        PhoneWake(this, koin.get(), koin.get(), koin.get(), koin.get()).start()
        // Live calls: music in the gaps, the screen off at the ear, pausing for phone calls.
        dev.hermeskotlin.android.voice.LiveCalls3Android.install(this)
        // Read background results aloud: off unless turned on in Settings › Voice.
        startLaterRepliesAloud(koin, koin.get())
        // The earphones' button starts Talk out of view: off unless turned on in Settings › Voice (TalkHeadsetAndroid.kt).
        dev.hermeskotlin.android.voice.startTalkHeadsetBackground(this, koin)
        // The ways in for automations (headset button, selection menu, ask bar, Tasker): off unless turned on in Settings › Phone.
        dev.hermeskotlin.android.automation.AutomationEntryPoints(this, koin.get(), koin.get()).start()
        followLanguageSetting(koin.get(), koin.get())
        // Kokoro on this phone reads replies: Hermes's voice moves to This phone once, in `full` only (Kokoro4PhoneVoice.kt).
        dev.hermeskotlin.core.voice.engines.kokoro4SwitchToPhoneOnce(koin.get(), koin.get(), koin.getOrNull<dev.hermeskotlin.core.voice.engines.KokoroVoice>() != null)
        followAssistantLaunchSetting(koin.get(), koin.get())
        // Scheduled-job results from local alarms: off unless turned on in Settings › Notifications.
        dev.hermeskotlin.android.notify.CronAlarms(this, koin.get(), koin.get(), koin.get(), koin.get()).start()
        // Screen-off for private profiles, and the background refresh of chats (Settings › Chats; off by default).
        dev.hermeskotlin.android.chats3.Chats3Android(this, koin.get(), koin.get()).start()
        // Context triggers, Tasker events, shortcuts, widgets, the floating chat: all off until turned on (entry3/Entry3Android.kt).
        dev.hermeskotlin.android.entry3.startEntryAutomation3(this, koin)
        // The Hermes keyboard and the talk key: their components stay disabled until turned on (sensitivecontrol/).
        dev.hermeskotlin.android.sensitivecontrol.startSensitiveControl(this, koin)
        // Other apps' audio (listen4): its consent screen and capture service stay disabled until turned on.
        dev.hermeskotlin.android.listen4.startListen4(this, koin)
        dev.hermeskotlin.android.messages4.startMessages4(this, koin)
        // Screen control for the agent: its service stays disabled and nothing runs until turned on (phonecontrol4/).
        dev.hermeskotlin.android.phonecontrol4.startPhoneControl4(this, koin)
        // Wearables (wear3): the Bluetooth voice pendant's link, off unless turned on in Settings › Connected devices.
        koin.get<dev.hermeskotlin.android.wear3.Wear3Pendants>().start()
        // Settings › Appearance › Pet over other apps: starts the floating pet only once it is turned on.
        dev.hermeskotlin.android.appearance3.Appearance3PetOverlay(this, koin.get(), koin.get()).start()
        // The Now, Chats, Tasks and Scheduled widgets: redrawn when the app has fresh data, only while one is placed (widget/Widgets4.kt).
        dev.hermeskotlin.android.widget.Widgets4.start(this, koin)
        // Host health alerts: a 15-minute inexact alarm only while turned on in Settings › Notifications (ops4/Ops4HostAlertsAndroid.kt).
        dev.hermeskotlin.android.ops4.Ops4HostAlertsAndroid.start(this, koin)
        // Do Not Disturb during voice calls, and putting it back after a crash: off unless turned on in Settings › Voice (handsfree4).
        dev.hermeskotlin.android.voice.Handsfree4CallQuietAndroid.start(this, koin)
        // Android Auto (car4): its connection watched, so replies are made for the car only while it's on (car4/).
        dev.hermeskotlin.android.car4.startCar4(this)
    }

    /** Mirrors the assistant launch preference for synchronous cold-start reads in LunaAssistSession. */
    private fun followAssistantLaunchSetting(settings: SettingsStore, scope: CoroutineScope) {
        scope.launch {
            settings.settings.filterNotNull().map { it.assistantLaunch }.distinctUntilChanged().collect { mode ->
                getSharedPreferences(PREF_WINDOW_NAME, MODE_PRIVATE).edit { putString(KEY_ASSISTANT_LAUNCH, mode.name) }
            }
        }
    }

    /**
     * With no screen of Luna in sight (the call screen counts, and the assistant panel over another app) and no
     * voice chat, call or watch turn on, nobody waits on the socket: its heartbeat slows down
     * ([GatewayConnection.setIdle]), so Notifications anywhere doesn't wake the phone every few seconds all night. Idle
     * from the start, so a process woken after a reboot or by a push keeps its socket quiet.
     *
     * While Battery Saver has paused Notifications anywhere ([BatterySaver.paused]) the socket is closed too, once no
     * turn is running either, and opened again when Luna is used or Battery Saver ends.
     */
    private fun slowHeartbeatWhenUnused(
        connection: GatewayConnection,
        visibility: AppVisibility,
        voice: VoiceCallKeeper,
        watch: WatchRelay,
        saver: BatterySaver,
        host: ChatHost,
        scope: CoroutineScope,
    ) {
        scope.launch(Dispatchers.Main.immediate) {
            val unused = combine(visibility.visible, visibility.assistant, voice.held, dev.hermeskotlin.android.car4.Car4Presence.orBusy(watch.busy)) { inSight, panel, talking, watchTurn ->
                !(inSight || panel || talking || watchTurn)
            }
            // A turn in the open chat still needs the socket to finish, in sight or not.
            val turnRunning = host.session.flatMapLatest { it?.state?.map { chat -> chat.running } ?: flowOf(false) }
            combine(unused, saver.paused, turnRunning) { idle, paused, running -> idle to (idle && paused && !running) }
                .distinctUntilChanged()
                .collectLatest { (idle, paused) ->
                    // A screen rebuilt (rotation, night mode) stops before its new copy starts: going idle waits a
                    // moment, so that gap doesn't wake the heartbeat for a ping.
                    if (idle) delay(2_000)
                    connection.setIdle(idle)
                    connection.setPaused(paused)
                }
        }
    }

    /**
     * Android 12 and older: Settings › Language is the app's own setting, and text read outside the screens
     * (notifications, shortcuts) follows it too, from the moment the stored settings are read. Android 13 and
     * later apply the per-app language to the whole process themselves, and take over one picked before the update.
     */
    private fun followLanguageSetting(settings: SettingsStore, scope: CoroutineScope) {
        if (systemKeepsAppLanguage) {
            scope.launch(Dispatchers.Main) {
                val stored = settings.settings.filterNotNull().first().language
                if (handOverStoredLanguage(this@HermesApplication, stored)) settings.update { it.copy(language = null) }
            }
            return
        }
        scope.launch(Dispatchers.Main) {
            settings.settings.filterNotNull().map { it.language }.distinctUntilChanged().collect {
                applyAppLanguage(this@HermesApplication, it)
                renameChannels()
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // A change of the phone's own language resets the process's; the picked one goes back over it.
        if (!systemKeepsAppLanguage) get<SettingsStore>().settings.value?.let { applyAppLanguage(this, it.language) }
        renameChannels()
    }

    /** A new language: the notification channels take its names, as Settings › Notifications lists them. */
    private fun renameChannels() {
        GlobalContext.getOrNull()?.run {
            get<ChatNotifications>().createChannels()
            get<Notify3Gate>().createChannels()
            get<PhoneConfirmations>().createChannel()
        }
    }
}
