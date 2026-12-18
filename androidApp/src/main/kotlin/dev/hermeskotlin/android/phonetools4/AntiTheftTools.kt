package dev.hermeskotlin.android.phonetools4

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import dev.hermeskotlin.android.R
import dev.hermeskotlin.android.phone.LocationTool
import dev.hermeskotlin.android.phone.PhoneConfirmations
import dev.hermeskotlin.android.phone.Tools3Wifi
import dev.hermeskotlin.core.phone.PhoneTool
import dev.hermeskotlin.core.phone.PhoneToolException
import dev.hermeskotlin.core.phone.enabledPhoneTools
import dev.hermeskotlin.core.phone.requiresPhoneToolPermission
import dev.hermeskotlin.core.phonetools4.AntiTheftStore
import dev.hermeskotlin.core.phonetools4.TheftEvent
import dev.hermeskotlin.core.phonetools4.TheftLocationAction
import dev.hermeskotlin.core.phonetools4.antiTheftRefusal
import dev.hermeskotlin.core.phonetools4.parseTheftLocationAction
import dev.hermeskotlin.core.phonetools4.theftAudioSeconds
import dev.hermeskotlin.core.phonetools4.theftCameras
import dev.hermeskotlin.core.phonetools4.theftTrailHours
import dev.hermeskotlin.core.settings.AppSettings
import dev.hermeskotlin.core.settings.SettingsStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.koin.core.Koin
import java.time.Instant
import java.util.UUID
import kotlin.math.roundToInt

/**
 * The anti-theft phone tools on Android (round 4, phonetools4 [R4-1-27]). Each is off on its own switch, acts only once
 * the user armed anti-theft in Settings › Phone › Anti-theft and the agent gives the theft code set there, and asks on
 * the phone first unless the user turned asking off for it (someone holding a locked phone can't allow anything, so a
 * lost or stolen phone needs that off). Every use is in the phone-tool record and shows a notification. Photos and
 * clips stay on the phone: the agent hears only that they were taken.
 */
internal class AntiTheftTools(private val context: Context, private val confirmations: PhoneConfirmations, private val koin: Koin) {
    private val store get() = koin.get<AntiTheftStore>()
    private val settingsStore get() = koin.get<SettingsStore>()

    suspend fun run(tool: PhoneTool, args: JsonObject): JsonElement {
        val settings = settingsStore.settings.value ?: AppSettings()
        antiTheftRefusal(settings.phoneTools4, store, args)?.let { throw PhoneToolException(it) }
        ask(tool, settings)
        return when (tool) {
            PhoneTool.TheftPhotos -> photosAnswer(photos(theftCameras(args)))
            PhoneTool.TheftLocation -> location(args, settings)
            PhoneTool.TheftAudio -> audio(theftAudioSeconds(args, settings.phoneTools4))
            PhoneTool.TheftLock -> lock()
            PhoneTool.TheftResponse -> response(settings)
            else -> throw PhoneToolException(dev.hermeskotlin.core.phone.PhoneToolsBridge.UNKNOWN_TOOL)
        }
    }

    /** The phone's question, while asking is on for [tool] (the default): only an Allow goes on. */
    private suspend fun ask(tool: PhoneTool, settings: AppSettings) {
        if (!settings.requiresPhoneToolPermission(tool)) return
        val what = confirmations.text(
            when (tool) {
                PhoneTool.TheftPhotos -> R.string.ptl4_theft_ask_photos
                PhoneTool.TheftLocation -> R.string.ptl4_theft_ask_location
                PhoneTool.TheftAudio -> R.string.ptl4_theft_ask_audio
                PhoneTool.TheftLock -> R.string.ptl4_theft_ask_lock
                else -> R.string.ptl4_theft_ask_response
            },
        )
        confirmations.confirm(tool, what, confirmations.text(R.string.ptl4_theft_notice_title)) { }
    }

    // ---- Photos ----

    /** Opens the capture screen for [cameras] (and an ambient clip of [audioSeconds]) and waits for it. */
    private suspend fun photos(cameras: List<Boolean>, audioSeconds: Int = 0): TheftCaptureResult {
        if (!canOpenScreen()) throw PhoneToolException(BACKGROUND)
        val key = UUID.randomUUID().toString()
        val done = CompletableDeferred<TheftCaptureResult>()
        TheftCaptureActivity.waiting[key] = done
        try {
            withContext(Dispatchers.Main) { context.startActivity(TheftCaptureActivity.intent(context, key, cameras, audioSeconds)) }
            val result = withTimeoutOrNull(CAPTURE_MS) { done.await() } ?: throw PhoneToolException("The capture screen didn't finish in time.")
            for (photo in result.photos) store.note(TheftEvent.Kind.Photo, photo.name.substringAfterLast('-').substringBefore('.'))
            if (result.photos.isNotEmpty()) {
                TheftNotices.tell(context, "photos", context.getString(R.string.ptl4_theft_told_photos, result.photos.size))
            }
            return result
        } finally {
            TheftCaptureActivity.waiting.remove(key)
        }
    }

    private fun photosAnswer(result: TheftCaptureResult): JsonObject {
        if (result.photos.isEmpty()) throw PhoneToolException("No photo was taken: " + result.problems.joinToString("; ").ifEmpty { "the cameras gave none" } + ".")
        return buildJsonObject {
            put("photos_taken", result.photos.size)
            put("cameras", buildJsonArray { result.photos.forEach { add(JsonPrimitive(it.name.substringAfterLast('-').substringBefore('.'))) } })
            if (result.problems.isNotEmpty()) put("problems", JsonArray(result.problems.map(::JsonPrimitive)))
            put("kept_on_phone", true)
            put("note", "The photos stay on the phone; the user can share them from Settings › Phone › Anti-theft.")
        }
    }

    /** Android opens a screen from the background only for an app that may draw over others; with Luna open, always. */
    private fun canOpenScreen(): Boolean = visible() || runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)

    private fun visible(): Boolean {
        val state = ActivityManager.RunningAppProcessInfo().also(ActivityManager::getMyMemoryState)
        return state.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND ||
            state.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE
    }

    // ---- Location, Wi-Fi, battery and the trail ----

    private suspend fun location(args: JsonObject, settings: AppSettings): JsonObject = when (parseTheftLocationAction(args)) {
        TheftLocationAction.Now -> now().also { TheftNotices.tell(context, "location", context.getString(R.string.ptl4_theft_told_location)) }
        TheftLocationAction.TrailStart -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION) != PackageManager.PERMISSION_GRANTED
            ) {
                throw PhoneToolException("Luna may not read the location while it's closed: the user can allow it all the time in Settings › Phone › Anti-theft.")
            }
            val hours = theftTrailHours(args)
            store.startTrail(hours)
            TheftTrail.schedule(context, settings.phoneTools4.theftTrailMinutes)
            koin.get<CoroutineScope>().launch { runCatching { TheftTrail.tick(context, koin) } }
            TheftNotices.tell(context, "trail", context.getString(R.string.ptl4_theft_told_trail))
            buildJsonObject {
                put("trail", "running")
                put("hours", hours)
                put("every_minutes", settings.phoneTools4.theftTrailMinutes)
                put("note", "Ask with action=trail for the places noted so far.")
            }
        }
        TheftLocationAction.TrailStop -> {
            store.stopTrail()
            TheftTrail.cancel(context)
            buildJsonObject { put("trail", "stopped") }
        }
        TheftLocationAction.Trail -> {
            val s = store.state()
            buildJsonObject {
                put("trail", if (store.trailRunning()) "running" else "stopped")
                put("places", buildJsonArray {
                    for (p in s.trail.takeLast(TRAIL_SHOWN)) add(buildJsonObject {
                        put("at", Instant.ofEpochMilli(p.atMillis).toString())
                        put("latitude", p.lat)
                        put("longitude", p.lon)
                        p.accuracyM?.let { put("accuracy_m", it.roundToInt()) }
                    })
                })
            }
        }
    }

    /** Where the phone is now, its Wi-Fi and battery, and the last SIM change. */
    private suspend fun now(): JsonObject {
        val place = runCatching { LocationTool(context).locate(fresh = true) }
        val s = store.state()
        return buildJsonObject {
            place.onSuccess {
                put("latitude", it.latitude)
                put("longitude", it.longitude)
                if (it.hasAccuracy()) put("accuracy_m", it.accuracy.roundToInt())
                put("measured_at", Instant.ofEpochMilli(it.time).toString())
            }.onFailure { put("location_error", it.message ?: "The phone couldn't tell where it is.") }
            runCatching { Tools3Wifi(context).run(buildJsonObject { }) }.getOrNull()?.let { put("wifi", it) }
            battery()?.let { put("battery", it) }
            s.events.lastOrNull { it.kind == TheftEvent.Kind.SimChanged }?.let { put("sim_changed_at", Instant.ofEpochMilli(it.atMillis).toString()) }
            put("trail_running", store.trailRunning())
        }
    }

    private fun battery(): JsonObject? {
        val state = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
        val level = state.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = state.getIntExtra(BatteryManager.EXTRA_SCALE, 100).takeIf { it > 0 } ?: 100
        val status = state.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
        return buildJsonObject {
            if (level >= 0) put("percent", level * 100 / scale)
            put("charging", status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL)
        }
    }

    // ---- Ambient audio ----

    private suspend fun audio(seconds: Int): JsonObject {
        val result = photos(emptyList(), seconds)
        if (!result.audioStarted) throw PhoneToolException("The recording didn't start.")
        val end = withTimeoutOrNull((seconds + AUDIO_SLACK_S) * 1000L) {
            TheftAudioService.state.first { it is TheftAudioService.State.Done || it is TheftAudioService.State.Failed }
        } ?: throw PhoneToolException("The recording didn't end in time; it stays on the phone if it finished.")
        return when (end) {
            is TheftAudioService.State.Done -> {
                TheftNotices.tell(context, "audio", context.getString(R.string.ptl4_theft_told_audio, end.seconds))
                buildJsonObject {
                    put("recorded_seconds", end.seconds)
                    put("kept_on_phone", true)
                    put("note", "The clip stays on the phone; the user can share it from Settings › Phone › Anti-theft.")
                }
            }
            is TheftAudioService.State.Failed -> throw PhoneToolException(end.why)
            else -> throw PhoneToolException("The recording didn't end.")
        }
    }

    // ---- Lock ----

    private fun lock(): JsonObject {
        if (!TheftAdmin.lock(context)) throw PhoneToolException(NO_ADMIN)
        store.note(TheftEvent.Kind.Locked)
        TheftNotices.tell(context, "lock", context.getString(R.string.ptl4_theft_told_lock))
        return buildJsonObject {
            put("locked", true)
            put("note", "The screen is locked; it opens again with the phone's own PIN, pattern or fingerprint.")
        }
    }

    // ---- The whole response ----

    /** Photos, location with Wi-Fi and battery, then the lock: each part whose own tool is on, the lock last. */
    private suspend fun response(settings: AppSettings): JsonObject {
        val on = settings.enabledPhoneTools()
        val skipped = mutableListOf<String>()
        return buildJsonObject {
            if (PhoneTool.TheftPhotos in on) {
                runCatching { photosAnswer(photos(listOf(true, false))) }
                    .onSuccess { put("photos", it) }.onFailure { put("photos_error", it.message ?: "failed") }
            } else {
                skipped += PhoneTool.TheftPhotos.id
            }
            if (PhoneTool.TheftLocation in on) {
                runCatching { now() }.onSuccess { put("where", it) }.onFailure { put("where_error", it.message ?: "failed") }
                TheftNotices.tell(context, "location", context.getString(R.string.ptl4_theft_told_location))
            } else {
                skipped += PhoneTool.TheftLocation.id
            }
            if (PhoneTool.TheftLock in on) {
                runCatching { lock() }.onSuccess { put("lock", it) }.onFailure { put("lock_error", it.message ?: "failed") }
            } else {
                skipped += PhoneTool.TheftLock.id
            }
            if (skipped.isNotEmpty()) put("skipped_tools_off", JsonArray(skipped.map(::JsonPrimitive)))
        }
    }

    private companion object {
        const val CAPTURE_MS = 25_000L
        const val AUDIO_SLACK_S = 15
        const val TRAIL_SHOWN = 50
        const val BACKGROUND = "Luna may not open its capture screen while it's in the background: the user can allow " +
            "Display over other apps in Settings › Phone › Anti-theft."
        const val NO_ADMIN = "Luna may not lock the phone: the user can allow it as a device admin in Settings › Phone › Anti-theft."
    }
}
