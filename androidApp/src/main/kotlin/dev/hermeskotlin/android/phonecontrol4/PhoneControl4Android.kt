package dev.hermeskotlin.android.phonecontrol4

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.app.KeyguardManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dev.hermeskotlin.android.LunaActivity
import dev.hermeskotlin.android.R
import dev.hermeskotlin.android.phone.PhoneConfirmations
import dev.hermeskotlin.android.phone.PhoneToolUploads
import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.phone.enabledPhoneTools
import dev.hermeskotlin.core.phonecontrol4.ControlBackend
import dev.hermeskotlin.core.phonecontrol4.ControlEnd
import dev.hermeskotlin.core.phonecontrol4.ControlHost
import dev.hermeskotlin.core.phonecontrol4.ControlRisk
import dev.hermeskotlin.core.phonecontrol4.ControlSession
import dev.hermeskotlin.core.phonecontrol4.ControlWay
import dev.hermeskotlin.core.phonecontrol4.PhoneControl4Device
import dev.hermeskotlin.core.phonecontrol4.PhoneControl4Live
import dev.hermeskotlin.core.phonecontrol4.PhoneControl4Runner
import dev.hermeskotlin.core.phonecontrol4.PhoneControl4Sessions
import dev.hermeskotlin.core.phonecontrol4.PhoneControl4Settings
import dev.hermeskotlin.core.phonecontrol4.ShizukuState
import dev.hermeskotlin.core.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.koin.core.Koin
import org.koin.core.context.GlobalContext
import org.koin.dsl.module

/** Screen control's long-lived pieces: the sessions, Shizuku's link (full build), the settings page's view of them. */
internal val phoneControl4Module = module {
    single { PhoneControl4Sessions { System.currentTimeMillis() } }
    single { PhoneControl4Ways(get()) }
    single<PhoneControl4Device> { AndroidPhoneControl4Device(get(), get(), get()) }
}

/** Shizuku's link, made the first time it's needed; null in the foss build. */
internal class PhoneControl4Ways(context: Context) {
    private val made = lazy { phoneControl4Shizuku(context.applicationContext) }
    val shizuku: PhoneControl4Shizuku? by made

    /** Lets go of Shizuku's service, without making the link just for that. */
    fun release() {
        if (made.isInitialized()) runCatching { made.value?.release() }
    }
}

/**
 * Starts screen control's watchers with the app (HermesApplication, one line): the control service's component follows
 * its switch (disabled, so not even listed under Accessibility, until it's on), a session ends when its tool or both ways
 * are switched off, and a session running shows its notification with Stop and ends on a lock or when its time is up.
 */
fun startPhoneControl4(app: Application, koin: Koin) {
    koin.loadModules(listOf(phoneControl4Module))
    val settings = koin.get<SettingsStore>()
    val scope = koin.get<CoroutineScope>()
    val sessions = koin.get<PhoneControl4Sessions>()
    val ways = koin.get<PhoneControl4Ways>()
    scope.launch(Dispatchers.Default) {
        settings.settings.filterNotNull().map { it.phoneControl4.accessibility }.distinctUntilChanged().collect { on ->
            phoneControl4Enable(app, PhoneControl4Service::class.java, on)
        }
    }
    scope.launch(Dispatchers.Default) {
        settings.settings.filterNotNull().map { (PhoneTool.Control in it.enabledPhoneTools()) to it.phoneControl4 }.distinctUntilChanged().collect { (tool, own) ->
            if (!tool || !own.anyWay) sessions.end(ControlEnd.SwitchedOff)
            if (!own.accessibility) sessions.active.value?.takeIf { it.way == ControlWay.Accessibility }?.let { sessions.end(ControlEnd.SwitchedOff, it.id) }
            if (!own.shizuku) {
                sessions.active.value?.takeIf { it.way == ControlWay.Shizuku }?.let { sessions.end(ControlEnd.SwitchedOff, it.id) }
                ways.release()
            }
        }
    }
    scope.launch(Dispatchers.Main) {
        sessions.active.map { it?.id }.distinctUntilChanged().collectLatest { id ->
            val session = sessions.active.value?.takeIf { it.id == id }
            PhoneControl4Live.active.value = session != null
            val notice = PhoneControl4Notice(app)
            if (session == null) {
                notice.cancel()
                return@collectLatest
            }
            val screenOff = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    sessions.end(ControlEnd.Locked, session.id)
                }
            }
            ContextCompat.registerReceiver(app, screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
            val awake = phoneControl4KeepAwake(app, session.endsAt - System.currentTimeMillis())
            try {
                notice.show(session)
                delay((session.endsAt - System.currentTimeMillis()).coerceAtLeast(0))
                sessions.end(ControlEnd.TimeUp, session.id)
            } finally {
                runCatching { app.unregisterReceiver(screenOff) }
                runCatching { if (awake?.isHeld == true) awake.release() }
            }
        }
    }
}

internal fun phoneControl4Enable(context: Context, component: Class<*>, on: Boolean) {
    val name = ComponentName(context, component)
    val state = if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
    if (context.packageManager.getComponentEnabledSetting(name) == state) return
    runCatching { context.packageManager.setComponentEnabledSetting(name, state, PackageManager.DONT_KILL_APP) }
}

/**
 * The screen kept on while a session runs, so the agent's work isn't cut short by the screen's timeout and the user
 * sees what it does. Released when the session ends; pressing the power button still turns the screen off, which ends it.
 */
@SuppressLint("WakelockTimeout")
private fun phoneControl4KeepAwake(context: Context, ms: Long): PowerManager.WakeLock? = runCatching {
    val power = context.getSystemService(PowerManager::class.java) ?: return null
    @Suppress("DEPRECATION")
    power.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK, "luna:phonecontrol4").apply {
        setReferenceCounted(false)
        acquire(ms.coerceIn(1_000, 60 * 60_000L))
    }
}.getOrNull()

/** The notification a session shows while it runs: who controls the screen, how long is left, and Stop. */
internal class PhoneControl4Notice(private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)

    fun channelOn(): Boolean {
        createChannel()
        return manager.areNotificationsEnabled() &&
            manager.getNotificationChannelCompat(CHANNEL)?.importance != NotificationManagerCompat.IMPORTANCE_NONE
    }

    private fun createChannel() {
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.pc4_channel_name), NotificationManager.IMPORTANCE_LOW).apply {
                description = context.getString(R.string.pc4_channel_description)
                setShowBadge(false)
            },
        )
    }

    @SuppressLint("MissingPermission") // Checked before a session starts (channelOn); without it Android drops this.
    fun show(session: ControlSession) {
        createChannel()
        val stop = PendingIntent.getBroadcast(
            context, 0, Intent(context, PhoneControl4StopReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val open = PendingIntent.getActivity(
            context, ID,
            Intent(context, LunaActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val way = context.getString(if (session.way == ControlWay.Accessibility) R.string.pc4_way_accessibility else R.string.pc4_way_shizuku)
        val text = context.getString(R.string.pc4_running_text, way)
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(context, R.color.notification_accent))
            .setContentTitle(context.getString(R.string.pc4_running_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            // The time left, counting down.
            .setWhen(session.endsAt)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setContentIntent(open)
            // Swiped away (Android 14 lets ongoing ones go): that's Stop too.
            .setDeleteIntent(stop)
            .addAction(0, context.getString(R.string.pc4_stop), stop)
            .build()
        runCatching { manager.notify(TAG, ID, notification) }
    }

    fun cancel() = manager.cancel(TAG, ID)

    private companion object {
        const val CHANNEL = "phone_control"
        const val TAG = "phone_control"
        const val ID = 4_204
    }
}

/** Stop in the session's notification, or the notification swiped away. */
class PhoneControl4StopReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        GlobalContext.getOrNull()?.getOrNull<PhoneControl4Sessions>()?.end(ControlEnd.Stopped)
    }
}

/** Turns the screen on (when it dimmed) and closes at once; it never shows over the lock screen or dismisses it. */
class PhoneControl4WakeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        finish()
    }
}

/**
 * `phone_control` on Android (Tools3Runner calls this with one line): the steps run through [PhoneControl4Runner], which
 * asks for the session and again before a risky step through Luna's usual questions ([confirmations], asked every time).
 */
internal class PhoneControl4Tool(
    private val context: Context,
    private val confirmations: PhoneConfirmations,
    private val uploads: PhoneToolUploads?,
) : ControlHost {
    private val koin get() = GlobalContext.get()
    private val store get() = koin.get<SettingsStore>()

    suspend fun run(args: JsonObject, session: String): JsonElement =
        PhoneControl4Runner(this, koin.get()).run(args, session.ifEmpty { "-" })

    override fun settings(): PhoneControl4Settings = store.settings.value?.phoneControl4 ?: PhoneControl4Settings()

    override val lunaApp: String get() = context.packageName

    override fun backend(): ControlBackend {
        val own = settings()
        val shizuku = koin.get<PhoneControl4Ways>().shizuku
        val shizukuState = if (own.shizuku) shizuku?.state() ?: ShizukuState.NotInBuild else null
        return when {
            own.accessibility && PhoneControl4Service.active != null -> AccessibilityControl(context, uploads)
            shizuku != null && shizukuState == ShizukuState.Ready -> ShizukuControl(context, shizuku, uploads)
            !own.anyWay -> throw PhoneToolException(
                "Screen control has no way to the screen yet: the user turns on Luna's control service or Shizuku in Settings › Phone › Screen control.",
            )
            own.accessibility && !own.shizuku -> throw PhoneToolException(
                "Luna's control service is off in Android's Accessibility settings: the user turns it on from Settings › Phone › Screen control.",
            )
            else -> throw PhoneToolException(
                when (shizukuState) {
                    ShizukuState.NotInBuild -> "This build of Luna has no Shizuku; the user can turn on Luna's control service instead."
                    ShizukuState.NotInstalled -> "Shizuku isn't installed on the phone."
                    ShizukuState.NotRunning -> "Shizuku isn't running: the user starts it in the Shizuku app."
                    ShizukuState.TooOld -> "Shizuku is too old: Luna needs version 11 or later."
                    ShizukuState.NeedsPermission -> "Luna isn't allowed in Shizuku yet: the user allows it from Settings › Phone › Screen control."
                    else -> "Neither way to the screen is ready."
                },
            )
        }
    }

    override fun locked(): Boolean {
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        val power = context.getSystemService(PowerManager::class.java)
        return keyguard?.isKeyguardLocked == true || power?.isInteractive == false
    }

    override suspend fun askSession(minutes: Int, way: ControlWay) {
        // No Stop to show, no session: the user must always be able to end it from the notification.
        if (!withContext(Dispatchers.Main) { PhoneControl4Notice(context).channelOn() }) {
            throw PhoneToolException("Luna's notifications are off, so it couldn't show Stop while it controls the screen; the user turns them on first.")
        }
        val name = confirmations.text(if (way == ControlWay.Accessibility) R.string.pc4_way_accessibility else R.string.pc4_way_shizuku)
        confirmations.confirm(
            PhoneTool.Control,
            confirmations.text(R.string.pc4_q_session, minutes, name),
            confirmations.text(R.string.pc4_q_session_title),
            always = true,
        ) { }
    }

    override suspend fun askRisk(risk: ControlRisk, what: String, app: String?) {
        val title = confirmations.text(
            when (risk) {
                ControlRisk.Send -> R.string.pc4_q_send_title
                ControlRisk.Pay -> R.string.pc4_q_pay_title
                ControlRisk.Delete -> R.string.pc4_q_delete_title
                ControlRisk.Install -> R.string.pc4_q_install_title
                ControlRisk.SystemSettings -> R.string.pc4_q_settings_title
            },
        )
        confirmations.confirm(PhoneTool.Control, confirmations.text(R.string.pc4_q_risk, what, appLabel(app)), title, always = true) { }
    }

    private fun appLabel(app: String?): String = app?.let {
        runCatching { context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(it, 0)).toString() }.getOrDefault(it)
    } ?: "?"
}

/** The settings page's view of screen control (PhoneControl4Settings.kt in shared/ui reads it from Koin). */
internal class AndroidPhoneControl4Device(
    private val context: Context,
    override val sessions: PhoneControl4Sessions,
    private val ways: PhoneControl4Ways,
) : PhoneControl4Device {
    override fun serviceOn(): Boolean = PhoneControl4Service.active != null

    override fun openAccessibilitySettings() {
        runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    override fun shizukuState(): ShizukuState = ways.shizuku?.state() ?: ShizukuState.NotInBuild

    override fun requestShizuku() {
        ways.shizuku?.requestPermission()
    }

    override fun openShizuku() {
        val launch = context.packageManager.getLaunchIntentForPackage(SHIZUKU_APP)
        val intent = launch ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/"))
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    override fun stop() = sessions.end(ControlEnd.Stopped)

    override suspend fun apps(): List<Pair<String, String>> = withContext(Dispatchers.IO) {
        runCatching {
            val packages = context.packageManager
            packages.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), PackageManager.MATCH_ALL)
                .map { it.activityInfo.packageName to it.loadLabel(packages).toString() }
                .filter { (id, _) -> id != context.packageName }
                .distinctBy { it.first }
                .sortedBy { it.second.lowercase() }
        }.getOrDefault(emptyList())
    }

    private companion object {
        const val SHIZUKU_APP = "moe.shizuku.privileged.api"
    }
}
