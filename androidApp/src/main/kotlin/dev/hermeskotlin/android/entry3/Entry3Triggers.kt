package dev.hermeskotlin.android.entry3

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.Application
import android.app.PendingIntent
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.CalendarContract
import android.provider.Settings
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dev.hermeskotlin.android.HeraldActivity
import dev.hermeskotlin.android.R
import dev.hermeskotlin.android.automation.tasker.AutomationPromptService
import dev.hermeskotlin.android.notify.VoiceCallKeeper
import dev.hermeskotlin.android.notify.openChat
import dev.hermeskotlin.android.wake.WakeCharging
import dev.hermeskotlin.core.automation.AutomationExit
import dev.hermeskotlin.core.automation.AutomationPrompt
import dev.hermeskotlin.core.entry3.Entry3Event
import dev.hermeskotlin.core.entry3.Entry3Trigger
import dev.hermeskotlin.core.entry3.entry3CarConnected
import dev.hermeskotlin.core.entry3.entry3CooledDown
import dev.hermeskotlin.core.entry3.entry3EndsOnDisconnect
import dev.hermeskotlin.core.entry3.entry3InChargingWindow
import dev.hermeskotlin.core.entry3.entry3IsCar
import dev.hermeskotlin.core.entry3.entry3MeetingEndedNow
import dev.hermeskotlin.core.entry3.entry3NextMeetingEnd
import dev.hermeskotlin.core.entry3.entry3On
import dev.hermeskotlin.core.entry3.entry3Prompt
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.EntryAutomation3CarAction
import dev.hermeskotlin.core.settings.SettingsStore
import dev.hermeskotlin.ui.voice.isVoiceChatActiveOrStarting
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.core.context.GlobalContext
import java.util.Calendar

/**
 * The context triggers on the phone (R3-17-1, R3-13-6): what fires them and what they do. Each is off until its switch,
 * uses only Android's own broadcasts and one alarm (never polling), and sends its prompt in the background through the
 * automation runner, at most once per cooldown. The reply comes as a notification that opens its chat.
 */
internal object Entry3Triggers {
    const val CHANNEL = "ea3_triggers"
    private const val PREFS = "ea3_triggers"
    private const val CAR_STARTED = "car_started_voice"
    private const val NOTE_REPLY = 7301
    private const val NOTE_CAR = 7302

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private fun settings(): AppSettings? = GlobalContext.getOrNull()?.getOrNull<SettingsStore>()?.settings?.value

    /** The stored settings, read from storage first when the process was just woken by a broadcast. */
    private suspend fun loaded(): AppSettings? {
        val store = GlobalContext.getOrNull()?.getOrNull<SettingsStore>() ?: return null
        return store.settings.value ?: withTimeoutOrNull(3_000) { store.settings.filterNotNull().first() }
    }

    fun createChannel(context: Context) {
        NotificationManagerCompat.from(context).createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName(context.getString(R.string.ea3_channel_triggers))
                .build(),
        )
    }

    /** Sends [trigger]'s prompt now, if its switch is on and its cooldown is over. A paid turn. */
    fun fire(context: Context, trigger: Entry3Trigger, eventTitle: String? = null) {
        val app = context.applicationContext
        scope.launch {
            val prefs = loaded() ?: return@launch
            val own = prefs.entryAutomation3
            if (!own.entry3On(trigger)) return@launch
            val store = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val now = System.currentTimeMillis()
            val last = store.getLong(trigger.key, 0L).takeIf { it > 0 }
            if (!entry3CooledDown(last, now, own.triggerCooldownMinutes)) return@launch
            store.edit().putLong(trigger.key, now).apply()
            val prompt = AutomationPrompt(own.entry3Prompt(trigger, eventTitle), timeoutMs = REPLY_WAIT_MS)
            AutomationPromptService.runOwn(app, prompt, speak = own.triggerReadAloud) { result -> tell(app, trigger, result) }
        }
    }

    /** The reply as a notification that opens its chat; only that a reply came while notifications hide their content. */
    @SuppressLint("MissingPermission") // Checked: areNotificationsEnabled.
    private fun tell(context: Context, trigger: Entry3Trigger, result: dev.hermeskotlin.core.automation.AutomationResult) {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        createChannel(context)
        val hide = settings()?.notifyHideContent == true
        val title = context.getString(
            when (trigger) {
                Entry3Trigger.Charging -> R.string.ea3_note_charging
                Entry3Trigger.Car -> R.string.ea3_note_car
                Entry3Trigger.Meeting -> R.string.ea3_note_meeting
            },
        )
        val text = when {
            hide -> context.getString(R.string.ea3_note_hidden)
            result.exit == AutomationExit.Ok -> result.text
            else -> context.getString(R.string.ea3_note_failed, result.text)
        }.take(MAX_TEXT)
        val note = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openChat(context, result.chatId, title))
            .build()
        runCatching { manager.notify(trigger.key, NOTE_REPLY, note) }
    }

    // --- Charging at night: WakeCharging's detection, while the app's process runs. ---

    fun followCharging(app: Application, settings: SettingsStore, scope: CoroutineScope) {
        val charging = WakeCharging(app)
        var started = false
        scope.launch(Dispatchers.Main) {
            settings.settings.filterNotNull().map { it.entryAutomation3.chargingTrigger }.distinctUntilChanged().collect { on ->
                if (!on || started) return@collect
                started = true
                charging.start()
                var before = charging.plugged.value
                charging.plugged.collect { plugged ->
                    val now = Calendar.getInstance()
                    val minute = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
                    val own = settings.settings.value?.entryAutomation3
                    if (plugged && !before && own != null && own.chargingTrigger && own.entry3InChargingWindow(minute)) fire(app, Entry3Trigger.Charging)
                    before = plugged
                }
            }
        }
    }

    // --- The car's Bluetooth audio ---

    /** A Bluetooth device connected or disconnected ([Entry3BluetoothReceiver]). */
    fun bluetooth(context: Context, intent: Intent) {
        val app = context.applicationContext
        val device: BluetoothDevice? = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION") intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
        val address = runCatching { device?.address }.getOrNull()
        val deviceClass = runCatching { device?.bluetoothClass?.deviceClass }.getOrNull()
        val connected = intent.action == BluetoothDevice.ACTION_ACL_CONNECTED
        scope.launch {
            val own = loaded()?.entryAutomation3 ?: return@launch
            if (!own.carTrigger || !own.entry3IsCar(address, deviceClass)) return@launch
            val store = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (connected) {
                when (own.entry3CarConnected()) {
                    EntryAutomation3CarAction.VoiceChat -> startCarVoice(app)
                    EntryAutomation3CarAction.Prompt -> fire(app, Entry3Trigger.Car)
                    null -> Unit
                }
            } else {
                val keeper = GlobalContext.getOrNull()?.getOrNull<VoiceCallKeeper>()
                val on = keeper?.holding == true || isVoiceChatActiveOrStarting()
                if (own.entry3EndsOnDisconnect(store.getBoolean(CAR_STARTED, false), on)) keeper?.end()
                store.edit().putBoolean(CAR_STARTED, false).apply()
                NotificationManagerCompat.from(app).cancel(NOTE_CAR)
            }
        }
    }

    /**
     * A hands-free voice chat for the car: started at once when Kyllene may draw over other apps (which lets it open its
     * screen from the background); otherwise a notification asks for the one tap Android requires before the microphone.
     */
    @SuppressLint("MissingPermission") // Checked: areNotificationsEnabled.
    private fun startCarVoice(context: Context) {
        if (isVoiceChatActiveOrStarting()) return
        val intent = carVoiceIntent(context)
        if (runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false) &&
            runCatching { context.startActivity(intent) }.isSuccess
        ) {
            return
        }
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        createChannel(context)
        val tap = PendingIntent.getActivity(context, NOTE_CAR, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val note = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.ea3_note_car_connected))
            .setContentText(context.getString(R.string.ea3_note_car_tap))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setAutoCancel(true)
            .setContentIntent(tap)
            .addAction(0, context.getString(R.string.ea3_note_car_start), tap)
            .build()
        runCatching { manager.notify(NOTE_CAR, note) }
    }

    private fun carVoiceIntent(context: Context): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse("hermes://voice-chat"), context, HeraldActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_CAR_VOICE, true)

    /** HeraldActivity opened the car's voice chat: the car's disconnecting may end it. */
    fun carVoiceOpened(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(CAR_STARTED, true).apply()
        NotificationManagerCompat.from(context).cancel(NOTE_CAR)
    }

    const val EXTRA_CAR_VOICE = "dev.hermeskotlin.entry3.CAR_VOICE"

    // --- A calendar event ending: one alarm at the next event's end, set again when the calendar changes. ---

    /** Sets the alarm for the next event to end, or clears it with the trigger off or no Calendar permission. */
    fun scheduleMeeting(context: Context) {
        val app = context.applicationContext
        scope.launch(Dispatchers.IO) {
            val own = loaded()?.entryAutomation3
            val alarms = app.getSystemService(AlarmManager::class.java) ?: return@launch
            val cancel = PendingIntent.getBroadcast(app, ALARM_CODE, Intent(app, Entry3MeetingAlarmReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val allowed = ContextCompat.checkSelfPermission(app, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
            if (own?.meetingTrigger != true || !allowed) {
                alarms.cancel(cancel)
                return@launch
            }
            val now = System.currentTimeMillis()
            val next = entry3NextMeetingEnd(readEvents(app, now), now)
            if (next == null) {
                alarms.cancel(cancel)
                return@launch
            }
            val intent = Intent(app, Entry3MeetingAlarmReceiver::class.java)
                .putExtra(EXTRA_EVENT_ID, next.id)
                .putExtra(EXTRA_EVENT_END, next.endMs)
                .putExtra(EXTRA_EVENT_TITLE, next.title)
            val pending = PendingIntent.getBroadcast(app, ALARM_CODE, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            // Not exact: a few minutes late in Doze is still \"just ended\", and needs no exact-alarm permission.
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.endMs, pending)
        }
    }

    /** The events ending within the trigger's horizon (the phone's calendars, as Calendar shows them). */
    private fun readEvents(context: Context, now: Long): List<Entry3Event> = runCatching {
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
            .appendPath((now - 24 * 3_600_000L).toString())
            .appendPath((now + dev.hermeskotlin.core.entry3.MEETING_HORIZON_MS).toString())
            .build()
        val columns = arrayOf(CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.TITLE, CalendarContract.Instances.END, CalendarContract.Instances.ALL_DAY)
        context.contentResolver.query(uri, columns, null, null, null)?.use { c ->
            buildList {
                while (c.moveToNext()) add(Entry3Event(c.getLong(0), c.getString(1), c.getLong(2), c.getInt(3) != 0))
            }
        }.orEmpty()
    }.getOrDefault(emptyList())

    /** The meeting alarm went off. */
    fun meetingAlarm(context: Context, intent: Intent) {
        val event = Entry3Event(
            intent.getLongExtra(EXTRA_EVENT_ID, 0L),
            intent.getStringExtra(EXTRA_EVENT_TITLE),
            intent.getLongExtra(EXTRA_EVENT_END, 0L),
        )
        if (event.endMs > 0 && entry3MeetingEndedNow(event, System.currentTimeMillis())) fire(context, Entry3Trigger.Meeting, event.title)
        scheduleMeeting(context)
    }

    private const val ALARM_CODE = 7310
    private const val EXTRA_EVENT_ID = "event_id"
    private const val EXTRA_EVENT_END = "event_end"
    private const val EXTRA_EVENT_TITLE = "event_title"

    /** How long a trigger's reply is waited for before it's left to its chat. */
    private const val REPLY_WAIT_MS = 5 * 60_000L
    private const val MAX_TEXT = 1_500
}

/**
 * Bluetooth connections, for the car trigger. Declared in the manifest (ACL_CONNECTED is one of the broadcasts Android
 * still delivers to one), disabled while the trigger is off; only the Bluetooth stack, which holds BLUETOOTH_CONNECT,
 * can send to it.
 */
class Entry3BluetoothReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != BluetoothDevice.ACTION_ACL_CONNECTED && intent.action != BluetoothDevice.ACTION_ACL_DISCONNECTED) return
        val pending = goAsync()
        Entry3Triggers.bluetooth(context, intent)
        // The work above runs on the app's scope; the receiver lets go after a moment for it to start.
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ pending.finish() }, 5_000)
    }
}

/** The meeting trigger's alarm (not exported: only its own PendingIntent reaches it). */
class Entry3MeetingAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Entry3Triggers.meetingAlarm(context, intent)
}

/** The calendar changed, or the phone restarted: the meeting alarm is set again. Disabled while the trigger is off. */
class Entry3CalendarChangedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_PROVIDER_CHANGED, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> Entry3Triggers.scheduleMeeting(context)
        }
    }
}
