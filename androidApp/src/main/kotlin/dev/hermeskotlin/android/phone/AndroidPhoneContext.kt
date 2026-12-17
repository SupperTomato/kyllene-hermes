package dev.hermeskotlin.android.phone

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import dev.hermeskotlin.core.phone.PhoneContextSnapshot
import dev.hermeskotlin.core.phone.PhoneContextSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.TimeZone

/**
 * The phone's context for each turn on Android: zone, device, language, battery and network, and with location on the
 * last place Android knows (never a fresh fix, so a turn never waits on it or wakes the GPS).
 */
class AndroidPhoneContext(private val context: Context) : PhoneContextSource {

    override suspend fun snapshot(withLocation: Boolean): PhoneContextSnapshot = withContext(Dispatchers.IO) {
        val zone = TimeZone.getDefault()
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, 100)?.takeIf { it > 0 } ?: 100
        val status = battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        PhoneContextSnapshot(
            zone = zone.id,
            utcOffsetMinutes = zone.getOffset(System.currentTimeMillis()) / 60_000,
            device = listOf(Build.MANUFACTURER, Build.MODEL).filter { !it.isNullOrBlank() }.joinToString(" ") + ", Android " + Build.VERSION.RELEASE,
            language = Locale.getDefault().toLanguageTag(),
            batteryPercent = if (level >= 0) level * 100 / scale else null,
            charging = if (status < 0) null else status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL,
            network = network(),
            location = if (withLocation) lastPlace() else null,
        )
    }

    private fun network(): String? = runCatching {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val caps = manager.activeNetwork?.let(manager::getNetworkCapabilities) ?: return "offline"
        when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
            else -> "other"
        }
    }.getOrNull()

    @SuppressLint("MissingPermission") // Checked first.
    private fun lastPlace(): PhoneContextSnapshot.Place? {
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) return null
        val manager = context.getSystemService(LocationManager::class.java) ?: return null
        val best: Location = runCatching {
            manager.getProviders(true).mapNotNull { provider -> manager.getLastKnownLocation(provider) }.maxByOrNull { it.elapsedRealtimeNanos }
        }.getOrNull() ?: return null
        val ageMinutes = ((SystemClock.elapsedRealtimeNanos() - best.elapsedRealtimeNanos) / 60_000_000_000L).toInt()
        // A place from long ago says little about where the phone is now.
        if (ageMinutes > MAX_AGE_MINUTES) return null
        return PhoneContextSnapshot.Place(best.latitude, best.longitude, best.accuracy.toInt().takeIf { best.hasAccuracy() }, ageMinutes)
    }

    private companion object {
        const val MAX_AGE_MINUTES = 6 * 60
    }
}
