package dev.hermeskotlin.ui.chat

import android.app.Activity
import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.MediaStore
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import dev.hermeskotlin.core.phone.tools3.PhoneActionTile
import dev.hermeskotlin.core.phone.tools3.PhoneActionTile.Kind
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId

@Composable
internal actual fun rememberPhoneTileRunner(): PhoneTileRunner {
    val context = LocalContext.current
    return remember(context) { AndroidPhoneTileRunner(context) }
}

/**
 * A tile's action through the phone's own apps, filled in for the user to finish: the dialer with the number (no
 * call is placed), the messages or mail app with the text (not sent), the clock app's alarm or timer screen, the
 * calendar's new event, the music app's search, an app by its name, the flashlight, the share sheet.
 */
class AndroidPhoneTileRunner(private val context: Context) : PhoneTileRunner {
    override val mapsByGeo: Boolean = true

    override fun supports(kind: Kind): Boolean = true

    override fun run(tile: PhoneActionTile) {
        runCatching {
            when (tile.kind) {
                Kind.Dial -> start(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", tile.primary, null)))
                Kind.Sms -> start(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", tile.primary, null)).apply {
                    tile.arg(1)?.let { putExtra("sms_body", it) }
                })
                Kind.Email -> start(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).apply {
                    putExtra(Intent.EXTRA_EMAIL, arrayOf(tile.primary))
                    tile.arg(1)?.let { putExtra(Intent.EXTRA_SUBJECT, it) }
                    tile.arg(2)?.let { putExtra(Intent.EXTRA_TEXT, it) }
                })
                Kind.Calendar -> start(Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI).apply {
                    putExtra(CalendarContract.Events.TITLE, tile.primary)
                    tile.arg(1)?.let(::millis)?.let { putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, it) }
                    tile.arg(2)?.let(::millis)?.let { putExtra(CalendarContract.EXTRA_EVENT_END_TIME, it) }
                    tile.arg(3)?.let { putExtra(CalendarContract.Events.EVENT_LOCATION, it) }
                })
                Kind.Alarm -> PhoneActionTile.clockOf(tile.primary)?.let { (h, m) ->
                    start(Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, h).putExtra(AlarmClock.EXTRA_MINUTES, m).apply {
                        tile.arg(1)?.let { putExtra(AlarmClock.EXTRA_MESSAGE, it) }
                    })
                }
                Kind.Timer -> PhoneActionTile.timerSeconds(tile.primary)?.let { s ->
                    start(Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, s).apply {
                        tile.arg(1)?.let { putExtra(AlarmClock.EXTRA_MESSAGE, it) }
                    })
                }
                Kind.Play -> start(Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).putExtra(SearchManager.QUERY, tile.primary)
                    .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*"))
                Kind.Open -> appNamed(tile.primary)?.let(::start)
                Kind.Torch -> torch(tile.primary.lowercase() == "on")
                Kind.Share -> start(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, tile.primary), null))
                Kind.Url, Kind.Search, Kind.Navigate, Kind.Copy -> Unit
            }
        }
    }

    private fun start(intent: Intent) {
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    /** The launcher entry whose name is [name], matched whole first, then by its start. */
    private fun appNamed(name: String): Intent? {
        val pm = context.packageManager
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), PackageManager.MATCH_DEFAULT_ONLY)
        val wanted = name.trim().lowercase()
        val labelled = apps.map { it to it.loadLabel(pm).toString().lowercase() }
        val hit = labelled.firstOrNull { it.second == wanted } ?: labelled.firstOrNull { it.second.startsWith(wanted) } ?: return null
        return pm.getLaunchIntentForPackage(hit.first.activityInfo.packageName)
    }

    private fun torch(on: Boolean) {
        val cameras = context.getSystemService(CameraManager::class.java) ?: return
        val id = cameras.cameraIdList.firstOrNull { cameras.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true } ?: return
        cameras.setTorchMode(id, on)
    }

    private fun millis(iso: String): Long? = runCatching { OffsetDateTime.parse(iso.trim().replace(' ', 'T')).toInstant().toEpochMilli() }.getOrNull()
        ?: runCatching { LocalDateTime.parse(iso.trim().replace(' ', 'T')).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }.getOrNull()
        ?: runCatching { LocalDate.parse(iso.trim()).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() }.getOrNull()
}
