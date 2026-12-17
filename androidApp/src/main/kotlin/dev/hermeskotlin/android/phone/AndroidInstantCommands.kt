package dev.hermeskotlin.android.phone

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import dev.hermeskotlin.android.R
import dev.hermeskotlin.android.notify.AppVisibility
import dev.hermeskotlin.core.phone.InstantCommand
import dev.hermeskotlin.core.phone.InstantCommandRunner
import dev.hermeskotlin.core.settings.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * The instant commands on Android ([InstantCommand]): each hands its intent to the clock, phone, maps, music app or
 * the app named, or works the flashlight, the volume or the media keys itself, and says what it did in the app's
 * language. The user asked for it in their own words, so nothing asks first. An app is only started while Kyllene (or
 * its assistant panel) is in front, as Android allows; otherwise, and when it can't be done here (no contact by that
 * name, no clock app), the words go to Hermes instead.
 */
class AndroidInstantCommands(
    private val context: Context,
    private val settings: SettingsStore,
    private val visibility: AppVisibility,
) : InstantCommandRunner {

    override fun enabled(): Boolean = settings.settings.value?.instantCommands == true

    override suspend fun run(command: InstantCommand): String? = withContext(Dispatchers.Main.immediate) {
        runCatching { runHere(command) }.getOrNull()
    }

    private fun inFront() = visibility.visible.value || visibility.assistant.value

    private fun runHere(command: InstantCommand): String? = when (command) {
        is InstantCommand.Timer -> {
            val intent = Intent(AlarmClock.ACTION_SET_TIMER)
                .putExtra(AlarmClock.EXTRA_LENGTH, command.seconds)
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            command.label?.let { intent.putExtra(AlarmClock.EXTRA_MESSAGE, it) }
            start(intent)?.let {
                val label = command.label
                if (label == null) text(R.string.pt2_instant_timer, length(command.seconds)) else text(R.string.pt2_instant_timer_label, length(command.seconds), label)
            }
        }
        is InstantCommand.Alarm -> {
            val intent = Intent(AlarmClock.ACTION_SET_ALARM)
                .putExtra(AlarmClock.EXTRA_HOUR, command.hour)
                .putExtra(AlarmClock.EXTRA_MINUTES, command.minute)
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            command.label?.let { intent.putExtra(AlarmClock.EXTRA_MESSAGE, it) }
            val time = "%d:%02d".format(Locale.ROOT, command.hour, command.minute)
            start(intent)?.let {
                val label = command.label
                if (label == null) text(R.string.pt2_instant_alarm, time) else text(R.string.pt2_instant_alarm_label, time, label)
            }
        }
        is InstantCommand.Dismiss -> {
            // Dismissing a timer came in Android 9.
            if (command.timer && Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
                null
            } else {
                val intent = Intent(if (command.timer) AlarmClock.ACTION_DISMISS_TIMER else AlarmClock.ACTION_DISMISS_ALARM)
                if (!command.timer) intent.putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, AlarmClock.ALARM_SEARCH_MODE_NEXT)
                start(intent)?.let { text(if (command.timer) R.string.pt2_instant_dismiss_timer else R.string.pt2_instant_dismiss_alarm) }
            }
        }
        is InstantCommand.Torch -> torch(command.on)?.let { text(if (command.on) R.string.pt2_instant_torch_on else R.string.pt2_instant_torch_off) }
        is InstantCommand.Volume -> {
            if (!changeMediaVolume(context, command.up, command.percent, command.mute)) {
                null
            } else {
                when {
                    command.mute == true -> text(R.string.pt2_instant_muted)
                    command.mute == false -> text(R.string.pt2_instant_unmuted)
                    else -> text(R.string.pt2_instant_volume, mediaVolumePercent(context) ?: command.percent ?: 0)
                }
            }
        }
        is InstantCommand.Media -> {
            val (key, said) = when (command.action) {
                InstantCommand.MediaAction.Play -> KeyEvent.KEYCODE_MEDIA_PLAY to R.string.pt2_instant_media_play
                InstantCommand.MediaAction.Pause -> KeyEvent.KEYCODE_MEDIA_PAUSE to R.string.pt2_instant_media_pause
                InstantCommand.MediaAction.Next -> KeyEvent.KEYCODE_MEDIA_NEXT to R.string.pt2_instant_media_next
                InstantCommand.MediaAction.Previous -> KeyEvent.KEYCODE_MEDIA_PREVIOUS to R.string.pt2_instant_media_previous
            }
            pressMediaKey(context, key)
            text(said)
        }
        is InstantCommand.Call -> {
            val (name, number) = if (command.number) command.who to command.who else contact(command.who) ?: (null to null)
            // The dialer with the number in it: the user presses call, as Kyllene may not place calls itself.
            number?.let { start(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", it, null))) }?.let { text(R.string.pt2_instant_call, name ?: it) }
        }
        is InstantCommand.Navigate -> {
            val query = Uri.encode(command.place)
            val directions = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$query&mode=${if (command.walking) "w" else "d"}"))
            val intent = if (directions.resolveActivity(context.packageManager) != null) directions else Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$query"))
            start(intent)?.let { text(R.string.pt2_instant_navigate, command.place) }
        }
        is InstantCommand.Play -> start(playFromSearch(command.query, null, null, null))?.let { text(R.string.pt2_instant_play, command.query) }
        is InstantCommand.OpenApp -> app(command.name)?.let { (label, component) ->
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(component)
                .addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            start(intent)?.let { text(R.string.pt2_instant_open, label) }
        }
    }

    /** Starts [intent] while Kyllene is in front and something takes it; null otherwise. */
    private fun start(intent: Intent): Unit? {
        if (!inFront()) return null
        if (intent.resolveActivity(context.packageManager) == null) return null
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(intent) }.getOrNull()
    }

    private fun torch(on: Boolean): Unit? {
        val camera = context.getSystemService(CameraManager::class.java) ?: return null
        val id = runCatching {
            camera.cameraIdList.firstOrNull { camera.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
        }.getOrNull() ?: return null
        return runCatching { camera.setTorchMode(id, on) }.getOrNull()
    }

    /** The one contact named [who] and their number: a whole-name match first, then a name that starts so. */
    private fun contact(who: String): Pair<String, String>? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null
        val rows = mutableListOf<Pair<String, String>>()
        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER, ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY),
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
            arrayOf("%$who%"),
            "${ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY} DESC",
        )?.use { c ->
            while (c.moveToNext() && rows.size < MAX_ROWS) {
                val name = c.getString(0) ?: continue
                val number = c.getString(1) ?: continue
                rows += name to number
            }
        }
        val wanted = who.lowercase(Locale.ROOT)
        val exact = rows.filter { it.first.lowercase(Locale.ROOT) == wanted }
        val picks = exact.ifEmpty { rows.filter { it.first.lowercase(Locale.ROOT).split(' ').any { part -> part == wanted } } }
        // Several people by that name: Hermes asks which, rather than ringing the wrong one.
        return picks.firstOrNull()?.takeIf { first -> picks.all { it.first == first.first } }
    }

    /** The one app on the home screen by that name, as Open does: an exact name first, then one that contains it. */
    private fun app(name: String): Pair<String, ComponentName>? {
        val manager = context.packageManager
        val icons = manager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.loadLabel(manager).toString() to ComponentName(it.activityInfo.packageName, it.activityInfo.name) }
        val wanted = name.lowercase(Locale.ROOT)
        val exact = icons.filter { it.first.lowercase(Locale.ROOT) == wanted }
        return exact.ifEmpty { icons.filter { it.first.lowercase(Locale.ROOT).contains(wanted) } }.singleOrNull()
    }

    private fun length(seconds: Int): String {
        val h = seconds / 3600
        val m = seconds % 3600 / 60
        val s = seconds % 60
        return listOfNotNull(
            h.takeIf { it > 0 }?.let { context.getString(R.string.phone_hours_short, it) },
            m.takeIf { it > 0 }?.let { context.getString(R.string.phone_minutes_short, it) },
            s.takeIf { it > 0 }?.let { context.getString(R.string.phone_seconds_short, it) },
        ).joinToString(" ")
    }

    private fun text(id: Int, vararg args: Any): String = context.getString(id, *args)

    private companion object {
        const val MAX_ROWS = 20
    }
}
