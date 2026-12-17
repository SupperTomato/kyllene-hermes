package dev.hermeskotlin.android

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import androidx.core.content.edit
import dev.hermeskotlin.core.crash.CrashRecord
import dev.hermeskotlin.core.crash.CrashReports
import dev.hermeskotlin.core.crash.FileCrashReports
import org.koin.core.Koin
import org.koin.dsl.module
import java.io.File

/**
 * Catches the app's crashes on the phone for the next launch to show (see `AppStartNotices`): uncaught exceptions on
 * any thread, written to the app's own storage as they happen, then left to Android's handler as before. From
 * Android 11, the system's own record of how the app last ended adds what no handler can catch, a freeze (ANR) or a
 * native crash. Nothing leaves the phone unless the user sends a report to a collector they set.
 */
internal fun installAndroidCrashCatcher(context: Context, koin: Koin, appVersion: String) {
    val os = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}"
    val reports = FileCrashReports(File(context.filesDir, "crash/last-crash.json"), appVersion, platform = "android", os = os)
    reports.install()
    koin.loadModules(listOf(module { single<CrashReports> { reports } }))
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) runCatching { recordSystemExits(context, reports) }
}

/** ANRs and native crashes since the last launch looked, from the system's exit reasons (Android 11+). */
private fun recordSystemExits(context: Context, reports: FileCrashReports) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
    val am = context.getSystemService(ActivityManager::class.java) ?: return
    val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    val seen = prefs.getLong(KEY_SEEN, 0L)
    val now = System.currentTimeMillis()
    prefs.edit { putLong(KEY_SEEN, now) }
    // The first launch with this only notes where the record stands: older exits are from before it was here.
    if (seen == 0L) return
    val exits = am.getHistoricalProcessExitReasons(context.packageName, 0, 5)
    for (exit in exits.sortedBy { it.timestamp }) {
        if (exit.timestamp <= seen) continue
        val kind = when (exit.reason) {
            ApplicationExitInfo.REASON_ANR -> CrashRecord.KIND_ANR
            ApplicationExitInfo.REASON_CRASH_NATIVE -> CrashRecord.KIND_NATIVE
            else -> continue
        }
        reports.recordExit(kind, exit.timestamp, exit.description.orEmpty())
    }
}

private const val PREFS = "crash_reports"
private const val KEY_SEEN = "exits_seen_until"
