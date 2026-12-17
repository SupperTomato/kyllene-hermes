package dev.hermeskotlin.android.chats3

import android.app.Application
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.core.content.ContextCompat
import dev.hermeskotlin.core.auth.AuthApi
import dev.hermeskotlin.core.chats3.ChatPrefetcher
import dev.hermeskotlin.core.chats3.ScreenLockSignal
import dev.hermeskotlin.core.chats3.enabled
import dev.hermeskotlin.core.chats3.policyFor
import dev.hermeskotlin.core.chats3.wifiOnly
import dev.hermeskotlin.core.gateway.GatewayRepository
import dev.hermeskotlin.core.profiles.ProfileStore
import dev.hermeskotlin.core.settings.Chats3PrefetchSettings
import dev.hermeskotlin.core.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.koin.core.context.GlobalContext

/**
 * The phone side of the chats3 port: tells the app when the screen goes off (a private profile's open chat is let go
 * then), and schedules the background refresh of pinned and recent chats with the platform's JobScheduler, on the
 * network the settings allow.
 */
class Chats3Android(private val app: Application, private val settings: SettingsStore, private val scope: CoroutineScope) {

    fun start() {
        ContextCompat.registerReceiver(
            app,
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    if (intent.action == Intent.ACTION_SCREEN_OFF) ScreenLockSignal.locked()
                }
            },
            IntentFilter(Intent.ACTION_SCREEN_OFF),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        scope.launch {
            settings.settings.filterNotNull().map { it.chats3Prefetch }.distinctUntilChanged().collect(::schedule)
        }
    }

    private fun schedule(prefetch: Chats3PrefetchSettings) {
        val jobs = app.getSystemService(JobScheduler::class.java) ?: return
        if (!prefetch.enabled) {
            jobs.cancel(JOB_ID)
            return
        }
        val job = JobInfo.Builder(JOB_ID, ComponentName(app, Chats3PrefetchJob::class.java))
            .setRequiredNetworkType(if (prefetch.wifiOnly) JobInfo.NETWORK_TYPE_UNMETERED else JobInfo.NETWORK_TYPE_ANY)
            .setRequiresBatteryNotLow(true)
            .setPeriodic(PERIOD_MS)
            .setPersisted(false)
            .build()
        jobs.schedule(job)
    }

    companion object {
        const val JOB_ID = 0x0C3A7
        private const val PERIOD_MS = 2 * 60 * 60 * 1000L
    }
}

/** Refreshes the device's copy of pinned (and recent) chats of the gateway and profile the app is on. */
class Chats3PrefetchJob : JobService() {
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val koin = GlobalContext.getOrNull() ?: return false
        val scope = koin.get<CoroutineScope>()
        running = scope.launch {
            try {
                val prefetch = koin.get<SettingsStore>().settings.filterNotNull().first().chats3Prefetch
                val policy = prefetch.policyFor(unmetered = unmetered())
                val saved = koin.get<GatewayRepository>().current()
                if (saved != null && koin.get<AuthApi>().hasStoredSession(saved.gatewayUrl)) {
                    val profile = koin.get<ProfileStore>().get(saved.gatewayUrl)
                    koin.get<ChatPrefetcher>().run(saved.gatewayUrl, profile, policy)
                }
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        return true
    }

    private fun unmetered(): Boolean {
        val connectivity = getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = connectivity.getNetworkCapabilities(connectivity.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }
}
