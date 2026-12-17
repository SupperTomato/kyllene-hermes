package dev.hermeskotlin.android.phone

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.Build
import dev.hermeskotlin.core.connection.ConnectionState
import dev.hermeskotlin.core.connection.GatewayConnection
import dev.hermeskotlin.core.phone.access.ConnectorBridge
import dev.hermeskotlin.core.phone.access.ConnectorRunner
import dev.hermeskotlin.core.phone.access.DeviceCalendars
import dev.hermeskotlin.core.phone.access.HealthDailySync
import dev.hermeskotlin.core.phone.access.HealthDayReader
import dev.hermeskotlin.core.phone.access.PeopleSync
import dev.hermeskotlin.core.phone.access.PhoneApprovalGrants
import dev.hermeskotlin.core.phone.enabledPhoneTools
import dev.hermeskotlin.core.push.PushApi
import dev.hermeskotlin.core.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.koin.android.ext.koin.androidContext
import org.koin.core.Koin
import org.koin.core.context.GlobalContext
import org.koin.dsl.binds
import org.koin.dsl.module
import java.time.LocalDate

/** Phone access on Android (round 3): the connector's operations, daily Health summaries, the people list's sync. */
val phoneAccessAndroidModule = module {
    single { ConnectorOperations(androidContext(), get(), get()) } binds arrayOf(ConnectorRunner::class, DeviceCalendars::class)
    single<HealthDayReader> { HealthConnectSummary(androidContext()) }
    single { HealthDailySync(get(), get(), get(), get(), get(), today = { LocalDate.now().toEpochDay() }) }
    single {
        val push = get<PushApi>()
        ConnectorBridge(
            get(), heraldPush = { push.info() != null }, get(), get(), get(), get(), get(), get(),
            deviceName = { Build.MODEL ?: "Android phone" }, log = get(),
        )
    }
    single { PeopleSync(get(), get(), get(), get(), get(), get()) }
}

/** Starts the phone-access pieces with the app: one line in HermesApplication. */
fun startPhoneAccess(context: Context, koin: Koin) {
    koin.get<ConnectorBridge>().start()
    koin.get<PeopleSync>().start()
    val scope = koin.get<CoroutineScope>()
    val settings = koin.get<SettingsStore>()
    val sync = koin.get<HealthDailySync>()
    scope.launch {
        // The daily job runs only while the user has it on; a connection after a missed day catches up at once.
        val on = settings.settings.filterNotNull().map { it.healthDailySync }.distinctUntilChanged()
        val connected = koin.get<GatewayConnection>().state.map { it is ConnectionState.Connected }.distinctUntilChanged()
        combine(on, connected) { o, c -> o to c }.collectLatest { (o, c) ->
            HealthDailyJob.schedule(context, o)
            if (o && c) runCatching { sync.sync() }
        }
    }
    scope.launch {
        // Turning a tool off takes back what was allowed for a while with it.
        settings.settings.filterNotNull().map { it.enabledPhoneTools() }.distinctUntilChanged().collectLatest {
            koin.get<PhoneApprovalGrants>().keepOnly(it)
        }
    }
}

/**
 * Once a day, with a network, sends the finished days' Health summaries to the gateway ([HealthDailySync]): only while
 * Settings → Phone tools → Daily Health summaries is on. Reading Health Connect with Kyllene closed needs the user's
 * "while closed" permission; without it the day waits for the next time Kyllene is open.
 */
class HealthDailyJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(params: JobParameters): Boolean {
        val sync = GlobalContext.getOrNull()?.getOrNull<HealthDailySync>() ?: return false
        scope.launch {
            val ok = runCatching { sync.sync() }.isSuccess && sync.status.value.error == null
            jobFinished(params, !ok)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val JOB_ID = 0x4e41_0001
        private const val DAY_MS = 24 * 60 * 60 * 1000L

        fun schedule(context: Context, on: Boolean) {
            val jobs = context.getSystemService(JobScheduler::class.java) ?: return
            if (!on) {
                jobs.cancel(JOB_ID)
                return
            }
            if (jobs.getPendingJob(JOB_ID) != null) return
            val job = JobInfo.Builder(JOB_ID, ComponentName(context, HealthDailyJob::class.java))
                .setPeriodic(DAY_MS)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
                .build()
            runCatching { jobs.schedule(job) }
        }
    }
}
